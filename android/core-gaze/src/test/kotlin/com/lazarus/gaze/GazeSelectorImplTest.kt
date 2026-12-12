package com.lazarus.gaze

import com.lazarus.contracts.CalibrationStep
import com.lazarus.contracts.GazeCalibrationProfile
import com.lazarus.contracts.GazeRawFrame
import com.lazarus.contracts.GazeUiState
import com.lazarus.contracts.GazeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/**
 * JVM unit tests for [GazeSelectorImpl]. All inputs are SYNTHETIC frames; these tests prove the
 * state-machine logic only and are not evidence of live on-device gaze accuracy.
 */
class GazeSelectorImplTest {

    // Synthetic phone-scale positions for DEFAULT_PROFILE (centre 0, thresholds L -0.12, R +0.12).
    private val gLeft = -0.18f
    private val gCenter = 0f
    private val gRight = 0.18f
    private val upLook = 0.8f
    private val downLook = 0.7f

    /** Frame whose raw fused gaze equals [g] (iris = g, lookRight - lookLeft = g, yaw = 0). */
    private fun frame(
        ts: Long,
        g: Float = 0f,
        blink: Float = 0f,
        up: Float = 0.05f,
        yaw: Float = 0f,
        down: Float = 0.05f,
    ) = GazeRawFrame(
        timestampMs = ts,
        irisHorizontalRatio = g,
        lookLeftBlendshape = if (g < 0) -g else 0f,
        lookRightBlendshape = if (g > 0) g else 0f,
        lookUpBlendshape = up,
        blinkLeft = blink,
        blinkRight = blink,
        headYawDeg = yaw,
        lookDownBlendshape = down,
    )

    private class Driver(val selector: GazeSelectorImpl, var ts: Long = 0L, val stepMs: Long = 33L) {
        val states = ArrayList<Pair<Long, GazeUiState>>()

        fun run(
            durationMs: Long,
            active: Boolean = true,
            make: (Long) -> GazeRawFrame,
        ): List<Pair<Long, GazeUiState>> {
            val out = ArrayList<Pair<Long, GazeUiState>>()
            val end = ts + durationMs
            while (ts < end) {
                val s = selector.processFrame(make(ts), active)
                out += ts to s
                states += ts to s
                ts += stepMs
            }
            return out
        }

        fun confirms(list: List<Pair<Long, GazeUiState>> = states) =
            list.filter { it.second.confirmedZone != null }
    }

    // ------------------------------------------------------------------ fusion

    @Test
    fun rawFusionFollowsSpecFormula() {
        val f = GazeRawFrame(0L, 0.4f, 0.1f, 0.5f, 0f, 0f, 0f, 10f)
        val expected = 0.55f * 0.4f + 0.45f * (0.5f - 0.1f) - 0.003f * 10f
        assertEquals(expected, GazeSelectorImpl.rawFusedGaze(f), 1e-6f)
    }

    @Test
    fun portraitPhoneRightLookSurvivesHeadYaw() {
        val selector = GazeSelectorImpl()
        val d = Driver(selector)
        // RMX3392 eye-only RIGHT signal and yaw: the old yaw term cancelled the eye excursion.
        val out = d.run(1200) { frame(it, g = 0.174f, yaw = 11.4f) }
        assertEquals(0.1398f, selector.lastFusedSignal(), 1e-6f)
        assertTrue(out.all { it.second.activeZone == GazeZone.RIGHT })
        assertEquals(listOf(GazeZone.RIGHT), d.confirms(out).map { it.second.confirmedZone })
    }

    @Test
    fun emaSmoothsAndResetsOnFaceLostAndGap() {
        val s = GazeSelectorImpl()
        s.processFrame(frame(0, g = 0f), true)
        assertEquals(0f, s.lastFusedSignal(), 1e-6f)
        s.processFrame(frame(33, g = 1f), true)
        assertEquals(0.35f, s.lastFusedSignal(), 1e-6f)
        s.processFrame(frame(66, g = 1f), true)
        assertEquals(0.35f + 0.35f * 0.65f, s.lastFusedSignal(), 1e-6f)

        s.onFaceLost()
        s.processFrame(frame(99, g = -0.7f), true)
        assertEquals(-0.7f, s.lastFusedSignal(), 1e-6f)

        // > 500 ms gap resets smoothing.
        s.processFrame(frame(700, g = 0.6f), true)
        assertEquals(0.6f, s.lastFusedSignal(), 1e-6f)
    }

    @Test
    fun emaHoldsDuringBlinkFrames() {
        val s = GazeSelectorImpl()
        s.processFrame(frame(0, g = 0.1f), true)
        s.processFrame(frame(33, g = -0.9f, blink = 0.9f), true)
        assertEquals(0.1f, s.lastFusedSignal(), 1e-6f)
    }

    // ------------------------------------------------------------------ calibration

    @Test
    fun calibrationComputesThresholdsAndIgnoresBlinkFrames() {
        val base = GazeCalibrationProfile(0f, -0.3f, 0.3f, upThreshold = 0.6f, dwellDurationMs = 800L, centerSettleGraceMs = 1000L)
        val s = GazeSelectorImpl(base)
        s.startCalibration()
        assertEquals(CalibrationStep.CENTER, s.currentCalibrationStep)

        val rnd = Random(7)
        val stepsSeen = LinkedHashSet<CalibrationStep>()
        var lastProgress = -1f
        var ts = 10_000L
        var i = 0
        while (ts <= 10_000L + 4_500L + 33L) {
            val elapsed = ts - 10_000L
            val target = when {
                elapsed < 1500 -> 0.05f
                elapsed < 3000 -> -0.55f
                else -> 0.62f
            }
            // 60% of frames are blinks carrying a wild value that would wreck the medians if used.
            val blinked = i % 5 < 3
            val f = if (blinked) {
                frame(ts, g = if (target < 0) 0.95f else -0.95f, blink = 0.47f + 0.5f * rnd.nextFloat())
            } else {
                frame(ts, g = target + (rnd.nextFloat() - 0.5f) * 0.02f)
            }
            val p = s.feedCalibrationFrame(f)
            assertTrue("progress monotonic", p >= lastProgress)
            assertTrue(p in 0f..1f)
            lastProgress = p
            stepsSeen += s.currentCalibrationStep
            ts += 33
            i++
        }
        assertEquals(1f, lastProgress, 0f)
        assertEquals(listOf(CalibrationStep.CENTER, CalibrationStep.LEFT, CalibrationStep.RIGHT, CalibrationStep.COMPLETE), stepsSeen.toList())
        assertTrue(s.lastCalibrationValid)

        val p = s.getCalibrationProfile()
        val c = 0.05f
        assertEquals(c, p.centerBaseline, 0.01f)
        assertEquals(minOf(c - GazeSelectorImpl.THRESHOLD_FRACTION * (c - (-0.55f)), c - GazeSelectorImpl.MIN_THRESHOLD_OFFSET), p.leftThreshold, 0.01f)
        assertEquals(maxOf(c + GazeSelectorImpl.THRESHOLD_FRACTION * (0.62f - c), c + GazeSelectorImpl.MIN_THRESHOLD_OFFSET), p.rightThreshold, 0.01f)
        // Resting lookUp during CENTER was 0.05 -> calibrated upThreshold = coerceIn(0.05 + 0.16, 0.24, 0.42) = 0.24.
        assertEquals(GazeSelectorImpl.MIN_UP_THRESHOLD, p.upThreshold, 0.01f)
        // Preserved timing fields.
        assertEquals(800L, p.dwellDurationMs)
        assertEquals(1000L, p.centerSettleGraceMs)
        // Further feeds after completion just report done.
        assertEquals(1f, s.feedCalibrationFrame(frame(20_000L)), 0f)
    }

    @Test
    fun calibrationEnforcesMinimumThresholdOffset() {
        val s = GazeSelectorImpl()
        s.startCalibration()
        var ts = 0L
        while (ts <= 4_500L + 33L) {
            val g = when {
                ts < 1500 -> 0f
                ts < 3000 -> -0.08f // modest portrait-phone left excursion (0.50*0.08 = 0.04 < 0.06)
                else -> 0.08f // modest portrait-phone right excursion
            }
            s.feedCalibrationFrame(frame(ts, g = g))
            ts += 33
        }
        assertTrue(s.lastCalibrationValid)
        val p = s.getCalibrationProfile()
        assertEquals(-GazeSelectorImpl.MIN_THRESHOLD_OFFSET, p.leftThreshold, 1e-4f)
        assertEquals(GazeSelectorImpl.MIN_THRESHOLD_OFFSET, p.rightThreshold, 1e-4f)
    }

    @Test
    fun portraitPhoneScaleCalibrationReachesLeftRightAndUpRetry() {
        val s = GazeSelectorImpl()
        s.startCalibration()
        var ts = 0L
        while (ts <= 4_500L + 33L) {
            val g = when {
                ts < 1500 -> -0.04f
                ts < 3000 -> -0.17f
                else -> 0.09f
            }
            s.feedCalibrationFrame(frame(ts, g = g, up = 0.10f))
            ts += 33
        }
        assertTrue(s.lastCalibrationValid)
        val p = s.getCalibrationProfile()
        assertEquals(-0.04f, p.centerBaseline, 1e-3f)
        assertEquals(-0.105f, p.leftThreshold, 1e-3f)
        assertEquals(0.025f, p.rightThreshold, 1e-3f)
        assertEquals(0.26f, p.upThreshold, 1e-3f)

        val d = Driver(s, ts = 10_000L)
        // Look RIGHT at realistic phone excursion (+0.07): must confirm RIGHT.
        val rightOut = d.run(1200) { frame(it, g = 0.07f, up = 0.10f) }
        assertEquals(listOf(GazeZone.RIGHT), d.confirms(rightOut).map { it.second.confirmedZone })

        // Wait past cooldown, look LEFT (-0.15): must confirm LEFT.
        d.run(700) { frame(it, g = -0.04f, up = 0.10f) }
        val leftOut = d.run(1200) { frame(it, g = -0.15f, up = 0.10f) }
        assertEquals(listOf(GazeZone.LEFT), d.confirms(leftOut).map { it.second.confirmedZone })

        // Wait past cooldown, look UP at realistic portrait lookUp (0.31): must confirm UP_RETRY.
        d.run(700) { frame(it, g = -0.04f, up = 0.10f) }
        val upOut = d.run(1200) { frame(it, g = -0.04f, up = 0.31f) }
        assertEquals(listOf(GazeZone.UP_RETRY), d.confirms(upOut).map { it.second.confirmedZone })
    }

    @Test
    fun calibrationRejectsFlatOrInvertedGazeAndKeepsPreviousProfile() {
        for ((leftG, rightG) in listOf(0f to 0f, 0.2f to -0.2f, -0.01f to 0.01f)) {
            val s = GazeSelectorImpl()
            s.startCalibration()
            var ts = 0L
            while (ts <= 4_500L + 33L) {
                val g = when {
                    ts < 1500 -> 0f
                    ts < 3000 -> leftG
                    else -> rightG
                }
                s.feedCalibrationFrame(frame(ts, g = g))
                ts += 33
            }
            assertFalse("expected invalid for left=$leftG right=$rightG", s.lastCalibrationValid)
            assertEquals(GazeSelectorImpl.DEFAULT_PROFILE, s.getCalibrationProfile())
            assertNotNull(s.lastCalibrationDiagnostics)
            assertFalse(s.lastCalibrationDiagnostics!!.valid)
        }
    }

    @Test
    fun calibrationWithAllBlinkedBucketKeepsPreviousProfile() {
        val s = GazeSelectorImpl()
        s.startCalibration()
        var ts = 0L
        while (ts <= 4_500L + 33L) {
            val blink = if (ts in 1500 until 3000) 0.9f else 0f
            s.feedCalibrationFrame(frame(ts, g = 0.2f, blink = blink))
            ts += 33
        }
        assertEquals(CalibrationStep.COMPLETE, s.currentCalibrationStep)
        assertFalse(s.lastCalibrationValid)
        assertEquals(GazeSelectorImpl.DEFAULT_PROFILE, s.getCalibrationProfile())
    }

    @Test
    fun calibratedProfileIsUsedForClassification() {
        val s = GazeSelectorImpl()
        s.startCalibration()
        var ts = 0L
        while (ts <= 4_500L + 33L) {
            val g = when { ts < 1500 -> 0.3f; ts < 3000 -> -0.2f; else -> 0.9f }
            s.feedCalibrationFrame(frame(ts, g = g))
            ts += 33
        }
        // centre 0.3 => left = min(0.3-0.275, 0.12) = 0.025; raw g 0.0 is now LEFT.
        val d = Driver(s, ts = 10_000L)
        val out = d.run(200) { frame(it, g = 0.0f) }
        assertEquals(GazeZone.LEFT, out.last().second.activeZone)
    }

    // ------------------------------------------------------------------ centre re-arm rule

    @Test
    fun restingOnCentreAtActivationDoesNotConfirmAfter800ms() {
        val d = Driver(GazeSelectorImpl())
        d.run(1000, active = false) { frame(it, g = gCenter) }
        val out = d.run(800) { frame(it, g = gCenter) }
        assertTrue(out.all { it.second.activeZone == GazeZone.CENTER })
        assertTrue(out.all { !it.second.centerArmed })
        assertTrue(out.all { it.second.dwellProgress == 0f })
        assertTrue(d.confirms(out).isEmpty())
    }

    @Test
    fun restingOnCentreConfirmsOnlyAfterSettleGracePlusDwell() {
        val d = Driver(GazeSelectorImpl())
        d.run(500, active = false) { frame(it, g = gCenter) }
        val t0 = d.ts
        val out = d.run(2500) { frame(it, g = gCenter) }
        val confirms = d.confirms(out)
        assertEquals(1, confirms.size)
        val (tc, st) = confirms.single()
        assertEquals(GazeZone.CENTER, st.confirmedZone)
        assertTrue("confirmed too early: ${tc - t0}", tc - t0 >= 900 + 750)
        assertTrue("confirmed too late: ${tc - t0}", tc - t0 <= 900 + 750 + 150)
        // Armed flag flips once grace elapsed.
        val firstArmed = out.first { it.second.centerArmed }.first
        assertTrue(firstArmed - t0 in 900L..1000L)
    }

    @Test
    fun glanceAwayAndBackArmsCentreImmediately() {
        val d = Driver(GazeSelectorImpl())
        d.run(300, active = false) { frame(it, g = gCenter) }
        d.run(200) { frame(it, g = gCenter) }
        val glance = d.run(300) { frame(it, g = gLeft) }
        assertTrue(glance.any { it.second.activeZone == GazeZone.LEFT })
        assertTrue(glance.last().second.centerArmed)
        val tBack = d.ts
        val back = d.run(1500) { frame(it, g = gCenter) }
        val c = d.confirms(back)
        assertEquals(1, c.size)
        assertEquals(GazeZone.CENTER, c.single().second.confirmedZone)
        // Well before the settle path (900 + 750) would have allowed it.
        assertTrue(c.single().first - tBack < 900 + 750)
        assertTrue(c.single().first - tBack >= 750)
    }

    @Test
    fun activationOffCentreIsArmedImmediately() {
        val d = Driver(GazeSelectorImpl())
        val first = d.run(33) { frame(it, g = gRight) }
        assertTrue(first.single().second.centerArmed)
    }

    @Test
    fun brieflyNoneJitterDoesNotArmCentre() {
        val d = Driver(GazeSelectorImpl())
        d.run(200) { frame(it, g = gCenter) }
        // Alternate centre and deadband single frames (boundary jitter, < 100 ms away each time).
        val out = d.run(1200) { t -> frame(t, g = if ((t / 33) % 3 == 0L) 0.15f else 0.034f) }
        assertTrue(out.none { it.second.confirmedZone != null })
        assertTrue(out.all { !it.second.centerArmed })
    }

    @Test
    fun resetDwellReRequiresCentreArming() {
        val s = GazeSelectorImpl()
        val d = Driver(s)
        d.run(100) { frame(it, g = gLeft) }
        d.run(300) { frame(it, g = gCenter) }
        assertTrue(d.states.last().second.centerArmed)
        s.resetDwell()
        val out = d.run(1200) { frame(it, g = gCenter) }
        assertFalse(out.first().second.centerArmed)
        assertTrue(d.confirms(out).isEmpty())
    }

    // ------------------------------------------------------------------ L / C / R / Up confirmation

    private fun assertConfirmsOnceWithCooldown(target: GazeZone, make: (Long) -> GazeRawFrame) {
        val d = Driver(GazeSelectorImpl())
        // Start looking elsewhere so centre is armed where relevant.
        d.run(200) { frame(it, g = if (target == GazeZone.LEFT) gRight else gLeft) }
        val out = d.run(3000, make = make)
        val confirms = d.confirms(out)
        assertTrue(confirms.isNotEmpty())
        val (t1, s1) = confirms.first()
        assertEquals(target, s1.confirmedZone)
        // Exactly one tick: next frame has no confirmation.
        val idx = out.indexOfFirst { it.first == t1 }
        assertNull(out[idx + 1].second.confirmedZone)
        assertEquals(0f, out[idx + 1].second.dwellProgress, 0f)
        // No re-trigger inside the 600 ms cooldown (+ dwell, since dwell restarts after cooldown).
        val within = confirms.filter { it.first > t1 && it.first < t1 + 600 }
        assertTrue(within.isEmpty())
        if (confirms.size > 1) assertTrue(confirms[1].first - t1 >= 600 + 750)
    }

    @Test
    fun leftConfirms() = assertConfirmsOnceWithCooldown(GazeZone.LEFT) { frame(it, g = gLeft) }

    @Test
    fun rightConfirms() = assertConfirmsOnceWithCooldown(GazeZone.RIGHT) { frame(it, g = gRight) }

    @Test
    fun centreConfirms() = assertConfirmsOnceWithCooldown(GazeZone.CENTER) { frame(it, g = gCenter) }

    @Test
    fun upRetryConfirms() = assertConfirmsOnceWithCooldown(GazeZone.UP_RETRY) { frame(it, g = gCenter, up = upLook) }

    @Test
    fun centreConfirmRequiresReArmBeforeNextCentrePick() {
        val d = Driver(GazeSelectorImpl())
        d.run(200) { frame(it, g = gLeft) }
        val out = d.run(4000) { frame(it, g = gCenter) }
        val c = d.confirms(out)
        assertTrue(c.size >= 2)
        // Second pick must wait for cooldown + settle grace + dwell, not just cooldown + dwell.
        assertTrue(c[1].first - c[0].first >= 900 + 750)
        assertFalse(out.first { it.first > c[0].first }.second.centerArmed)
    }

    @Test
    fun dwellProgressRisesMonotonicallyWhileHolding() {
        val d = Driver(GazeSelectorImpl())
        d.run(200) { frame(it, g = gCenter) }
        val out = d.run(700) { frame(it, g = gRight) }
        val ps = out.map { it.second.dwellProgress }
        assertTrue(ps.zipWithNext().all { (a, b) -> b >= a })
        assertTrue(ps.last() > 0.6f)
        assertTrue(d.confirms(out).isEmpty())
    }

    @Test
    fun hysteresisKeepsLeftJustInsideThreshold() {
        val d = Driver(GazeSelectorImpl())
        d.run(300) { frame(it, g = gLeft) }
        // -0.11 is inside threshold (-0.12) but within the 20% hysteresis band (to -0.096).
        val out = d.run(300) { frame(it, g = -0.11f) }
        assertTrue(out.all { it.second.activeZone == GazeZone.LEFT })
        // Fresh entry at -0.11 is NOT left (it's the deadband).
        val d2 = Driver(GazeSelectorImpl())
        val out2 = d2.run(300) { frame(it, g = -0.11f) }
        assertEquals(GazeZone.NONE, out2.last().second.activeZone)
    }

    @Test
    fun inactiveSelectionEmitsNoneAndUnarmed() {
        val d = Driver(GazeSelectorImpl())
        val out = d.run(2000, active = false) { frame(it, g = gLeft) }
        assertTrue(out.all {
            it.second.activeZone == GazeZone.NONE && it.second.dwellProgress == 0f &&
                it.second.confirmedZone == null && !it.second.centerArmed
        })
    }

    // ------------------------------------------------------------------ blink gate / face lost

    @Test
    fun shortBlinkFreezesDwell() {
        val d = Driver(GazeSelectorImpl())
        d.run(200) { frame(it, g = gCenter) }
        val before = d.run(500) { frame(it, g = gLeft) }
        val p0 = before.last().second.dwellProgress
        val blink = d.run(300) { frame(it, g = 0.9f, blink = 0.95f) }
        assertTrue(blink.all { it.second.dwellProgress == p0 && it.second.confirmedZone == null })
        assertTrue(blink.all { it.second.activeZone == GazeZone.LEFT })
        // Dwell resumes and completes: total in-zone time ~750 ms, not 500 + 300 blink.
        val after = d.run(400) { frame(it, g = gLeft) }
        val c = d.confirms(after)
        assertEquals(1, c.size)
        assertTrue(c.single().first - after.first().first >= 750 - 500 - 66)
    }

    @Test
    fun blinkNeverConfirmsEvenAtFullDwell() {
        val d = Driver(GazeSelectorImpl())
        d.run(200) { frame(it, g = gCenter) }
        d.run(700) { frame(it, g = gRight) }
        val blink = d.run(400) { frame(it, g = gRight, blink = 0.8f) }
        assertTrue(d.confirms(blink).isEmpty())
    }

    @Test
    fun longBlinkResetsDwell() {
        val d = Driver(GazeSelectorImpl())
        d.run(200) { frame(it, g = gCenter) }
        d.run(600) { frame(it, g = gLeft) }
        val blink = d.run(550) { frame(it, g = gLeft, blink = 0.9f) }
        assertEquals(0f, blink.last().second.dwellProgress, 0f)
        // After the long blink a fresh full dwell is needed.
        val after = d.run(1000) { frame(it, g = gLeft) }
        val c = d.confirms(after)
        assertEquals(1, c.size)
        assertTrue(c.single().first - after.first().first >= 700)
    }

    @Test
    fun faceLostResetsDwell() {
        val s = GazeSelectorImpl()
        val d = Driver(s)
        d.run(200) { frame(it, g = gCenter) }
        val before = d.run(600) { frame(it, g = gRight) }
        assertTrue(before.last().second.dwellProgress > 0.5f)
        s.onFaceLost()
        val after = d.run(600) { frame(it, g = gRight) }
        assertTrue(after.first().second.dwellProgress < 0.1f)
        assertTrue(d.confirms(after).isEmpty())
    }

    @Test
    fun timestampGapResetsDwellAndArming() {
        val d = Driver(GazeSelectorImpl())
        d.run(200) { frame(it, g = gLeft) }
        d.run(600) { frame(it, g = gCenter) }
        d.ts += 800 // tracking gap
        val out = d.run(800) { frame(it, g = gCenter) }
        assertFalse(out.first().second.centerArmed)
        assertTrue(d.confirms(out).isEmpty())
    }

    // ------------------------------------------------------------------ speak chip (Look Down ~2 s)

    @Test
    fun speakChipConfirmsDownAfterTwoSecondDwellOnlyWithSentence() {
        val s = GazeSelectorImpl()
        var ts = 0L
        // Empty sentence: never anything.
        repeat(90) {
            val st = s.processSpeakChipFrame(frame(ts, down = downLook), sentenceNonEmpty = false)
            assertEquals(GazeZone.NONE, st.activeZone)
            assertNull(st.confirmedZone)
            ts += 33
        }
        // Enabled while eyes already down -> must look away first.
        val already = ArrayList<GazeUiState>()
        repeat(90) { already += s.processSpeakChipFrame(frame(ts, down = downLook), true); ts += 33 }
        assertTrue(already.none { it.confirmedZone != null })
        repeat(5) { s.processSpeakChipFrame(frame(ts, down = 0.1f), true); ts += 33 }
        // Brief 1.2 s glance down must NOT speak (requires ~2 s dwell).
        val glance = ArrayList<GazeUiState>()
        repeat(36) { glance += s.processSpeakChipFrame(frame(ts, down = downLook), true); ts += 33 }
        assertTrue(glance.none { it.confirmedZone != null })
        assertTrue(glance.last().dwellProgress in 0.5f..0.7f)
        repeat(25) { s.processSpeakChipFrame(frame(ts, down = 0.1f), true); ts += 33 }

        val start = ts
        val held = ArrayList<Pair<Long, GazeUiState>>()
        repeat(90) { held += ts to s.processSpeakChipFrame(frame(ts, down = downLook), true); ts += 33 }
        val c = held.filter { it.second.confirmedZone != null }
        assertEquals(1, c.size)
        assertEquals(GazeZone.DOWN_SPEAK, c.single().second.confirmedZone)
        assertTrue("Expected ~2000ms dwell, got ${c.single().first - start}", c.single().first - start in 1900L..2150L)
    }

    @Test
    fun speakChipBlinkGatedAndCooldown() {
        val s = GazeSelectorImpl()
        var ts = 0L
        repeat(3) { s.processSpeakChipFrame(frame(ts, down = 0.1f), true); ts += 33 }
        val states = ArrayList<Pair<Long, GazeUiState>>()
        // Blink with down-ish values never accumulates.
        repeat(90) { states += ts to s.processSpeakChipFrame(frame(ts, down = downLook, blink = 0.9f), true); ts += 33 }
        assertTrue(states.all { it.second.dwellProgress == 0f && it.second.confirmedZone == null })
        repeat(75) { states += ts to s.processSpeakChipFrame(frame(ts, down = downLook), true); ts += 33 }
        val first = states.first { it.second.confirmedZone != null }.first
        // Look away briefly, then back down during cooldown: no second fire before cooldown + dwell.
        repeat(3) { states += ts to s.processSpeakChipFrame(frame(ts, down = 0.1f), true); ts += 33 }
        repeat(130) { states += ts to s.processSpeakChipFrame(frame(ts, down = downLook), true); ts += 33 }
        val all = states.filter { it.second.confirmedZone != null }.map { it.first }
        assertEquals(2, all.size)
        assertTrue(all[1] - first >= GazeSelectorImpl.SPEAK_CHIP_COOLDOWN_MS + GazeSelectorImpl.SPEAK_CHIP_DWELL_MS - 100L)
    }

    @Test
    fun speakChipDoesNotRefireWhileStillLookingDown() {
        val s = GazeSelectorImpl()
        var ts = 0L
        repeat(3) { s.processSpeakChipFrame(frame(ts, down = 0.1f), true); ts += 33 }
        var count = 0
        repeat(200) { if (s.processSpeakChipFrame(frame(ts, down = downLook), true).confirmedZone != null) count++; ts += 33 }
        assertEquals(1, count)
    }

    // ------------------------------------------------------------------ double blink

    @Test
    fun doubleBlinkDetectedWithin500msOnly() {
        val s = GazeSelectorImpl()
        var ts = 0L
        fun feed(blink: Float): GazeUiState = s.processFrame(frame(ts, blink = blink), false).also { ts += 33 }
        repeat(3) { feed(0f) }
        val seq = listOf(0.9f, 0.9f, 0.1f, 0.1f, 0.9f) // two peaks ~132 ms apart
        val res = seq.map { feed(it) }
        assertTrue(res.last().doubleBlinkDetected)
        assertEquals(1, res.count { it.doubleBlinkDetected })

        // Peaks > 500 ms apart -> no detection.
        repeat(30) { feed(0f) }
        feed(0.9f)
        repeat(17) { feed(0f) }
        assertFalse(feed(0.9f).doubleBlinkDetected)

        // Partial reopen (never < 0.30) is one long blink, not two.
        repeat(30) { feed(0f) }
        val partial = listOf(0.9f, 0.5f, 0.9f).map { feed(it) }
        assertTrue(partial.none { it.doubleBlinkDetected })
    }

    @Test
    fun doubleBlinkNeverConfirmsAWord() {
        val d = Driver(GazeSelectorImpl())
        // Eyes in the L/C deadband while double-blinking repeatedly: signal fires, nothing confirms.
        val out = d.run(3000) { t -> frame(t, g = -0.09f, blink = if ((t / 33) % 8 < 2) 0.9f else 0f) }
        assertTrue(out.count { it.second.doubleBlinkDetected } >= 3)
        assertTrue(d.confirms(out).isEmpty())
    }

    // ------------------------------------------------------------------ Midas-touch simulation

    private class SimResult(
        val confirmations: Int,
        val blinks: Int,
        val glances: Int,
        val zoneFrames: Map<GazeZone, Int>,
        val firstConfirmTrace: String?,
    )

    /**
     * 2-minute, 30 fps synthetic session of a user scanning the three cards (fixations 150-430 ms,
     * always moving on to a different card), with selection periodically deactivated for 1 s
     * (mouthing the next word) and resumed while eyes rest on the centre card, plus 34 natural
     * blinks (100-300 ms within a fixation, with ramped lids and garbage gaze values) and 20 accidental 250 ms
     * glances (to the far left/right edge away from the current card, or up).
     */
    private fun simulateMidas(
        seed: Long,
        noiseSigma: Float = 0.010f,
        fixationOffset: Float = 0.018f,
    ): SimResult {
        val n = 3600
        val rnd = Random(seed)
        val ts = LongArray(n) { it * 1000L / 30 }
        val g = FloatArray(n)
        val up = FloatArray(n) { 0.08f + 0.04f * rnd.nextGaussian().toFloat() }
        val blink = FloatArray(n) { 0.05f + 0.03f * rnd.nextFloat() }
        val active = BooleanArray(n)
        val cardPos = floatArrayOf(gLeft + 0.01f, 0f, gRight - 0.01f) // L -0.17, C 0, R +0.17
        val cardAt = IntArray(n) { 1 } // planned card identity, independent of frame noise
        val fixId = IntArray(n) { -1 } // fixation index per frame (-1 = saccade / inactive)
        var fixCounter = 0

        // Base scanning sequence in segments: 1 s inactive (mouthing, eyes centre) + 7 s active.
        var f = 0
        while (f < n) {
            val inactiveEnd = minOf(n, f + 30)
            while (f < inactiveEnd) { g[f] = 0f; active[f] = false; f++ }
            val segEnd = minOf(n, f + 210)
            // Rest on the centre card (reading the Top-1 word) 300-600 ms.
            val rest = 9 + rnd.nextInt(10)
            var card = 1
            var k = 0
            fixCounter++
            while (k < rest && f < segEnd) { g[f] = 0f; active[f] = true; fixId[f] = fixCounter; f++; k++ }
            while (f < segEnd) {
                var next = rnd.nextInt(3)
                while (next == card) next = rnd.nextInt(3)
                // One saccade frame in between.
                g[f] = (cardPos[card] + cardPos[next]) / 2f; cardAt[f] = next; active[f] = true; f++
                card = next
                val fixFrames = 5 + rnd.nextInt(9) // 167-433 ms
                val offset = (2f * rnd.nextFloat() - 1f) * fixationOffset
                k = 0
                fixCounter++
                while (k < fixFrames && f < segEnd) {
                    g[f] = cardPos[card] + offset; cardAt[f] = card; active[f] = true; fixId[f] = fixCounter; f++; k++
                }
            }
        }
        for (i in 0 until n) g[i] += noiseSigma * rnd.nextGaussian().toFloat()

        // Event slots: 54 slots of ~2.2 s, 34 blinks + 20 glances, shuffled.
        val kinds = (List(34) { 0 } + List(20) { 1 }).toMutableList()
        java.util.Collections.shuffle(kinds, rnd)
        val slot = n / kinds.size
        var blinks = 0
        var glances = 0
        kinds.forEachIndexed { idx, kind ->
            var start = idx * slot + rnd.nextInt(slot - 10)
            if (kind == 0) {
                val len = 3 + rnd.nextInt(7) // 100-300 ms
                // Natural blinks fall within a fixation: the same fixation is visible before and
                // after the lids close (a whole card fixation cannot happen with eyes shut).
                for (attempt in 0 until 200) {
                    val cand = idx * slot + 1 + rnd.nextInt(slot - 11)
                    if (fixId[cand - 1] >= 0 && fixId[cand - 1] == fixId[minOf(n - 1, cand + len)]) {
                        start = cand
                        break
                    }
                }
                val profile = FloatArray(len) { j ->
                    val edge = minOf(j, len - 1 - j)
                    when (edge) { 0 -> 0.55f; else -> 0.85f + 0.1f * rnd.nextFloat() }
                }
                for (j in 0 until len) {
                    blink[start + j] = profile[j]
                    g[start + j] = (rnd.nextFloat() - 0.5f) * 2f // garbage gaze under closed lids
                    up[start + j] = 0.3f * rnd.nextFloat()
                }
                // Half-closed lid frames around the blink (below the gate).
                if (start > 0) blink[start - 1] = 0.35f
                if (start + len < n) blink[start + len] = 0.3f
                blinks++
            } else {
                val len = 8 // ~250 ms at 30 fps
                // Glance away from the planned cards it interrupts and resumes, including saccades.
                // Noisy midpoint samples cannot reliably identify the next card at phone scale.
                val busy = (maxOf(0, start - 1)..minOf(n - 1, start + len + 2))
                    .map { cardAt[it] - 1 }.toSet()
                val options = listOf(-1, 1, 2).filter { it !in busy }
                val dir = options[rnd.nextInt(options.size)]
                for (j in 0 until len) {
                    if (dir == 2) up[start + j] = 0.75f + 0.05f * rnd.nextFloat()
                    else g[start + j] = dir * 0.27f
                }
                glances++
            }
        }

        val s = GazeSelectorImpl()
        var confirmations = 0
        val zoneFrames = HashMap<GazeZone, Int>()
        val trace = ArrayList<String>()
        var firstTrace: String? = null
        for (i in 0 until n) {
            val st = s.processFrame(frame(ts[i], g = g[i], blink = blink[i], up = up[i]), active[i])
            trace += "#$i a=${active[i]} g=${"%.2f".format(g[i])} b=${"%.2f".format(blink[i])} " +
                "u=${"%.2f".format(up[i])} f=${"%.2f".format(s.lastFusedSignal())} z=${st.activeZone} " +
                "p=${"%.2f".format(st.dwellProgress)} arm=${st.centerArmed} c=${st.confirmedZone}"
            if (st.confirmedZone != null) {
                confirmations++
                if (firstTrace == null) firstTrace = trace.takeLast(40).joinToString("\n")
            }
            zoneFrames.merge(st.activeZone, 1, Int::plus)
        }
        return SimResult(confirmations, blinks, glances, zoneFrames, firstTrace)
    }

    @Test
    fun twoMinuteMidasTouchSimulationHasZeroFalsePositives() {
        // Run every seed in both regimes before asserting, so failures cannot hide later counts.
        val realistic = (1L..10L).map { simulateMidas(it) }
        val stress = (1L..10L).map { simulateMidas(it, noiseSigma = 0.025f, fixationOffset = 0.05f) }
        for ((label, results) in listOf("realistic" to realistic, "high-noise stress" to stress)) {
            println("Midas $label seeds 1..10 false positives: ${results.map { it.confirmations }}; total=${results.sumOf { it.confirmations }}")
            results.forEachIndexed { index, r ->
                assertEquals(34, r.blinks)
                assertEquals(20, r.glances)
                // Sanity: both regimes really exercised every zone.
                for (z in listOf(GazeZone.LEFT, GazeZone.CENTER, GazeZone.RIGHT, GazeZone.UP_RETRY)) {
                    assertTrue("$label seed ${index + 1} never visited $z", (r.zoneFrames[z] ?: 0) > 0)
                }
            }
        }
        realistic.forEachIndexed { index, r ->
            assertEquals("false positives for seed ${index + 1}:\n${r.firstConfirmTrace}", 0, r.confirmations)
        }
    }

    @Test
    fun deliberateNoisyDwellWithBlinkStillConfirms() {
        val rnd = Random(3)
        val d = Driver(GazeSelectorImpl())
        d.run(300) { frame(it, g = gCenter + 0.02f * rnd.nextGaussian().toFloat()) }
        val t0 = d.ts
        val out = d.run(1300) { t ->
            val inBlink = t - t0 in 400L..550L
            frame(t, g = gRight + 0.03f * rnd.nextGaussian().toFloat(), blink = if (inBlink) 0.9f else 0.05f)
        }
        val c = d.confirms(out)
        assertNotNull(c.firstOrNull())
        assertEquals(GazeZone.RIGHT, c.first().second.confirmedZone)
    }
}
