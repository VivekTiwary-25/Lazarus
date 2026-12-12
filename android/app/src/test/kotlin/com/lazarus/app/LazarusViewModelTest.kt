package com.lazarus.app

import com.lazarus.app.data.CalibrationProfileStore
import com.lazarus.app.data.GazeTelemetryLogger
import com.lazarus.app.data.VocabRepository
import com.lazarus.contracts.CalibrationStep
import com.lazarus.contracts.CapturedClip
import com.lazarus.contracts.FrameTelemetry
import com.lazarus.contracts.GazeRawFrame
import com.lazarus.contracts.LazarusEvent
import com.lazarus.contracts.LazarusFsmState
import com.lazarus.contracts.LazarusMode
import com.lazarus.contracts.LearningMeterStats
import com.lazarus.contracts.SupportedLocale
import com.lazarus.contracts.VsrEngineMode
import com.lazarus.contracts.VsrPredictionResult
import com.lazarus.contracts.WordCandidate
import com.lazarus.contracts.WordVsrEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.file.Files

/**
 * Host-JVM tests for [LazarusStateController]. The fake engine never suspends and the scope
 * uses `Dispatchers.Unconfined`, so engine calls complete synchronously inside each call.
 * (MOCK engine: no real recognition happens here.)
 */
class LazarusViewModelTest {

    private class FakeEngine : WordVsrEngine {
        var nextResult: VsrPredictionResult = candidates("water", "pain", "help")
        val predictCalls = mutableListOf<List<String>>()
        val commits = mutableListOf<Triple<String, List<String>, Boolean>>()
        var undoCalls = 0
        var initializedMode: VsrEngineMode? = null
        private var confirmed = 0

        override suspend fun initialize(mode: VsrEngineMode, activeVocabIds: List<String>) {
            initializedMode = mode
        }

        override suspend fun predict(clip: CapturedClip, prevWords: List<String>): VsrPredictionResult {
            predictCalls += prevWords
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
            commits += Triple(confirmedWordId, prevWords, wasTop1)
            confirmed++
            return commits.size.toLong()
        }

        override suspend fun undoLastConfirmation(userId: String): Boolean {
            undoCalls++
            if (confirmed == 0) return false
            confirmed--
            return true
        }

        override suspend fun getLearningStats(userId: String): LearningMeterStats =
            LearningMeterStats(confirmed, List(confirmed) { 1f })
    }

    private data class Spoken(val text: String, val locale: SupportedLocale, val phraseId: String?)

    private lateinit var scope: CoroutineScope
    private lateinit var engine: FakeEngine
    private lateinit var spoken: MutableList<Spoken>
    private lateinit var controller: LazarusStateController
    private var undoTicks = 0
    private var ts = 0L

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        engine = FakeEngine()
        spoken = mutableListOf()
        undoTicks = 0
        controller = newController()
        ts = 10_000L
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun newController(
        notSureMs: Long = LazarusStateController.NOT_SURE_DISPLAY_MS,
        store: CalibrationProfileStore? = null,
        logger: GazeTelemetryLogger = GazeTelemetryLogger(),
        undoFeedbackMs: Long = LazarusStateController.UNDO_FEEDBACK_DISPLAY_MS,
    ) = LazarusStateController(
        vsrEngine = engine,
        onSpeak = { text, locale, id -> spoken += Spoken(text, locale, id) },
        scope = scope,
        notSureDisplayMs = notSureMs,
        calibrationStore = store,
        gazeLogger = logger,
        onUndoFeedbackTick = { undoTicks++ },
        undoFeedbackDisplayMs = undoFeedbackMs,
    )

    private val ui get() = controller.uiState.value

    // ------------------------------------------------------------------ helpers

    private fun gaze(
        iris: Float = 0f,
        lookLeft: Float = 0f,
        lookRight: Float = 0f,
        lookUp: Float = 0f,
        lookDown: Float = 0f,
        blinkLeft: Float = 0f,
        blinkRight: Float = 0f,
    ) = GazeRawFrame(
        timestampMs = ts,
        irisHorizontalRatio = iris,
        lookLeftBlendshape = lookLeft,
        lookRightBlendshape = lookRight,
        lookUpBlendshape = lookUp,
        blinkLeft = blinkLeft,
        blinkRight = blinkRight,
        headYawDeg = 0f,
        lookDownBlendshape = lookDown,
    )

    private fun telemetry(g: GazeRawFrame?, face: Boolean = true) = FrameTelemetry(
        timestampMs = ts,
        faceDetected = face,
        lipsTracked = face,
        eyesTracked = face,
        faceBoxNorm = floatArrayOf(0.2f, 0.2f, 0.8f, 0.8f),
        nineNeutralDotsNorm = FloatArray(18),
        lipMotionEnergy = 0f,
        mouthCrop96Gray = null,
        articulatory128 = null,
        gazeRawSignal = g,
    )

    private val center get() = gaze()
    private val left get() = gaze(iris = -1f, lookLeft = 1f)
    private val right get() = gaze(iris = 1f, lookRight = 1f)
    private val up get() = gaze(lookUp = 0.9f)
    private val down get() = gaze(lookDown = 0.7f)

    /** Feeds [durationMs] of 30 fps frames produced by [frame], optionally stopping early. */
    private fun feed(durationMs: Long, stopWhen: () -> Boolean = { false }, frame: () -> GazeRawFrame) {
        val end = ts + durationMs
        while (ts < end) {
            ts += 33
            controller.onTelemetry(telemetry(frame()))
            if (stopWhen()) return
        }
    }

    private fun clip() = CapturedClip(
        clipId = "c$ts",
        startMs = ts,
        endMs = ts + 600,
        mouthCrops96 = emptyList(),
        articulatorySeq = emptyList(),
        peakMotionEnergy = 1f,
    )

    private fun readyToListen() {
        controller.skipCalibration()
        assertEquals(LazarusFsmState.LISTENING_LIPS, ui.fsmState)
    }

    private fun showCandidates(vararg words: String = arrayOf("water", "pain", "help")) {
        engine.nextResult = candidates(*words)
        controller.onClipCaptured(clip())
        assertEquals(LazarusFsmState.GAZE_CONFIRMING, ui.fsmState)
    }

    private fun confirmWordByTouch(word: String) {
        showCandidates(word, "x_$word", "y_$word")
        controller.onEvent(LazarusEvent.CardConfirmed(0, viaTouch = true))
    }

    // ------------------------------------------------------------------ word confirmation

    @Test
    fun cardConfirmationAppendsCommitsUpdatesStatsAndNeverSpeaks() {
        readyToListen()
        showCandidates()
        controller.onEvent(LazarusEvent.CardConfirmed(1, viaTouch = true))

        assertEquals(listOf("pain"), ui.sentenceWords)
        assertTrue(ui.canUndo)
        assertEquals(LazarusFsmState.LISTENING_LIPS, ui.fsmState)
        assertTrue(ui.top3Candidates.isEmpty())
        assertEquals(1, engine.commits.size)
        assertEquals("pain", engine.commits[0].first)
        assertEquals(emptyList<String>(), engine.commits[0].second)
        assertFalse("Top-2 pick is not Top-1", engine.commits[0].third)
        assertEquals(1, ui.learningStats.totalConfirmedWords)
        assertTrue("Confirming a word must NEVER speak", spoken.isEmpty())
        assertFalse(ui.isSpeaking)
    }

    @Test
    fun multipleConfirmationsPassPreviousWordsAndStillNeverSpeak() {
        readyToListen()
        confirmWordByTouch("i")
        confirmWordByTouch("need")
        confirmWordByTouch("water")

        assertEquals(listOf("i", "need", "water"), ui.sentenceWords)
        assertEquals(listOf("i", "need"), engine.commits.last().second)
        assertEquals(listOf("i", "need"), engine.predictCalls.last())
        assertEquals(3, ui.learningStats.totalConfirmedWords)
        assertTrue(spoken.isEmpty())
    }

    @Test
    fun cardConfirmedIgnoredOutsideGazeConfirming() {
        readyToListen()
        controller.onEvent(LazarusEvent.CardConfirmed(0, viaTouch = true))
        assertTrue(ui.sentenceWords.isEmpty())
        assertTrue(engine.commits.isEmpty())
    }

    // ------------------------------------------------------------------ explicit speak

    @Test
    fun speakRequestedIsNoOpWhenSentenceEmpty() {
        readyToListen()
        controller.onEvent(LazarusEvent.SpeakRequested)
        assertTrue(spoken.isEmpty())
        assertFalse(ui.isSpeaking)
        assertEquals(LazarusFsmState.LISTENING_LIPS, ui.fsmState)
    }

    @Test
    fun speakRequestedSpeaksFormattedLocalizedSentence() {
        readyToListen()
        confirmWordByTouch("i")
        confirmWordByTouch("need")
        confirmWordByTouch("water")

        controller.onEvent(LazarusEvent.SpeakRequested)
        assertEquals(listOf(Spoken("I need water", SupportedLocale.EN_IN, null)), spoken)
        assertTrue(ui.isSpeaking)
        assertEquals(LazarusFsmState.SPEAKING, ui.fsmState)
        assertFalse(ui.fsmState.isLipVadEnabled)
        assertFalse(ui.fsmState.isGazeConfirmationEnabled)

        controller.onEvent(LazarusEvent.SpeechFinished)
        assertFalse(ui.isSpeaking)
        assertEquals(LazarusFsmState.LISTENING_LIPS, ui.fsmState)

        controller.onEvent(LazarusEvent.LocaleChanged(SupportedLocale.HI_IN))
        controller.onEvent(LazarusEvent.SpeakRequested)
        val expectedHi = VocabRepository.formatSentenceForLocale(listOf("i", "need", "water"), SupportedLocale.HI_IN)
        assertEquals(Spoken(expectedHi, SupportedLocale.HI_IN, null), spoken.last())
        assertEquals(2, spoken.size)
    }

    @Test
    fun clipsAreRejectedWhileSpeaking() {
        readyToListen()
        confirmWordByTouch("water")
        controller.onEvent(LazarusEvent.SpeakRequested)
        val before = engine.predictCalls.size
        controller.onClipCaptured(clip())
        assertEquals(before, engine.predictCalls.size)
        assertEquals(LazarusFsmState.SPEAKING, ui.fsmState)
    }

    // ------------------------------------------------------------------ hands-free speak chip

    @Test
    fun gazeSpeakChipSpeaksWhenSentenceNonEmpty() {
        readyToListen()
        confirmWordByTouch("water")
        assertTrue(spoken.isEmpty())

        feed(200) { center } // eyes centred first so the Look-Down Speak chip arms
        assertEquals(0f, controller.speakChipGazeProgress.value, 0f)
        // Brief 1.0 s downward glance must not speak (requires ~2 s dwell).
        feed(1000) { down }
        assertTrue("1 s glance down must not trigger speech", spoken.isEmpty())
        assertTrue("dwell ring should have progressed", controller.speakChipGazeProgress.value > 0.3f)

        var maxProgress = controller.speakChipGazeProgress.value
        feed(1500, stopWhen = {
            maxProgress = maxOf(maxProgress, controller.speakChipGazeProgress.value)
            spoken.isNotEmpty()
        }) { down }

        assertEquals(listOf(Spoken("Water", SupportedLocale.EN_IN, null)), spoken)
        assertTrue("dwell ring should have progressed", maxProgress > 0.8f)
        assertEquals(0f, controller.speakChipGazeProgress.value, 0f)
        assertEquals(LazarusFsmState.SPEAKING, ui.fsmState)
    }

    @Test
    fun gazeSpeakChipNeverSpeaksWhenSentenceEmpty() {
        readyToListen()
        feed(200) { center }
        feed(3000, stopWhen = { controller.speakChipGazeProgress.value != 0f }) { down }
        assertTrue(spoken.isEmpty())
        assertEquals(0f, controller.speakChipGazeProgress.value, 0f)
        assertEquals(LazarusFsmState.LISTENING_LIPS, ui.fsmState)
    }

    @Test
    fun gazeSpeakChipInactiveAfterUndoEmptiesSentence() {
        readyToListen()
        confirmWordByTouch("water")
        controller.onEvent(LazarusEvent.UndoRequested)
        feed(200) { center }
        feed(3000) { down }
        assertTrue(spoken.isEmpty())
        assertEquals(0f, controller.speakChipGazeProgress.value, 0f)
    }

    // ------------------------------------------------------------------ OOV / NotSure

    @Test
    fun notSureShowsReasonAddsNothingSpeaksNothingAndReturnsToListening() {
        readyToListen()
        engine.nextResult = VsrPredictionResult.NotSure("LOW_SIMILARITY", 0.2f, 12L)
        controller.onClipCaptured(clip())

        assertEquals("LOW_SIMILARITY", ui.notSureReason)
        assertTrue(ui.sentenceWords.isEmpty())
        assertTrue(ui.top3Candidates.isEmpty())
        assertTrue(engine.commits.isEmpty())
        assertTrue(spoken.isEmpty())
        assertEquals(LazarusFsmState.LISTENING_LIPS, ui.fsmState)

        // Next clip clears the banner.
        engine.nextResult = candidates("water", "pain", "help")
        controller.onClipCaptured(clip())
        assertNull(ui.notSureReason)
    }

    @Test
    fun notSureReasonAutoClears() {
        controller = newController(notSureMs = 30L)
        readyToListen()
        engine.nextResult = VsrPredictionResult.NotSure("FLAT_MARGIN", 0.4f, 12L)
        controller.onClipCaptured(clip())
        assertEquals("FLAT_MARGIN", ui.notSureReason)
        val deadline = System.currentTimeMillis() + 3000
        while (ui.notSureReason != null && System.currentTimeMillis() < deadline) Thread.sleep(10)
        assertNull(ui.notSureReason)
    }

    // ------------------------------------------------------------------ undo

    @Test
    fun undoRemovesLastWordCallsEngineAndRefreshesStats() {
        readyToListen()
        confirmWordByTouch("i")
        confirmWordByTouch("need")
        assertEquals(2, ui.learningStats.totalConfirmedWords)

        controller.onEvent(LazarusEvent.UndoRequested)
        assertEquals(listOf("i"), ui.sentenceWords)
        assertEquals(1, engine.undoCalls)
        assertEquals(1, ui.learningStats.totalConfirmedWords)
        assertTrue(ui.canUndo)

        controller.onEvent(LazarusEvent.UndoRequested)
        assertTrue(ui.sentenceWords.isEmpty())
        assertEquals(2, engine.undoCalls)
        assertEquals(0, ui.learningStats.totalConfirmedWords)
        assertFalse(ui.canUndo)

        controller.onEvent(LazarusEvent.UndoRequested) // empty: no-op
        assertEquals(2, engine.undoCalls)
        assertTrue(spoken.isEmpty())
    }

    // ------------------------------------------------------------------ gaze card mapping

    private fun pickByGaze(frame: () -> GazeRawFrame) {
        feed(4000, stopWhen = { ui.fsmState != LazarusFsmState.GAZE_CONFIRMING }, frame = frame)
    }

    @Test
    fun gazeCenterPicksTop1() {
        readyToListen()
        showCandidates()
        pickByGaze { center }
        assertEquals(listOf("water"), ui.sentenceWords)
        assertTrue(engine.commits.single().third)
        assertTrue(spoken.isEmpty())
    }

    @Test
    fun gazeLeftPicksTop2() {
        readyToListen()
        showCandidates()
        pickByGaze { left }
        assertEquals(listOf("pain"), ui.sentenceWords)
        assertFalse(engine.commits.single().third)
        assertTrue(spoken.isEmpty())
    }

    @Test
    fun gazeRightPicksTop3() {
        readyToListen()
        showCandidates()
        pickByGaze { right }
        assertEquals(listOf("help"), ui.sentenceWords)
        assertEquals("help", engine.commits.single().first)
        assertTrue(spoken.isEmpty())
    }

    @Test
    fun gazeUpRetriesWithoutLearning() {
        readyToListen()
        showCandidates()
        pickByGaze { up }
        assertEquals(LazarusFsmState.LISTENING_LIPS, ui.fsmState)
        assertTrue(ui.sentenceWords.isEmpty())
        assertTrue(ui.top3Candidates.isEmpty())
        assertTrue(engine.commits.isEmpty())
        assertTrue(spoken.isEmpty())
    }

    @Test
    fun centreReArmRuleBlocksImmediateTop1WhenEyesRestOnCentre() {
        readyToListen()
        confirmWordByTouch("i")
        // Eyes already resting on centre when the next candidates appear.
        feed(300) { center }
        showCandidates()
        assertFalse(ui.gazeState.centerArmed)
        // Longer than the 750 ms dwell, shorter than 900 ms settle grace + 750 ms dwell.
        feed(1200) { center }
        assertEquals(LazarusFsmState.GAZE_CONFIRMING, ui.fsmState)
        assertEquals(listOf("i"), ui.sentenceWords)
    }

    @Test
    fun gazePickOfMissingCardSlotIsIgnored() {
        readyToListen()
        showCandidates("water", "pain")
        feed(2000) { right }
        assertEquals(LazarusFsmState.GAZE_CONFIRMING, ui.fsmState)
        assertTrue(ui.sentenceWords.isEmpty())
        assertTrue(engine.commits.isEmpty())
    }

    @Test
    fun mutualExclusionClipsIgnoredDuringGazeConfirming() {
        readyToListen()
        showCandidates()
        assertTrue(ui.fsmState.isGazeConfirmationEnabled)
        assertFalse(ui.fsmState.isLipVadEnabled)
        val before = engine.predictCalls.size
        controller.onClipCaptured(clip())
        assertEquals(before, engine.predictCalls.size)
        assertEquals(3, ui.top3Candidates.size)
    }

    @Test
    fun faceLostResetsGazeProgress() {
        readyToListen()
        showCandidates()
        feed(400) { left }
        assertTrue(ui.gazeState.dwellProgress > 0f)
        ts += 33
        controller.onTelemetry(telemetry(null, face = false))
        assertEquals(0f, ui.gazeState.dwellProgress, 0f)
        assertFalse(ui.faceDetected)
        assertTrue(ui.sentenceWords.isEmpty())
    }

    // ------------------------------------------------------------------ emergency

    @Test
    fun emergencyPhraseSpeaksImmediatelyWithPhraseId() {
        controller.onEvent(LazarusEvent.ModeChanged(LazarusMode.EMERGENCY_MENU))
        assertTrue("Opening SOS menu must not speak", spoken.isEmpty())
        controller.onEvent(LazarusEvent.EmergencyPhraseSelected("P02", "I need water"))
        assertEquals(listOf(Spoken("I need water", SupportedLocale.EN_IN, "P02")), spoken)
        assertTrue(ui.isSpeaking)
        controller.onEvent(LazarusEvent.SpeechFinished)
        assertFalse(ui.isSpeaking)
    }

    @Test
    fun leavingWordModeDropsCandidatesWithoutLearning() {
        readyToListen()
        showCandidates()
        controller.onEvent(LazarusEvent.ModeChanged(LazarusMode.EMERGENCY_MENU))
        assertEquals(LazarusFsmState.LISTENING_LIPS, ui.fsmState)
        assertTrue(ui.top3Candidates.isEmpty())
        assertTrue(engine.commits.isEmpty())
        assertTrue(spoken.isEmpty())
    }

    // ------------------------------------------------------------------ calibration

    @Test
    fun calibrationCompletesAndTransitionsToListening() {
        assertEquals(LazarusFsmState.CALIBRATING, ui.fsmState)
        val start = ts
        var sawLeftStep = false
        feed(4700, stopWhen = { ui.fsmState != LazarusFsmState.CALIBRATING }) {
            val elapsed = ts - start
            if (ui.calibrationStep == CalibrationStep.LEFT) sawLeftStep = true
            when {
                elapsed < 1500 -> center
                elapsed < 3000 -> gaze(iris = -0.8f, lookLeft = 0.8f)
                else -> gaze(iris = 0.8f, lookRight = 0.8f)
            }
        }
        assertTrue(sawLeftStep)
        assertEquals(LazarusFsmState.LISTENING_LIPS, ui.fsmState)
        assertEquals(CalibrationStep.COMPLETE, ui.calibrationStep)
        assertEquals(1f, ui.calibrationProgress, 0f)
    }

    @Test
    fun startCalibrationOnDemandAndSkip() {
        readyToListen()
        controller.onEvent(LazarusEvent.StartCalibration)
        assertEquals(LazarusFsmState.CALIBRATING, ui.fsmState)
        assertEquals(CalibrationStep.CENTER, ui.calibrationStep)
        assertEquals(0f, ui.calibrationProgress, 0f)
        controller.skipCalibration()
        assertEquals(LazarusFsmState.LISTENING_LIPS, ui.fsmState)
        assertEquals(CalibrationStep.COMPLETE, ui.calibrationStep)
    }

    @Test
    fun clipsIgnoredWhileCalibrating() {
        controller.onClipCaptured(clip())
        assertTrue(engine.predictCalls.isEmpty())
        assertEquals(LazarusFsmState.CALIBRATING, ui.fsmState)
    }

    @Test
    fun updateEngineModeUpdatesStateAndEngine() {
        controller.updateEngineMode(VsrEngineMode.HYBRID_PRETRAINED_PLUS_ARTICULATORY)
        assertEquals(VsrEngineMode.HYBRID_PRETRAINED_PLUS_ARTICULATORY, ui.engineMode)
        assertNotNull(engine.initializedMode)
    }

    @Test
    fun clearSentenceEmptiesSentenceAndDisablesUndo() {
        readyToListen()
        confirmWordByTouch("water")
        controller.clearSentence()
        assertTrue(ui.sentenceWords.isEmpty())
        assertFalse(ui.canUndo)
        controller.onEvent(LazarusEvent.SpeakRequested)
        assertTrue(spoken.isEmpty())
    }

    // ------------------------------------------------------------------ calibration persistence

    private fun withTempStore(block: (CalibrationProfileStore) -> Unit) {
        val dir = Files.createTempDirectory("lazarus-calib-test").toFile()
        try {
            block(CalibrationProfileStore(dir))
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun runValidCalibration() {
        val start = ts
        feed(4700, stopWhen = { ui.fsmState != LazarusFsmState.CALIBRATING }) {
            val elapsed = ts - start
            when {
                elapsed < 1500 -> center
                elapsed < 3000 -> gaze(iris = -0.8f, lookLeft = 0.8f)
                else -> gaze(iris = 0.8f, lookRight = 0.8f)
            }
        }
    }

    @Test
    fun calibrationCompletionSavesAndNewControllerStartsListeningCalibrated() = withTempStore { store ->
        controller = newController(store = store)
        assertEquals(LazarusFsmState.CALIBRATING, ui.fsmState)
        assertFalse(controller.isGazeCalibrated.value)
        assertNull(store.load("vivek"))

        runValidCalibration()
        assertEquals(LazarusFsmState.LISTENING_LIPS, ui.fsmState)
        assertTrue(controller.isGazeCalibrated.value)
        val saved = store.load("vivek")
        assertNotNull("valid calibration must be persisted", saved)

        val restarted = newController(store = store)
        assertEquals(LazarusFsmState.LISTENING_LIPS, restarted.uiState.value.fsmState)
        assertEquals(CalibrationStep.COMPLETE, restarted.uiState.value.calibrationStep)
        assertEquals(1f, restarted.uiState.value.calibrationProgress, 0f)
        assertTrue(restarted.isGazeCalibrated.value)
    }

    @Test
    fun calibrationCompletedEventPersistsAndSkipDoesNotMarkCalibrated() = withTempStore { store ->
        controller = newController(store = store)
        val profile = com.lazarus.contracts.GazeCalibrationProfile(
            centerBaseline = 0.1f,
            leftThreshold = -0.3f,
            rightThreshold = 0.5f,
            upThreshold = 0.6f,
            dwellDurationMs = 750L,
            centerSettleGraceMs = 900L,
        )
        controller.onEvent(LazarusEvent.CalibrationCompleted(profile))
        assertTrue(controller.isGazeCalibrated.value)
        assertEquals(profile, store.load("vivek"))

        controller.skipCalibration()
        assertFalse(controller.isGazeCalibrated.value)
        assertEquals(LazarusFsmState.LISTENING_LIPS, ui.fsmState)
    }

    @Test
    fun skipCalibrationWithStoreSavesNothingAndStaysUncalibrated() = withTempStore { store ->
        controller = newController(store = store)
        controller.skipCalibration()
        assertFalse(controller.isGazeCalibrated.value)
        assertNull(store.load("vivek"))
    }

    @Test
    fun withoutStoreStartsCalibratingAndUncalibrated() {
        assertEquals(LazarusFsmState.CALIBRATING, ui.fsmState)
        assertFalse(controller.isGazeCalibrated.value)
    }

    // ------------------------------------------------------------------ gaze telemetry logging

    @Test
    fun gazeConfirmationEmitsLazarusGazeLineWithCenterArmed() {
        val lines = mutableListOf<String>()
        controller = newController(logger = GazeTelemetryLogger { tag, msg ->
            assertEquals("LAZARUS_GAZE", tag)
            lines += msg
        })
        readyToListen()
        showCandidates()
        pickByGaze { center }

        assertEquals(listOf("water"), ui.sentenceWords)
        assertEquals(1, lines.size)
        val regex = Regex("""LAZARUS_GAZE confirm zone=CENTER elapsedMs=\d+ centerArmed=true""")
        assertTrue("unexpected line: ${lines[0]}", regex.matches(lines[0]))
    }

    @Test
    fun gazeLoggerOnlyObservesWhileGazeConfirming() {
        val lines = mutableListOf<String>()
        controller = newController(logger = GazeTelemetryLogger { _, msg -> lines += msg })
        readyToListen()
        feed(2000) { left }
        assertTrue(lines.isEmpty())
    }

    // ------------------------------------------------------------------ latency

    @Test
    fun lastPredictionLatencyStartsNullAndRecordsRealLatency() {
        assertNull(controller.lastPredictionLatencyMs.value)
        readyToListen()
        assertNull(controller.lastPredictionLatencyMs.value)

        engine.nextResult = VsrPredictionResult.Candidates(
            top3 = candidates("water").top3, latencyMs = 87L,
            clipEmbedding = FloatArray(768), clipArticulatory = FloatArray(30 * 128),
        )
        controller.onClipCaptured(clip())
        assertEquals(87L, controller.lastPredictionLatencyMs.value)

        controller.onEvent(LazarusEvent.RetryRequested)
        engine.nextResult = VsrPredictionResult.NotSure("LOW_SIMILARITY", 0.2f, 42L)
        controller.onClipCaptured(clip())
        assertEquals(42L, controller.lastPredictionLatencyMs.value)
    }

    @Test
    fun engineFailureDoesNotFabricateLatency() {
        val failing = object : WordVsrEngine by engine {
            override suspend fun predict(clip: CapturedClip, prevWords: List<String>): VsrPredictionResult =
                throw IllegalStateException("boom")
        }
        controller = LazarusStateController(
            vsrEngine = failing,
            onSpeak = { _, _, _ -> },
            scope = scope,
        )
        controller.skipCalibration()
        controller.onClipCaptured(clip())
        assertEquals("ENGINE_ERROR", ui.notSureReason)
        assertNull(controller.lastPredictionLatencyMs.value)
    }

    // ------------------------------------------------------------------ dismissNotSure

    @Test
    fun dismissNotSureClearsReason() {
        readyToListen()
        engine.nextResult = VsrPredictionResult.NotSure("LOW_SIMILARITY", 0.2f, 12L)
        controller.onClipCaptured(clip())
        assertEquals("LOW_SIMILARITY", ui.notSureReason)

        controller.dismissNotSure()
        assertNull(ui.notSureReason)
        assertEquals(LazarusFsmState.LISTENING_LIPS, ui.fsmState)

        controller.dismissNotSure() // idempotent no-op
        assertNull(ui.notSureReason)
    }

    // ------------------------------------------------------------------ FIFO Confirm/Undo ordering (P1)

    @Test
    fun rapidUndoWaitsForDelayedConfirmationInStrictFifoOrder() = kotlinx.coroutines.runBlocking {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val events = java.util.Collections.synchronizedList(mutableListOf<String>())
        var persisted = 0
        val delayedEngine = object : WordVsrEngine by engine {
            override suspend fun commitConfirmation(
                userId: String,
                confirmedWordId: String,
                prevWords: List<String>,
                clipEmbedding: FloatArray?,
                clipArticulatory: FloatArray,
                wasTop1: Boolean,
            ): Long {
                events.add("commit_start:$confirmedWordId")
                gate.await()
                persisted++
                events.add("commit_done:$confirmedWordId")
                return persisted.toLong()
            }

            override suspend fun undoLastConfirmation(userId: String): Boolean {
                events.add("undo_start")
                if (persisted <= 0) return false
                persisted--
                events.add("undo_done")
                return true
            }

            override suspend fun getLearningStats(userId: String) =
                LearningMeterStats(persisted, List(persisted) { 1f })
        }
        val ioScope = kotlinx.coroutines.CoroutineScope(
            kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO,
        )
        try {
            val ctrl = LazarusStateController(
                vsrEngine = delayedEngine,
                onSpeak = { _, _, _ -> },
                scope = ioScope,
            )
            ctrl.skipCalibration()
            engine.nextResult = candidates("water", "pain", "help")
            ctrl.onClipCaptured(clip())
            // Wait until prediction populates top3 on IO dispatcher.
            val predDeadline = System.currentTimeMillis() + 3000
            while (ctrl.uiState.value.fsmState != LazarusFsmState.GAZE_CONFIRMING &&
                System.currentTimeMillis() < predDeadline
            ) Thread.sleep(5)
            assertEquals(LazarusFsmState.GAZE_CONFIRMING, ctrl.uiState.value.fsmState)

            // Confirm then immediately Undo (plus redundant double-tap Undo) while commit is suspended.
            ctrl.onEvent(LazarusEvent.CardConfirmed(0, viaTouch = true))
            ctrl.onEvent(LazarusEvent.UndoRequested)
            ctrl.onEvent(LazarusEvent.UndoRequested) // empty sentence -> ignored
            assertTrue(ctrl.uiState.value.sentenceWords.isEmpty())

            // Wait briefly to prove undo does NOT leapfrog commit before gate completes.
            Thread.sleep(40)
            assertFalse("Undo must not run before commit completes", events.contains("undo_start"))

            gate.complete(Unit)
            val doneDeadline = System.currentTimeMillis() + 3000
            while (!events.contains("undo_done") && System.currentTimeMillis() < doneDeadline) Thread.sleep(5)
            // Allow final stats refresh to settle.
            val statsDeadline = System.currentTimeMillis() + 3000
            while (ctrl.uiState.value.learningStats.totalConfirmedWords != 0 &&
                System.currentTimeMillis() < statsDeadline
            ) Thread.sleep(5)

            assertEquals(listOf("commit_start:water", "commit_done:water", "undo_start", "undo_done"), events)
            assertEquals(0, persisted)
            assertEquals(0, ctrl.uiState.value.learningStats.totalConfirmedWords)
            assertTrue(ctrl.uiState.value.sentenceWords.isEmpty())
        } finally {
            ioScope.cancel()
        }
    }

    // ------------------------------------------------------------------ eyes-closed undo & look-away

    @Test
    fun eyesClosedTwoSecondsUndoesLastWordRevertsLearningShowsBannerAndTicksWithoutSpeaking() {
        controller = newController(undoFeedbackMs = 40L)
        readyToListen()
        confirmWordByTouch("i")
        confirmWordByTouch("water")
        assertEquals(listOf("i", "water"), ui.sentenceWords)
        assertEquals(2, ui.learningStats.totalConfirmedWords)

        // Open baseline then 2.1 s both-eyes closed.
        feed(150) { gaze() }
        feed(2_150) { gaze(blinkLeft = 0.88f, blinkRight = 0.88f) }

        assertEquals(listOf("i"), ui.sentenceWords)
        assertEquals(1, engine.undoCalls)
        assertEquals(1, ui.learningStats.totalConfirmedWords)
        assertEquals(1, undoTicks)
        assertEquals("Removed 'water'", controller.undoFeedbackMessage.value)
        assertTrue("Eyes-closed undo must never speak", spoken.isEmpty())

        Thread.sleep(90)
        assertNull("Undo feedback banner must auto-dismiss", controller.undoFeedbackMessage.value)
    }

    @Test
    fun eyesClosedSixSecondsTriggersOnlyOneUndoUntilEyesReopen() {
        readyToListen()
        confirmWordByTouch("i")
        confirmWordByTouch("water")

        feed(150) { gaze() }
        // Hold closed 6.0 s continuously -> must remove only "water".
        feed(6_000) { gaze(blinkLeft = 0.90f, blinkRight = 0.90f) }

        assertEquals(listOf("i"), ui.sentenceWords)
        assertEquals(1, engine.undoCalls)
        assertEquals(1, undoTicks)
        assertTrue(spoken.isEmpty())

        // Open eyes to re-arm, then close 2.1 s -> removes "i".
        feed(200) { gaze(blinkLeft = 0.05f, blinkRight = 0.05f) }
        feed(2_150) { gaze(blinkLeft = 0.90f, blinkRight = 0.90f) }

        assertTrue(ui.sentenceWords.isEmpty())
        assertEquals(2, engine.undoCalls)
        assertEquals(2, undoTicks)
        assertEquals("Removed 'i'", controller.undoFeedbackMessage.value)
        assertTrue(spoken.isEmpty())
    }

    @Test
    fun eyesClosedNormalBlinksNeverTriggerUndo() {
        readyToListen()
        confirmWordByTouch("water")

        feed(150) { gaze() }
        repeat(6) {
            feed(330) { gaze(blinkLeft = 0.90f, blinkRight = 0.90f) }
            feed(250) { gaze(blinkLeft = 0.05f, blinkRight = 0.05f) }
        }

        assertEquals(listOf("water"), ui.sentenceWords)
        assertEquals(0, engine.undoCalls)
        assertEquals(0, undoTicks)
        assertNull(controller.undoFeedbackMessage.value)
        assertTrue(spoken.isEmpty())
    }

    @Test
    fun eyesClosedNeverTriggersOnEmptySentenceCalibrationOrEmergency() {
        readyToListen()

        // 1) Empty sentence -> no trigger
        feed(150) { gaze() }
        feed(3_000) { gaze(blinkLeft = 0.90f, blinkRight = 0.90f) }
        assertEquals(0, engine.undoCalls)
        assertEquals(0, undoTicks)
        assertNull(controller.undoFeedbackMessage.value)

        // Add a word, then test CALIBRATING and EMERGENCY_MENU.
        feed(150) { gaze() }
        confirmWordByTouch("water")

        // 2) Calibration -> no trigger
        controller.onEvent(LazarusEvent.StartCalibration)
        assertEquals(LazarusFsmState.CALIBRATING, ui.fsmState)
        feed(150) { gaze() }
        feed(3_000) { gaze(blinkLeft = 0.90f, blinkRight = 0.90f) }
        assertEquals(listOf("water"), ui.sentenceWords)
        assertEquals(0, engine.undoCalls)
        assertEquals(0, undoTicks)

        // 3) Emergency mode -> no trigger
        controller.skipCalibration()
        controller.onEvent(LazarusEvent.ModeChanged(LazarusMode.EMERGENCY_MENU))
        feed(150) { gaze() }
        feed(3_000) { gaze(blinkLeft = 0.90f, blinkRight = 0.90f) }
        assertEquals(listOf("water"), ui.sentenceWords)
        assertEquals(0, engine.undoCalls)
        assertEquals(0, undoTicks)
        assertNull(controller.undoFeedbackMessage.value)
        assertTrue(spoken.isEmpty())
    }

    @Test
    fun eyesClosedWithHighLookDownUndoesAndNeverTriggersSpeak() {
        readyToListen()
        confirmWordByTouch("i")
        confirmWordByTouch("water")

        feed(150) { gaze() }
        // Eyelid closure can elevate eyeLookDown; blink gate must keep Speak silent while undo fires.
        feed(2_200) { gaze(blinkLeft = 0.85f, blinkRight = 0.85f, lookDown = 0.72f) }

        assertEquals(listOf("i"), ui.sentenceWords)
        assertEquals(1, engine.undoCalls)
        assertEquals(1, undoTicks)
        assertTrue("Closed eyes with high lookDown must NEVER speak", spoken.isEmpty())
        assertEquals(0f, controller.speakChipGazeProgress.value, 1e-4f)
    }

    @Test
    fun lookingAwayDuringGazeConfirmingKeepsTop3CandidatesWaiting() {
        readyToListen()
        showCandidates("water", "pain", "help")
        assertEquals(LazarusFsmState.GAZE_CONFIRMING, ui.fsmState)

        // Look away completely (faceDetected = false) for 5 seconds.
        val end = ts + 5_000L
        while (ts < end) {
            ts += 33L
            controller.onTelemetry(telemetry(null, face = false))
        }

        assertEquals(LazarusFsmState.GAZE_CONFIRMING, ui.fsmState)
        assertEquals(listOf("water", "pain", "help"), ui.top3Candidates.map { it.wordId })
        assertTrue(spoken.isEmpty())
    }

    companion object {
        fun candidates(vararg words: String) = VsrPredictionResult.Candidates(
            top3 = words.mapIndexed { i, w -> WordCandidate(w, w, 1f - i * 0.1f, 0.9f - i * 0.1f, -1f) },
            latencyMs = 10L,
            clipEmbedding = FloatArray(768),
            clipArticulatory = FloatArray(30 * 128),
        )
    }
}
