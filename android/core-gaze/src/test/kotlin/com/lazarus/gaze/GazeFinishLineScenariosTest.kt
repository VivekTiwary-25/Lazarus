package com.lazarus.gaze

import com.lazarus.contracts.GazeRawFrame
import com.lazarus.contracts.GazeUiState
import com.lazarus.contracts.GazeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Deterministic JVM simulation with synthetic gaze frames, not live phone gaze testing.
 * Candidate words below are fixtures: this exercises selection safety, not word recognition,
 * app event dispatch, or speech playback. All timing comes from frame timestamps.
 */
class GazeFinishLineScenariosTest {
    private val profile = GazeSelectorImpl.DEFAULT_PROFILE
    private val dwellFrames = (profile.dwellDurationMs / STEP_MS).toInt()
    private val speakDwellFrames = ((GazeSelectorImpl.SPEAK_CHIP_DWELL_MS + STEP_MS - 1L) / STEP_MS).toInt()
    private val graceFrames = (profile.centerSettleGraceMs / STEP_MS).toInt()

    @Test
    fun restingCentreAfterMouthingWaitsForGraceThenFullDwell() {
        val driver = Driver()
        repeat(10) { assertInactive(driver.selection(active = false)) }

        assertCentreBlocked(driver.selection(x = 0f, y = 0f))
        repeat(graceFrames - 1) { assertCentreBlocked(driver.selection()) }
        val armed = driver.selection()
        assertEquals(GazeZone.CENTER, armed.activeZone)
        assertTrue(armed.centerArmed)
        assertEquals(0f, armed.dwellProgress, EPSILON)
        assertNull(armed.confirmedZone)

        finishDwell(driver, GazeZone.CENTER, x = 0f)
        assertEquals(listOf(GazeZone.CENTER), driver.selectionPicks)
        // A confirmation is one tick; resting eyes must re-arm for the next word as well.
        assertCentreBlocked(driver.selection())
    }

    @Test
    fun briefLeftOrRightGlanceArmsCentreBeforeSettleGrace() {
        for (away in listOf(-0.18f, 0.18f)) {
            val driver = Driver()
            assertCentreBlocked(driver.selection())
            repeat(5) { assertCentreBlocked(driver.selection()) }
            val enteredAt = driver.timestampMs

            glanceAndReturnToCentre(driver, away)
            assertTrue("glance must arm before the passive grace", driver.timestampMs - enteredAt < profile.centerSettleGraceMs)
            finishDwell(driver, GazeZone.CENTER, x = 0f)
            assertEquals(listOf(GazeZone.CENTER), driver.selectionPicks)
        }
    }

    @Test
    fun naturalBlinkAtSixtyPercentPreservesLeftIntentAndCannotPickArtefactZones() {
        // Either eyelid must gate selection, including asymmetric eye closures.
        for ((leftLid, rightLid) in listOf(0.9f to 0.9f, 0.9f to 0f, 0f to 0.9f)) {
            val driver = Driver()
            val initial = driver.selection(x = -0.18f)
            assertEquals(GazeZone.LEFT, initial.activeZone)
            assertEquals(0f, initial.dwellProgress, EPSILON)
            repeat(15) { assertNull(driver.selection(x = -0.18f).confirmedZone) }
            assertEquals(0.6f, driver.lastState.dwellProgress, EPSILON)

            // Six 30-ms gated frames = 180 ms. Closed-eye artefacts point RIGHT and UP.
            repeat(6) {
                val blink = driver.selection(x = 0.18f, y = 0.9f, blinkLeft = leftLid, blinkRight = rightLid)
                assertEquals(GazeZone.LEFT, blink.activeZone)
                assertEquals(0.6f, blink.dwellProgress, EPSILON)
                assertNull(blink.confirmedZone)
            }
            repeat(9) {
                val resumed = driver.selection(x = -0.18f)
                assertEquals(GazeZone.LEFT, resumed.activeZone)
                assertNull(resumed.confirmedZone)
            }
            assertEquals(0.96f, driver.lastState.dwellProgress, EPSILON)
            assertEquals(GazeZone.LEFT, driver.selection(x = -0.18f).confirmedZone)
            assertEquals(listOf(GazeZone.LEFT), driver.selectionPicks)
            repeat(10) { assertNull(driver.selection(x = -0.18f).confirmedZone) }
        }
    }

    @Test
    fun sustainedLookUpRequestsRetryInsteadOfAnyWordCard() {
        for (x in listOf(-0.18f, 0f, 0.18f)) {
            val driver = Driver()
            val first = driver.selection(x = x, y = 0.8f)
            assertEquals(GazeZone.UP_RETRY, first.activeZone)
            assertNull(first.confirmedZone)
            repeat(dwellFrames - 1) {
                val state = driver.selection(x = x, y = 0.8f)
                assertEquals(GazeZone.UP_RETRY, state.activeZone)
                assertNull(state.confirmedZone)
            }
            // GazeContracts emits a zone, not an event. In selection mode UP_RETRY is Retry.
            val retry = driver.selection(x = x, y = 0.8f)
            assertEquals(GazeZone.UP_RETRY, retry.confirmedZone)
            assertEquals(1f, retry.dwellProgress, EPSILON)
            repeat(10) { assertNull(driver.selection(x = x, y = 0.8f).confirmedZone) }
            assertEquals(listOf(GazeZone.UP_RETRY), driver.selectionPicks)
            assertTrue(driver.speakPicks.isEmpty())
        }
    }

    @Test
    fun speakChipRequiresSentenceAndFreshLookDownAfterEnabling() {
        val driver = Driver()
        repeat(speakDwellFrames * 2) { assertInactive(driver.chip(down = 0.7f, enabled = false)) }

        // Enabling a non-empty sentence under already-down eyes cannot speak automatically.
        repeat(speakDwellFrames + 5) {
            val state = driver.chip(down = 0.7f)
            assertEquals(GazeZone.DOWN_SPEAK, state.activeZone)
            assertFalse(state.centerArmed)
            assertEquals(0f, state.dwellProgress, EPSILON)
            assertNull(state.confirmedZone)
        }
        val lifted = driver.chip(down = 0f)
        assertTrue(lifted.centerArmed)
        assertNull(lifted.confirmedZone)
        finishSpeakDwell(driver)
        assertEquals(listOf(GazeZone.DOWN_SPEAK), driver.speakPicks)
        repeat(speakDwellFrames * 2) { assertNull(driver.chip(down = 0.7f).confirmedZone) }
        assertEquals(listOf(GazeZone.DOWN_SPEAK), driver.speakPicks)
        assertTrue(driver.selectionPicks.isEmpty())
    }

    @Test
    fun disablingSpeakChipDropsPartialDwellAndBlinkCannotCompleteIt() {
        val driver = Driver()
        assertTrue(driver.chip(down = 0f).centerArmed)
        repeat(40) { assertNull(driver.chip(down = 0.7f).confirmedZone) }
        val progressBeforeBlink = driver.lastState.dwellProgress
        assertEquals(1200f / GazeSelectorImpl.SPEAK_CHIP_DWELL_MS, progressBeforeBlink, EPSILON)
        repeat(6) {
            val blink = driver.chip(down = 0.7f, blink = 0.9f)
            assertEquals(progressBeforeBlink, blink.dwellProgress, EPSILON)
            assertNull(blink.confirmedZone)
        }
        assertInactive(driver.chip(down = 0.7f, enabled = false))
        repeat(speakDwellFrames) {
            val reenabled = driver.chip(down = 0.7f)
            assertFalse(reenabled.centerArmed)
            assertEquals(0f, reenabled.dwellProgress, EPSILON)
            assertNull(reenabled.confirmedZone)
        }
        assertTrue(driver.chip(down = 0f).centerArmed)
        finishSpeakDwell(driver)
        assertEquals(listOf(GazeZone.DOWN_SPEAK), driver.speakPicks)
    }

    @Test
    fun threeWordSequenceSelectsIThenNeedThenBlanketWithJitterAndBlinks() {
        val driver = Driver()
        val candidates = listOf(
            listOf("i", "you", "water"),
            listOf("want", "need", "help"),
            listOf("blanket", "water", "pain"),
        )
        val intended = listOf(GazeZone.CENTER, GazeZone.LEFT, GazeZone.CENTER)
        val cardZones = listOf(GazeZone.CENTER, GazeZone.LEFT, GazeZone.RIGHT)
        val sentence = mutableListOf<String>()

        candidates.forEachIndexed { index, cards ->
            // Synthetic mouthing between predictions; same selector, continuous timestamps.
            // 660 ms also spans the previous pick's cooldown without a tracking gap.
            repeat(22) { assertInactive(driver.selection(active = false, jitter = true)) }
            driver.selector.resetDwell()
            repeat(6) { assertCentreBlocked(driver.selection(jitter = true)) }

            val target = intended[index]
            val x = if (target == GazeZone.LEFT) -0.18f else 0f
            if (target == GazeZone.CENTER) {
                glanceAndReturnToCentre(driver, away = if (index == 0) 0.18f else -0.18f, jitter = true)
            } else {
                enterZone(driver, target, x, jitter = true)
            }
            val confirmed = finishDwell(driver, target, x, jitter = true, withBlink = true)
            // Map only an actual confirmed card through the locked Top-1/Centre, Top-2/Left rule.
            val cardIndex = cardZones.indexOf(confirmed.confirmedZone)
            assertTrue("a Retry or missing confirmation cannot append a word", cardIndex >= 0)
            sentence += cards[cardIndex]
            assertEquals(intended.take(index + 1), driver.selectionPicks)
        }
        assertEquals(listOf("i", "need", "blanket"), sentence)
        assertEquals(intended, driver.selectionPicks)
        assertTrue(driver.speakPicks.isEmpty())
    }

    @Test
    fun singleFrameInactiveTransitionsCannotAccumulateLeftDwellAcrossSessions() {
        val driver = Driver()
        repeat(12) {
            val entry = driver.selection(x = -0.18f)
            assertEquals(GazeZone.LEFT, entry.activeZone)
            assertEquals(0f, entry.dwellProgress, EPSILON)
            assertNull(entry.confirmedZone)
            repeat(15) { assertNull(driver.selection(x = -0.18f).confirmedZone) }
            assertEquals(0.6f, driver.lastState.dwellProgress, EPSILON)
            assertInactive(driver.selection(x = -0.18f, active = false))
        }
        assertTrue(driver.selectionPicks.isEmpty())
        assertEquals(0f, driver.selection(x = -0.18f).dwellProgress, EPSILON)
        finishDwell(driver, GazeZone.LEFT, x = -0.18f)
        assertEquals(listOf(GazeZone.LEFT), driver.selectionPicks)
    }

    @Test
    fun rapidReentryOnCentreRevokesArmingAndPreviouslyAlmostCompleteDwell() {
        val driver = Driver()
        assertCentreBlocked(driver.selection())
        glanceAndReturnToCentre(driver, away = 0.18f)
        repeat(dwellFrames - 1) { assertNull(driver.selection().confirmedZone) }
        assertEquals(0.96f, driver.lastState.dwellProgress, EPSILON)

        repeat(12) {
            // One inactive frame models a rapid GAZE_CONFIRMING -> other mode -> entry.
            assertInactive(driver.selection(active = false))
            repeat(6) { assertCentreBlocked(driver.selection()) }
        }
        // The last session has held Centre for 150 ms; no grace from old sessions survives.
        repeat(graceFrames - 6) { assertCentreBlocked(driver.selection()) }
        val armed = driver.selection()
        assertTrue(armed.centerArmed)
        assertEquals(0f, armed.dwellProgress, EPSILON)
        assertNull(armed.confirmedZone)
        finishDwell(driver, GazeZone.CENTER, x = 0f)
        assertEquals(listOf(GazeZone.CENTER), driver.selectionPicks)
    }

    private fun assertInactive(state: GazeUiState) {
        assertEquals(GazeZone.NONE, state.activeZone)
        assertFalse(state.centerArmed)
        assertEquals(0f, state.dwellProgress, EPSILON)
        assertNull(state.confirmedZone)
    }

    private fun assertCentreBlocked(state: GazeUiState) {
        assertEquals(GazeZone.CENTER, state.activeZone)
        assertFalse("resting Centre must not inherit arming", state.centerArmed)
        assertEquals(0f, state.dwellProgress, EPSILON)
        assertNull("Centre re-arm violation", state.confirmedZone)
    }

    private fun glanceAndReturnToCentre(driver: Driver, away: Float, jitter: Boolean = false) {
        // A 90-ms glance: enough to leave the EMA Centre band, too short to pick a side card.
        repeat(3) { assertNull(driver.selection(x = away, jitter = jitter).confirmedZone) }
        assertEquals(if (away < 0f) GazeZone.LEFT else GazeZone.RIGHT, driver.lastState.activeZone)
        assertTrue(driver.lastState.centerArmed)
        enterZone(driver, GazeZone.CENTER, x = 0f, jitter = jitter)
    }

    private fun enterZone(driver: Driver, target: GazeZone, x: Float, jitter: Boolean = false) {
        // Bounded allowance for real EMA transit, not an unbounded wait for a confirmation.
        repeat(10) {
            val state = driver.selection(x = x, jitter = jitter)
            assertNull(state.confirmedZone)
            if (state.activeZone == target) {
                assertTrue(state.centerArmed)
                assertEquals(0f, state.dwellProgress, EPSILON)
                return
            }
        }
        throw AssertionError("gaze failed to reach $target within 300 ms")
    }

    private fun finishDwell(
        driver: Driver,
        target: GazeZone,
        x: Float,
        jitter: Boolean = false,
        withBlink: Boolean = false,
    ): GazeUiState {
        repeat(dwellFrames) { index ->
            if (withBlink && index == 15) {
                repeat(6) {
                    val blink = driver.selection(x = 0.18f, y = 0.8f, blinkLeft = 0.9f, blinkRight = 0.9f)
                    assertEquals(target, blink.activeZone)
                    assertEquals(0.6f, blink.dwellProgress, EPSILON)
                    assertNull(blink.confirmedZone)
                }
            }
            val state = driver.selection(x = x, jitter = jitter)
            assertEquals(target, state.activeZone)
            assertEquals((index + 1) * STEP_MS.toFloat() / profile.dwellDurationMs, state.dwellProgress, EPSILON)
            if (index < dwellFrames - 1) {
                assertNull("dwell confirmed before its full threshold", state.confirmedZone)
                assertTrue(state.centerArmed)
            } else {
                assertEquals(target, state.confirmedZone)
            }
        }
        return driver.lastState
    }

    private fun finishSpeakDwell(driver: Driver) {
        repeat(speakDwellFrames - 1) { assertNull(driver.chip(down = 0.7f).confirmedZone) }
        assertTrue(driver.lastState.dwellProgress >= 0.95f)
        val speak = driver.chip(down = 0.7f)
        assertEquals(GazeZone.DOWN_SPEAK, speak.confirmedZone)
        assertEquals(1f, speak.dwellProgress, EPSILON)
    }

    private class Driver {
        val selector = GazeSelectorImpl()
        var timestampMs = -STEP_MS
            private set
        lateinit var lastState: GazeUiState
            private set
        val selectionPicks = mutableListOf<GazeZone>()
        val speakPicks = mutableListOf<GazeZone>()

        fun selection(
            x: Float = 0f,
            y: Float = 0f,
            blinkLeft: Float = 0f,
            blinkRight: Float = 0f,
            active: Boolean = true,
            jitter: Boolean = false,
        ): GazeUiState {
            val offset = if (jitter) JITTER[((timestampMs + STEP_MS) / STEP_MS % JITTER.size).toInt()] else 0f
            lastState = selector.processFrame(frame(x + offset, y, blinkLeft, blinkRight), active)
            lastState.confirmedZone?.let { selectionPicks += it }
            return lastState
        }

        fun chip(down: Float, enabled: Boolean = true, blink: Float = 0f): GazeUiState {
            lastState = selector.processSpeakChipFrame(frame(0f, 0f, blink, blink, down), enabled)
            lastState.confirmedZone?.let { speakPicks += it }
            return lastState
        }

        private fun frame(x: Float, y: Float, blinkLeft: Float, blinkRight: Float, down: Float = 0f): GazeRawFrame {
            timestampMs += STEP_MS
            // Matched iris/blendshape signals give raw fused x; y is look-up, down is look-down.
            return GazeRawFrame(
                timestampMs = timestampMs,
                irisHorizontalRatio = x,
                lookLeftBlendshape = if (x < 0f) -x else 0f,
                lookRightBlendshape = if (x > 0f) x else 0f,
                lookUpBlendshape = y,
                blinkLeft = blinkLeft,
                blinkRight = blinkRight,
                headYawDeg = 0f,
                lookDownBlendshape = down,
            )
        }
    }

    companion object {
        private const val STEP_MS = 30L
        private const val EPSILON = 0.00001f
        private val JITTER = floatArrayOf(-0.01f, 0.003f, 0.01f, -0.007f, 0f, 0.007f, -0.003f)
    }
}
