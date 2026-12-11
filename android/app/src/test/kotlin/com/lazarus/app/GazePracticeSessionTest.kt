package com.lazarus.app

import com.lazarus.app.ui.GazePracticeSession
import com.lazarus.app.ui.PracticePhase
import com.lazarus.app.ui.TrialOutcome
import com.lazarus.contracts.GazeRawFrame
import com.lazarus.contracts.GazeZone
import com.lazarus.gaze.GazeSelectorImpl
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.random.Random

class GazePracticeSessionTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val profile = GazeSelectorImpl.DEFAULT_PROFILE
    private val prompts = ArrayList<String>()

    private fun session(
        order: List<GazeZone>? = null,
        seed: Int = 7,
    ) = GazePracticeSession(
        profile = profile,
        onSpeakPrompt = { prompts.add(it) },
        random = Random(seed),
        trialOrder = order,
    )

    /** Zone signals expressed as fused gaze `g` (iris carries it: 0.55 * iris). */
    private fun frame(ts: Long, g: Float, up: Float = 0f, blink: Float = 0f) = GazeRawFrame(
        timestampMs = ts,
        irisHorizontalRatio = g / 0.55f,
        lookLeftBlendshape = 0f,
        lookRightBlendshape = 0f,
        lookUpBlendshape = up,
        blinkLeft = blink,
        blinkRight = blink,
        headYawDeg = 0f,
    )

    private val gLeft = -0.7f
    private val gRight = 0.7f
    private val gCenter = 0f
    private val gDeadband = profile.centerBaseline + 0.75f * (profile.rightThreshold - profile.centerBaseline) // between centre band (0.55x) and rightThreshold -> NONE

    private fun GazePracticeSession.feed(from: Long, durationMs: Long, g: Float, up: Float = 0f, stepMs: Long = 33L): Long {
        var t = from
        val end = from + durationMs
        while (t < end) {
            onGazeFrame(frame(t, g, up))
            t += stepMs
        }
        return t
    }

    private fun gazeFor(zone: GazeZone): Pair<Float, Float> = when (zone) {
        GazeZone.LEFT -> gLeft to 0f
        GazeZone.RIGHT -> gRight to 0f
        GazeZone.UP_RETRY -> gCenter to 0.6f
        else -> gCenter to 0f
    }

    private val cycle = listOf(GazeZone.LEFT, GazeZone.RIGHT, GazeZone.UP_RETRY, GazeZone.CENTER)
    private val fixedOrder = List(20) { cycle[it % 4] }

    /** Feed frames until the session has recorded [n] trial results or [maxMs] elapses. */
    private fun GazePracticeSession.feedUntilResults(n: Int, from: Long, g: Float, up: Float = 0f, maxMs: Long = 9_000L): Long {
        var t = from
        val end = from + maxMs
        while (trialResults().size < n && t < end) {
            onGazeFrame(frame(t, g, up))
            t += 33L
        }
        return t
    }

    @Test
    fun trialOrderIsBalancedFiveOfEachZoneAndShuffled() {
        val a = GazePracticeSession.balancedTrialOrder(Random(1))
        val b = GazePracticeSession.balancedTrialOrder(Random(2))
        assertEquals(20, a.size)
        GazePracticeSession.PRACTICE_ZONES.forEach { z -> assertEquals(5, a.count { it == z }) }
        assertFalse(GazeZone.NONE in a)
        assertTrue("different seeds should shuffle differently", a != b)
        assertTrue("shuffled, not grouped", a != a.sortedBy { it.ordinal })
        assertEquals(a, session(seed = 1).trialOrder)
    }

    @Test
    fun sessionRejectsUnbalancedOrInvalidTrialOrders() {
        runCatching { session(order = List(19) { GazeZone.LEFT }) }.let { assertTrue(it.isFailure) }
        runCatching { session(order = List(20) { GazeZone.NONE }) }.let { assertTrue(it.isFailure) }
    }

    @Test
    fun startSpeaksFirstPromptAndPromptsMapToSpokenText() {
        assertEquals("Look Left", GazePracticeSession.promptFor(GazeZone.LEFT))
        assertEquals("Look Centre", GazePracticeSession.promptFor(GazeZone.CENTER))
        assertEquals("Look Right", GazePracticeSession.promptFor(GazeZone.RIGHT))
        assertEquals("Look Up", GazePracticeSession.promptFor(GazeZone.UP_RETRY))

        val s = session(order = fixedOrder)
        assertEquals(PracticePhase.READY, s.state.value.phase)
        s.start(1_000L)
        s.start(1_000L) // idempotent: no second prompt
        assertEquals(listOf("Look Left"), prompts)
        assertEquals(PracticePhase.TRIALS, s.state.value.phase)
        assertEquals(GazeZone.LEFT, s.state.value.target)
        assertEquals(1, s.state.value.trialNumber)
    }

    @Test
    fun hitAutoAdvancesAfterFeedbackPauseAndSpeaksNextPrompt() {
        val s = session(order = fixedOrder)
        s.start(0L)
        val t = s.feedUntilResults(1, 0L, gLeft)
        val r = s.trialResults().single()
        assertEquals(TrialOutcome.HIT, r.outcome)
        assertEquals(GazeZone.LEFT, r.confirmedZone)
        assertTrue("dwell latency >= dwell duration", (r.latencyMs ?: 0L) >= 700L)
        assertFalse(r.centreRearmViolation)
        assertTrue(s.state.value.inFeedback)
        assertEquals(1, s.state.value.trialsHitsSoFar)
        assertEquals(listOf("Look Left"), prompts)

        val confirmTs = t - 33L
        s.tick(confirmTs + 899L)
        assertTrue("still in 900 ms feedback pause", s.state.value.inFeedback)
        assertEquals(1, s.state.value.trialNumber)
        s.tick(confirmTs + 900L)
        assertFalse(s.state.value.inFeedback)
        assertEquals(2, s.state.value.trialNumber)
        assertEquals(GazeZone.RIGHT, s.state.value.target)
        assertEquals(listOf("Look Left", "Look Right"), prompts)
    }

    @Test
    fun confirmsDuringFeedbackPauseAreIgnored() {
        val s = session(order = fixedOrder)
        s.start(0L)
        val t = s.feedUntilResults(1, 0L, gLeft)
        // Keep staring LEFT through the pause; no extra result may appear for trial 1.
        s.feed(t, 850L, gLeft)
        assertEquals(1, s.trialResults().size)
    }

    @Test
    fun wrongZoneConfirmIsAMissAndAdvances() {
        val s = session(order = fixedOrder) // trial 1 target LEFT
        s.start(0L)
        s.feedUntilResults(1, 0L, gRight)
        val r = s.trialResults().single()
        assertEquals(TrialOutcome.MISS, r.outcome)
        assertEquals(GazeZone.RIGHT, r.confirmedZone)
        assertEquals(0, s.state.value.trialsHitsSoFar)
        assertTrue(s.state.value.inFeedback)
        assertEquals(TrialOutcome.MISS, s.state.value.lastOutcome)
    }

    @Test
    fun noConfirmTimesOutAtEightSeconds() {
        val s = session(order = fixedOrder)
        s.start(0L)
        s.feed(0L, 7_900L, gDeadband)
        assertTrue(s.trialResults().isEmpty())
        s.feed(7_900L, 200L, gDeadband)
        val r = s.trialResults().single()
        assertEquals(TrialOutcome.TIMEOUT, r.outcome)
        assertNull(r.confirmedZone)
        assertNull(r.latencyMs)
        assertTrue(r.trialElapsedMs >= 8_000L)
        assertTrue(s.state.value.inFeedback)
    }

    @Test
    fun tickAloneCanTimeOutWithoutCameraFrames() {
        val s = session(order = fixedOrder)
        s.start(100L)
        s.tick(8_099L)
        assertTrue(s.trialResults().isEmpty())
        s.tick(8_100L)
        assertEquals(TrialOutcome.TIMEOUT, s.trialResults().single().outcome)
        s.tick(9_000L)
        assertEquals(2, s.state.value.trialNumber)
    }

    @Test
    fun twentyTrialsThenMidasAutoStartsAndSpeaksInstruction() {
        val s = session(order = fixedOrder)
        s.start(0L)
        var now = 0L
        repeat(20) {
            now += 8_000L
            s.tick(now) // timeout
            assertEquals(it + 1, s.trialResults().size)
            now += 900L
            s.tick(now) // feedback done -> next trial or MIDAS
        }
        assertEquals(PracticePhase.MIDAS, s.state.value.phase)
        assertEquals(20, s.trialResults().size)
        // 20 trial prompts, then exactly one Midas instruction.
        assertEquals(21, prompts.size)
        assertEquals(fixedOrder.map(GazePracticeSession::promptFor), prompts.take(20))
        assertEquals(GazePracticeSession.MIDAS_PROMPT, prompts.last())
        assertEquals(GazePracticeSession.MIDAS_DURATION_MS, s.state.value.midasRemainingMs)
    }

    private fun sessionInMidas(): Pair<GazePracticeSession, Long> {
        val s = session(order = fixedOrder)
        s.start(0L)
        var now = 0L
        repeat(20) {
            now += 8_000L
            s.tick(now)
            now += 900L
            s.tick(now)
        }
        assertEquals(PracticePhase.MIDAS, s.state.value.phase)
        return s to now
    }

    @Test
    fun midasWithNoConfirmsPassesAfterSixtySeconds() {
        val (s, start) = sessionInMidas()
        val end = s.feed(start, 59_900L, gDeadband)
        assertEquals(PracticePhase.MIDAS, s.state.value.phase)
        s.feed(end, 300L, gDeadband)
        assertEquals(PracticePhase.SUMMARY, s.state.value.phase)
        val summary = s.state.value.summary!!
        assertEquals(0, summary.midasPicks)
        assertTrue(summary.midasCompleted)
        assertTrue(summary.midasPass)
        assertEquals(0, summary.hits)
        assertEquals(20, summary.results.count { it.outcome == TrialOutcome.TIMEOUT })
    }

    @Test
    fun midasCountsEveryAccidentalConfirm() {
        val (s, start) = sessionInMidas()
        s.feed(start, 5_000L, gLeft)
        val picks = s.state.value.midasPicks
        assertTrue("sustained LEFT gaze must produce accidental picks", picks >= 2)
        val confirmLines = s.capturedLogLines().count { it.startsWith("LAZARUS_GAZE confirm zone=LEFT") }
        assertEquals(picks, confirmLines)
        s.finishMidas(start + 5_000L)
        val summary = s.state.value.summary!!
        assertEquals(PracticePhase.SUMMARY, s.state.value.phase)
        assertEquals(picks, summary.midasPicks)
        assertFalse(summary.midasPass)
    }

    @Test
    fun skippingMidasEarlyIsIncompleteNotPass() {
        val (s, start) = sessionInMidas()
        s.feed(start, 3_000L, gDeadband)
        s.finishMidas(start + 3_000L)
        val summary = s.state.value.summary!!
        assertEquals(0, summary.midasPicks)
        assertFalse(summary.midasCompleted)
        assertFalse(summary.midasPass)
        assertTrue(summary.midasElapsedMs in 2_900L..3_100L)
    }

    @Test
    fun centreTargetCannotConfirmWhileRestingBeforeRearmSettleGrace() {
        // Eyes already resting on CENTER when the trial starts: must not auto-confirm immediately.
        val s = session(order = listOf(GazeZone.CENTER) + List(19) { GazeZone.LEFT })
        s.start(0L)
        var t = s.feed(0L, 800L, gCenter)
        assertTrue(s.trialResults().isEmpty())
        assertFalse("selector must report centre unarmed while settling", s.state.value.gaze.centerArmed)
        assertEquals(0f, s.state.value.gaze.dwellProgress, 0f)
        t = s.feed(t, 600L, gCenter)
        assertTrue("no centre confirm inside settle grace + dwell", s.trialResults().isEmpty())
        s.feedUntilResults(1, t, gCenter)
        val r = s.trialResults().single()
        assertEquals(TrialOutcome.HIT, r.outcome)
        assertTrue("settle grace (900) + dwell (750) minus slack", r.trialElapsedMs >= 1_500L)
        assertFalse(r.centreRearmViolation)
        assertTrue(s.capturedLogLines().any { it.startsWith("LAZARUS_GAZE confirm zone=CENTER") && it.endsWith("centerArmed=true") })
        assertEquals(0, s.state.value.summary?.centreRearmViolations ?: 0)
    }

    @Test
    fun lookingAwayAndBackRearmsCentreFasterThanSettleGrace() {
        val s = session(order = listOf(GazeZone.CENTER) + List(19) { GazeZone.LEFT })
        s.start(0L)
        var t = s.feed(0L, 200L, gLeft) // clearly away: arms immediately
        t = s.feed(t, 100L, gCenter)
        s.feedUntilResults(1, t, gCenter)
        val r = s.trialResults().single()
        assertEquals(TrialOutcome.HIT, r.outcome)
        assertTrue("re-armed by leaving and returning, well under grace + dwell", r.trialElapsedMs < 1_500L)
    }

    @Test
    fun rearmViolationRuleOnlyFlagsUnarmedCentreConfirms() {
        assertTrue(GazePracticeSession.isCentreRearmViolation(GazeZone.CENTER, false))
        assertFalse(GazePracticeSession.isCentreRearmViolation(GazeZone.CENTER, true))
        assertFalse(GazePracticeSession.isCentreRearmViolation(GazeZone.LEFT, false))
        assertFalse(GazePracticeSession.isCentreRearmViolation(GazeZone.UP_RETRY, false))
    }

    @Test
    fun faceLostAndBlinkFramesNeverConfirm() {
        val s = session(order = fixedOrder)
        s.start(0L)
        var t = 0L
        while (t < 3_000L) {
            s.onFaceLost(t)
            t += 33L
        }
        while (t < 6_000L) {
            s.onGazeFrame(frame(t, gLeft, blink = 0.9f))
            t += 33L
        }
        assertTrue(s.trialResults().isEmpty())
    }

    @Test
    fun medianLatencyAndPerZoneAccuracyInSummary() {
        val s = session(order = fixedOrder)
        s.start(0L)
        var t = 0L
        repeat(20) { i ->
            val (g, up) = gazeFor(fixedOrder[i])
            t = s.feedUntilResults(i + 1, t, g, up)
            t += 900L
            s.tick(t)
        }
        assertEquals(PracticePhase.MIDAS, s.state.value.phase)
        s.finishMidas(t + 1_000L)
        val summary = s.state.value.summary!!
        assertEquals(20, summary.results.size)
        assertEquals(summary.hits, summary.zoneStats.sumOf { it.hits })
        assertTrue(summary.zoneStats.all { it.total == 5 })
        assertEquals(listOf(GazeZone.LEFT, GazeZone.CENTER, GazeZone.RIGHT, GazeZone.UP_RETRY), summary.zoneStats.map { it.zone })
        assertTrue("LEFT/RIGHT/UP should hit every time", summary.zoneStats.filter { it.zone != GazeZone.CENTER }.all { it.hits == 5 })
        assertTrue((summary.medianLatencyMs ?: 0L) >= 700L)
        assertEquals(0, summary.centreRearmViolations)
        assertEquals(GazePracticeSession.median(listOf(1L, 3L, 2L)), 2L)
        assertEquals(GazePracticeSession.median(listOf(1L, 2L, 3L, 10L)), 2L)
        assertNull(GazePracticeSession.median(emptyList()))
    }

    @Test
    fun savesStructuredJsonAndDiagLogToDisk() {
        val s = session(order = fixedOrder)
        s.start(0L)
        val t = s.feedUntilResults(1, 0L, gLeft)
        s.tick(t + 900L)
        // Finish via MIDAS skip path: speed through remaining trials by timeout ticks.
        var now = t + 900L
        repeat(19) {
            now += 8_000L
            s.tick(now)
            now += 900L
            s.tick(now)
        }
        s.feed(now, 500L, gDeadband)
        s.finishMidas(now + 500L)
        assertEquals(PracticePhase.SUMMARY, s.state.value.phase)

        val dir = tmp.newFolder("gaze_practice")
        val saved = s.saveTo(dir, epochMs = 1_700_000_000_123L).getOrThrow()
        assertEquals("practice_1700000000123.json", saved.jsonFile.name)
        assertEquals("practice_1700000000123_diag.log", saved.diagLogFile.name)
        assertTrue(saved.jsonFile.isFile && saved.diagLogFile.isFile)
        assertEquals(saved.jsonFile.absolutePath, s.state.value.savedPath)
        assertEquals(saved.diagLogFile.absolutePath, s.state.value.savedLogPath)
        assertNull(s.state.value.saveError)

        val json = Json.parseToJsonElement(saved.jsonFile.readText()).jsonObject
        assertEquals("lazarus_gaze_practice_v1", json["schema"]!!.jsonPrimitive.content)
        assertEquals(20, json["totalTrials"]!!.jsonPrimitive.int)
        assertEquals(1, json["hits"]!!.jsonPrimitive.int)
        assertEquals(20, json["trials"]!!.jsonArray.size)
        val cal: JsonObject = json["calibrationProfile"]!!.jsonObject
        assertEquals(profile.leftThreshold, cal["leftThreshold"]!!.jsonPrimitive.content.toFloat(), 1e-6f)
        assertEquals(profile.upThreshold, cal["upThreshold"]!!.jsonPrimitive.content.toFloat(), 1e-6f)
        assertEquals(profile.dwellDurationMs, cal["dwellDurationMs"]!!.jsonPrimitive.content.toLong())
        assertEquals(5, json["perZone"]!!.jsonObject["LEFT"]!!.jsonObject["total"]!!.jsonPrimitive.int)
        assertEquals(false, json["midas"]!!.jsonObject["completed"]!!.jsonPrimitive.content.toBoolean())
        assertEquals("practice_1700000000123_diag.log", json["diagLogFile"]!!.jsonPrimitive.content)

        val log = saved.diagLogFile.readLines().filter { it.isNotBlank() }
        assertEquals(s.capturedLogLines(), log)
        assertTrue("confirm line captured", log.any { it.startsWith("LAZARUS_GAZE confirm zone=LEFT elapsedMs=") })
        assertTrue("raw diag lines captured", log.any { it.startsWith("LAZARUS_GAZE_DIAG diag mode=PRACTICE_TRIAL") })
    }

    @Test
    fun saveBeforeSummaryFailsAndSaveIsIdempotent() {
        val s = session(order = fixedOrder)
        s.start(0L)
        assertTrue(s.saveTo(tmp.newFolder("early")).isFailure)

        s.tick(8_000L)
        // Jump straight to a skipped summary through Midas.
        var now = 8_000L
        repeat(19) {
            now += 900L
            s.tick(now)
            now += 8_000L
            s.tick(now)
        }
        now += 900L
        s.tick(now)
        s.finishMidas(now)
        val dir = tmp.newFolder("late")
        val first = s.saveTo(dir, 42L).getOrThrow()
        val second = s.saveTo(dir, 99L).getOrThrow()
        assertEquals(first.jsonFile, second.jsonFile)
        assertEquals(2, dir.listFiles()!!.size)
    }
}
