package com.lazarus.app

import com.lazarus.app.ui.AnalyticsHistorySnapshot
import com.lazarus.app.ui.AnalyticsHistoryTracker
import com.lazarus.app.ui.analyticsFormatFixed
import com.lazarus.app.ui.analyticsFpsText
import com.lazarus.app.ui.analyticsMsText
import com.lazarus.app.ui.analyticsNormalizeSparkline
import com.lazarus.app.ui.analyticsScoreBarFractions
import com.lazarus.app.ui.components.AppDestination
import com.lazarus.contracts.CapturedClip
import com.lazarus.contracts.LazarusEvent
import com.lazarus.contracts.LazarusFsmState
import com.lazarus.contracts.LazarusMode
import com.lazarus.contracts.LearningMeterStats
import com.lazarus.contracts.SupportedLocale
import com.lazarus.contracts.VsrEngineMode
import com.lazarus.contracts.VsrPredictionResult
import com.lazarus.contracts.WordCandidate
import com.lazarus.contracts.WordVsrEngine
import com.lazarus.vision.VisionStats
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Host-JVM tests for the UI Redesign v2 logic: Analytics history + formatting helpers, the
 * read-only prediction-gate telemetry on [LazarusStateController], and sidebar destinations.
 *
 * MOCK engine only: no real recognition, model, or measured performance happens here. Every
 * latency / similarity below is a hand-picked fixture value, not a measurement.
 */
class UiRedesignV2Test {

    // ================================================================== AnalyticsHistoryTracker

    @Test
    fun trackerIgnoresZeroNegativeAndNonFiniteVisionStats() {
        val tracker = AnalyticsHistoryTracker()
        val invalid = listOf(
            VisionStats(fps = 0f, medianLatencyMs = 0L),
            VisionStats(fps = -12f, medianLatencyMs = -5L),
            VisionStats(fps = Float.NaN, medianLatencyMs = 0L),
            VisionStats(fps = Float.POSITIVE_INFINITY, medianLatencyMs = 0L),
            VisionStats(fps = Float.NEGATIVE_INFINITY, medianLatencyMs = -1L),
        )
        var snapshot = AnalyticsHistorySnapshot()
        invalid.forEach { snapshot = tracker.recordVisionStats(it) }

        assertTrue(snapshot.fpsHistory.isEmpty())
        assertTrue(snapshot.visionLatencyMsHistory.isEmpty())
        assertEquals(AnalyticsHistorySnapshot(), tracker.snapshot())
    }

    @Test
    fun trackerIgnoresNegativeVsrLatencyAndInvalidLipEnergy() {
        val tracker = AnalyticsHistoryTracker(energySampleIntervalMs = 0L)
        tracker.recordVsrLatency(-1L)
        tracker.recordLipEnergy(Float.NaN, 1_000L)
        tracker.recordLipEnergy(Float.POSITIVE_INFINITY, 2_000L)
        tracker.recordLipEnergy(-0.2f, 3_000L)

        val snapshot = tracker.snapshot()
        assertTrue(snapshot.vsrLatencyMsHistory.isEmpty())
        assertTrue(snapshot.lipEnergyHistory.isEmpty())
    }

    @Test
    fun trackerRecordsValidFpsAndVisionLatencyIndependently() {
        val tracker = AnalyticsHistoryTracker()
        // fps measured, latency not yet measured -> only fps recorded.
        tracker.recordVisionStats(VisionStats(fps = 24.5f, medianLatencyMs = 0L))
        val snapshot = tracker.recordVisionStats(VisionStats(fps = 0f, medianLatencyMs = 31L))

        assertEquals(listOf(24.5f), snapshot.fpsHistory)
        assertEquals(listOf(31f), snapshot.visionLatencyMsHistory)
    }

    @Test
    fun trackerRingBuffersAreCappedAtMaxSamplesKeepingNewest() {
        val tracker = AnalyticsHistoryTracker(maxSamples = 3, energySampleIntervalMs = 0L)
        for (i in 1..5) {
            tracker.recordVisionStats(VisionStats(fps = i.toFloat(), medianLatencyMs = i * 10L))
            tracker.recordVsrLatency(i * 100L)
            tracker.recordLipEnergy(i / 10f, i * 1_000L)
        }

        val snapshot = tracker.snapshot()
        assertEquals(listOf(3f, 4f, 5f), snapshot.fpsHistory)
        assertEquals(listOf(30f, 40f, 50f), snapshot.visionLatencyMsHistory)
        assertEquals(listOf(300f, 400f, 500f), snapshot.vsrLatencyMsHistory)
        assertEquals(listOf(0.3f, 0.4f, 0.5f), snapshot.lipEnergyHistory)
    }

    @Test
    fun trackerRecordsZeroVsrLatencyAsARealMeasurement() {
        val tracker = AnalyticsHistoryTracker()
        assertEquals(listOf(0f), tracker.recordVsrLatency(0L).vsrLatencyMsHistory)
    }

    @Test
    fun trackerThrottlesLipEnergyByInterval() {
        val tracker = AnalyticsHistoryTracker(energySampleIntervalMs = 200L)
        tracker.recordLipEnergy(0.1f, 1_000L) // first sample always accepted
        tracker.recordLipEnergy(0.2f, 1_100L) // too soon
        tracker.recordLipEnergy(0.3f, 1_199L) // still too soon (measured from last accepted)
        tracker.recordLipEnergy(0.4f, 1_200L) // exactly one interval later
        tracker.recordLipEnergy(0.5f, 1_350L) // too soon
        val snapshot = tracker.recordLipEnergy(0.6f, 1_400L)

        assertEquals(listOf(0.1f, 0.4f, 0.6f), snapshot.lipEnergyHistory)
    }

    @Test
    fun trackerResetsLipEnergyThrottleOnBackwardsTimestamp() {
        val tracker = AnalyticsHistoryTracker(energySampleIntervalMs = 200L)
        tracker.recordLipEnergy(0.1f, 5_000L)
        tracker.recordLipEnergy(0.2f, 500L) // clock went backwards -> accepted, throttle re-anchored
        tracker.recordLipEnergy(0.3f, 600L) // too soon after the new anchor
        val snapshot = tracker.recordLipEnergy(0.4f, 700L)

        assertEquals(listOf(0.1f, 0.2f, 0.4f), snapshot.lipEnergyHistory)
    }

    @Test(expected = IllegalArgumentException::class)
    fun trackerRejectsNonPositiveMaxSamples() {
        AnalyticsHistoryTracker(maxSamples = 0)
    }

    // ================================================================== Analytics formatting helpers

    @Test
    fun fpsTextShowsDashForUnmeasuredOrInvalidValues() {
        assertEquals(DASH, analyticsFpsText(0f))
        assertEquals(DASH, analyticsFpsText(-3f))
        assertEquals(DASH, analyticsFpsText(Float.NaN))
        assertEquals(DASH, analyticsFpsText(Float.POSITIVE_INFINITY))
        assertEquals("24.5 fps", analyticsFpsText(24.5f))
    }

    @Test
    fun msTextShowsDashForNullOrNegativeAndNeverFabricates() {
        assertEquals(DASH, analyticsMsText(null))
        assertEquals(DASH, analyticsMsText(-1L))
        assertEquals("0 ms", analyticsMsText(0L))
        assertEquals("42 ms", analyticsMsText(42L))
    }

    @Test
    fun formatFixedShowsDashForNullOrNonFinite() {
        assertEquals(DASH, analyticsFormatFixed(null, 2))
        assertEquals(DASH, analyticsFormatFixed(Float.NaN, 2))
        assertEquals(DASH, analyticsFormatFixed(Float.NEGATIVE_INFINITY, 3))
        assertEquals("0.123", analyticsFormatFixed(0.12345f, 3))
        assertEquals("0.00", analyticsFormatFixed(0f, 2))
    }

    @Test
    fun normalizeSparklineHandlesEmptyAndAllNonFinite() {
        assertTrue(analyticsNormalizeSparkline(emptyList(), autoScale = true).isEmpty())
        assertTrue(analyticsNormalizeSparkline(listOf(Float.NaN, Float.POSITIVE_INFINITY), autoScale = true).isEmpty())
        assertTrue(analyticsNormalizeSparkline(listOf(Float.NaN), autoScale = false).isEmpty())
    }

    @Test
    fun normalizeSparklineFlattensConstantSeriesToMidLine() {
        assertEquals(listOf(0.5f, 0.5f, 0.5f), analyticsNormalizeSparkline(listOf(7f, 7f, 7f), autoScale = true))
        assertEquals(listOf(0.5f), analyticsNormalizeSparkline(listOf(3f), autoScale = true))
    }

    @Test
    fun normalizeSparklineStretchesVaryingSeriesAndDropsNonFinite() {
        assertFloatsEqual(listOf(0f, 0.5f, 1f), analyticsNormalizeSparkline(listOf(2f, 4f, 6f), autoScale = true))
        assertFloatsEqual(
            listOf(0f, 1f),
            analyticsNormalizeSparkline(listOf(1f, Float.NaN, 3f, Float.POSITIVE_INFINITY), autoScale = true),
        )
        // Without auto-scale values are assumed 0..1 and clamped.
        assertFloatsEqual(listOf(0f, 0.5f, 1f), analyticsNormalizeSparkline(listOf(-0.5f, 0.5f, 2f), autoScale = false))
    }

    @Test
    fun scoreBarFractionsEmptyCandidates() {
        assertTrue(analyticsScoreBarFractions(emptyList()).isEmpty())
    }

    @Test
    fun scoreBarFractionsPositiveScoresAreProportionalToBest() {
        val fractions = analyticsScoreBarFractions(listOf(cand("a", 2f), cand("b", 1f), cand("c", 0.5f)))
        assertFloatsEqual(listOf(1f, 0.5f, 0.25f), fractions)
    }

    @Test
    fun scoreBarFractionsNegativeLogScoresAreMinMaxScaledWithFloor() {
        val fractions = analyticsScoreBarFractions(listOf(cand("a", -1f), cand("b", -2f), cand("c", -3f)))
        assertFloatsEqual(listOf(1f, 0.575f, 0.15f), fractions)
        // Every row keeps a visible sliver.
        assertTrue(fractions.all { it >= 0.15f - EPS })
    }

    @Test
    fun scoreBarFractionsEqualScoresAreAllFull() {
        assertFloatsEqual(listOf(1f, 1f), analyticsScoreBarFractions(listOf(cand("a", -2f), cand("b", -2f))))
        assertFloatsEqual(listOf(1f, 1f), analyticsScoreBarFractions(listOf(cand("a", 0f), cand("b", 0f))))
    }

    @Test
    fun scoreBarFractionsNonFiniteScoresGetZeroBars() {
        assertFloatsEqual(listOf(1f, 0f), analyticsScoreBarFractions(listOf(cand("a", 2f), cand("b", Float.NaN))))
        assertFloatsEqual(
            listOf(0f, 0f),
            analyticsScoreBarFractions(listOf(cand("a", Float.NaN), cand("b", Float.POSITIVE_INFINITY))),
        )
    }

    // ================================================================== LazarusStateController.lastPredictionAnalytics

    /** MOCK engine: returns a fixture result or throws; never recognises anything. */
    private class FakeEngine : WordVsrEngine {
        var nextResult: VsrPredictionResult = candidatesResult(latencyMs = 37L)
        var throwOnPredict = false
        var commits = 0

        override suspend fun initialize(mode: VsrEngineMode, activeVocabIds: List<String>) = Unit

        override suspend fun predict(clip: CapturedClip, prevWords: List<String>): VsrPredictionResult {
            if (throwOnPredict) throw IllegalStateException("mock engine failure")
            return nextResult
        }

        override suspend fun commitConfirmation(
            userId: String,
            confirmedWordId: String,
            prevWords: List<String>,
            clipEmbedding: FloatArray?,
            clipArticulatory: FloatArray,
            wasTop1: Boolean,
        ): Long {
            commits++
            return commits.toLong()
        }

        override suspend fun undoLastConfirmation(userId: String): Boolean = false

        override suspend fun getLearningStats(userId: String): LearningMeterStats =
            LearningMeterStats(commits, emptyList())
    }

    private lateinit var scope: CoroutineScope
    private lateinit var engine: FakeEngine
    private lateinit var spoken: MutableList<String>
    private lateinit var controller: LazarusStateController

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        engine = FakeEngine()
        spoken = mutableListOf()
        controller = LazarusStateController(
            vsrEngine = engine,
            onSpeak = { text, _: SupportedLocale, _ -> spoken += text },
            scope = scope,
        )
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    private val analytics get() = controller.lastPredictionAnalytics.value
    private val ui get() = controller.uiState.value

    private fun listenAndCapture() {
        if (ui.fsmState != LazarusFsmState.LISTENING_LIPS) controller.skipCalibration()
        assertEquals(LazarusFsmState.LISTENING_LIPS, ui.fsmState)
        controller.onClipCaptured(clip())
    }

    @Test
    fun lastPredictionDefaultsToNothingMeasured() {
        val a = analytics
        assertEquals("No predictions yet", a.gateDecision)
        assertNull(a.accepted)
        assertTrue(a.top3.isEmpty())
        assertNull(a.maxSimilarity)
        assertNull(a.latencyMs)
        assertEquals(0L, a.timestampMs)
        assertEquals(LastPredictionAnalytics(), a)
    }

    @Test
    fun candidatesAreRecordedAsAcceptedWithTop3SimilarityAndLatency() {
        engine.nextResult = candidatesResult(latencyMs = 37L)
        listenAndCapture()

        assertEquals(LazarusFsmState.GAZE_CONFIRMING, ui.fsmState)
        val a = analytics
        assertEquals("ACCEPTED", a.gateDecision)
        assertEquals(true, a.accepted)
        assertEquals(listOf("water", "pain", "help"), a.top3.map { it.wordId })
        assertEquals(0.9f, a.maxSimilarity!!, EPS)
        assertEquals(37L, a.latencyMs)
        assertTrue(a.timestampMs > 0L)
        assertEquals(37L, controller.lastPredictionLatencyMs.value)
    }

    @Test
    fun acceptedAnalyticsAreRetainedAfterCardConfirmationAndNeverSpeak() {
        engine.nextResult = candidatesResult(latencyMs = 37L)
        listenAndCapture()
        val recorded = analytics

        controller.onEvent(LazarusEvent.CardConfirmed(0, viaTouch = true))

        assertEquals(LazarusFsmState.LISTENING_LIPS, ui.fsmState)
        assertEquals(listOf("water"), ui.sentenceWords)
        assertEquals(recorded, analytics)
        // Word picks never speak.
        assertTrue(spoken.isEmpty())
    }

    @Test
    fun acceptedAnalyticsAreRetainedAfterRetry() {
        engine.nextResult = candidatesResult(latencyMs = 52L)
        listenAndCapture()
        val recorded = analytics

        controller.onEvent(LazarusEvent.RetryRequested)

        assertEquals(LazarusFsmState.LISTENING_LIPS, ui.fsmState)
        assertTrue(ui.top3Candidates.isEmpty())
        assertTrue(ui.sentenceWords.isEmpty())
        assertEquals(recorded, analytics)
        assertEquals(0, engine.commits)
        assertTrue(spoken.isEmpty())
    }

    @Test
    fun notSureIsRecordedAsRejectedWithReasonAndSimilarity() {
        engine.nextResult = VsrPredictionResult.NotSure(reason = "LOW_SIMILARITY", maxSimilarity = 0.31f, latencyMs = 22L)
        listenAndCapture()

        assertEquals(LazarusFsmState.LISTENING_LIPS, ui.fsmState)
        val a = analytics
        assertEquals("REJECTED · LOW_SIMILARITY", a.gateDecision)
        assertEquals(false, a.accepted)
        assertTrue(a.top3.isEmpty())
        assertEquals(0.31f, a.maxSimilarity!!, EPS)
        assertEquals(22L, a.latencyMs)
        assertTrue(a.timestampMs > 0L)
        assertTrue(spoken.isEmpty())
    }

    @Test
    fun engineErrorIsRecordedAsRejectedWithoutFabricatedLatencyOrSimilarity() {
        engine.throwOnPredict = true
        listenAndCapture()

        assertEquals(LazarusFsmState.LISTENING_LIPS, ui.fsmState)
        val a = analytics
        assertEquals("REJECTED · ENGINE_ERROR", a.gateDecision)
        assertEquals(false, a.accepted)
        assertTrue(a.top3.isEmpty())
        assertNull("engine failure must not surface a fabricated similarity", a.maxSimilarity)
        assertNull("engine failure must not surface a fabricated 0 ms latency", a.latencyMs)
        assertNull(controller.lastPredictionLatencyMs.value)
        assertTrue(spoken.isEmpty())
    }

    // ================================================================== Navigation destinations

    @Test
    fun appDestinationsAreExactlyFourInSidebarOrder() {
        assertEquals(
            listOf(
                AppDestination.WORD_MODE,
                AppDestination.EMERGENCY,
                AppDestination.ANALYTICS,
                AppDestination.SETTINGS,
            ),
            AppDestination.entries.toList(),
        )
    }

    @Test
    fun launchModeMapsToInitialDestination() {
        assertEquals(AppDestination.EMERGENCY, initialDestinationFor(LazarusMode.EMERGENCY_MENU))
        assertEquals(AppDestination.SETTINGS, initialDestinationFor(LazarusMode.RECORDER_MODE))
        assertEquals(AppDestination.WORD_MODE, initialDestinationFor(LazarusMode.WORD_MODE))
        assertEquals(AppDestination.WORD_MODE, initialDestinationFor(LazarusMode.ADVANCED_USB_MODE))

        val recorderLaunch = LaunchOptions.from(
            getString = { key -> if (key == "start_mode") "recorder" else null },
            getBool = { _, default -> default },
        )
        assertEquals(AppDestination.SETTINGS, initialDestinationFor(recorderLaunch.initialMode))
        // Word Mode camera stays OFF by default: no force_calib unless explicitly requested.
        assertFalse(recorderLaunch.forceCalibration)
    }

    // ================================================================== fixtures

    private companion object {
        const val DASH = "—"
        const val EPS = 1e-5f

        fun cand(id: String, score: Float) = WordCandidate(
            wordId = id,
            text = id,
            score = score,
            visualSimilarity = 0.5f,
            lmLogProb = -1f,
        )

        fun candidatesResult(latencyMs: Long) = VsrPredictionResult.Candidates(
            top3 = listOf(
                WordCandidate("water", "water", 1.0f, 0.9f, -1f),
                WordCandidate("pain", "pain", 0.8f, 0.7f, -1.5f),
                WordCandidate("help", "help", 0.6f, 0.5f, -2f),
            ),
            latencyMs = latencyMs,
            clipEmbedding = FloatArray(768),
            clipArticulatory = FloatArray(30 * 128),
        )

        fun clip() = CapturedClip(
            clipId = "fixture-clip",
            startMs = 1_000L,
            endMs = 1_600L,
            mouthCrops96 = emptyList(),
            articulatorySeq = emptyList(),
            peakMotionEnergy = 1f,
        )

        fun assertFloatsEqual(expected: List<Float>, actual: List<Float>) {
            assertEquals("size mismatch: expected $expected but was $actual", expected.size, actual.size)
            expected.zip(actual).forEachIndexed { i, (e, a) ->
                assertEquals("index $i: expected $expected but was $actual", e, a, EPS)
            }
        }
    }
}
