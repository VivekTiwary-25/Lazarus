package com.lazarus.app

import com.lazarus.app.data.EnrollmentProgress
import com.lazarus.app.data.EnrollmentSummary
import com.lazarus.app.data.RecordedClipEnroller
import com.lazarus.app.data.VocabRepository
import com.lazarus.app.ui.components.VocabPreset
import com.lazarus.contracts.CapturedClip
import com.lazarus.contracts.FrameTelemetry
import com.lazarus.contracts.LazarusEvent
import com.lazarus.contracts.LazarusMode
import com.lazarus.contracts.LearningMeterStats
import com.lazarus.contracts.VsrEngineMode
import com.lazarus.contracts.VsrPredictionResult
import com.lazarus.contracts.WordVsrEngine
import com.lazarus.vision.VisualVad
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class RuntimeAndRouterStressTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun rapidModeRoundTripsDiscardPendingAndActiveVadWithoutMixingTelemetry() {
        var mode = LazarusMode.WORD_MODE
        var speechStarts = 0
        val wordFrames = mutableListOf<Long>()
        val emergencyFrames = mutableListOf<Long>()
        val expectedWordFrames = mutableListOf<Long>()
        val expectedEmergencyFrames = mutableListOf<Long>()
        val clips = mutableListOf<CapturedClip>()
        val router = ModeFrameRouter(
            visualVad = VisualVad(targetPadFrames = 0, warmupFrames = 0, maxClipBrightnessJump = 0f),
            onWordTelemetry = {
                assertEquals(LazarusMode.WORD_MODE, mode)
                wordFrames += it.timestampMs
            },
            onEmergencyTelemetry = {
                assertEquals(LazarusMode.EMERGENCY_MENU, mode)
                emergencyFrames += it.timestampMs
            },
            onVadSpeechStarted = { speechStarts++ },
            onClipReady = { clips += it },
        )
        var timestamp = 0L
        fun feed(energy: Float = 0.2f): FrameTelemetry {
            val frame = syntheticFrame(++timestamp, energy)
            when (mode) {
                LazarusMode.WORD_MODE -> expectedWordFrames += timestamp
                LazarusMode.EMERGENCY_MENU -> expectedEmergencyFrames += timestamp
                else -> Unit
            }
            router.onFrame(frame, lipVadEnabled = true)
            return frame
        }
        fun switchTo(next: LazarusMode) {
            mode = next
            router.setMode(next)
        }

        repeat(6) { cycle ->
            val startsBefore = speechStarts
            // Alternate abandoning the trigger's first two frames and an active capture.
            val abandonActiveCapture = cycle % 2 == 1
            repeat(if (abandonActiveCapture) 5 else 2) { feed() }
            val startsAfterAbandon = startsBefore + if (abandonActiveCapture) 1 else 0
            assertEquals(startsAfterAbandon, speechStarts)
            for (next in listOf(LazarusMode.EMERGENCY_MENU, LazarusMode.RECORDER_MODE)) {
                switchTo(next)
                repeat(10) { feed() }
                repeat(7) { feed(0f) }
            }
            assertEquals(startsAfterAbandon, speechStarts)
            assertEquals(cycle, clips.size)

            switchTo(LazarusMode.WORD_MODE)
            val freshFrames = mutableListOf(feed(), feed())
            assertEquals("A new mode must require a fresh three-frame trigger", startsAfterAbandon, speechStarts)
            freshFrames += feed()
            assertEquals(startsAfterAbandon + 1, speechStarts)
            repeat(7) { freshFrames += feed(0f) }
            assertEquals(cycle + 1, clips.size)
            assertClipFrames(freshFrames, clips.last())
        }
        assertEquals(expectedWordFrames, wordFrames)
        assertEquals(expectedEmergencyFrames, emergencyFrames)
    }

    @Test
    fun disabledLipVadSuppressesAutomaticCaptureAndDiscardsPendingAndActiveFrames() {
        var speechStarts = 0
        val clips = mutableListOf<CapturedClip>()
        val statuses = mutableListOf<Pair<String, Boolean>>()
        val telemetry = mutableListOf<Long>()
        val router = ModeFrameRouter(
            visualVad = VisualVad(targetPadFrames = 0, warmupFrames = 0, maxClipBrightnessJump = 0f),
            onWordTelemetry = { telemetry += it.timestampMs },
            onVadSpeechStarted = { speechStarts++ },
            onClipReady = { clips += it },
            onVadStatus = { text, capturing -> statuses += text to capturing },
        )
        var timestamp = 0L
        fun feed(enabled: Boolean, energy: Float = 0.2f): FrameTelemetry {
            val frame = syntheticFrame(++timestamp, energy)
            router.onFrame(frame, lipVadEnabled = enabled)
            return frame
        }

        repeat(2) { feed(true) }
        repeat(20) { feed(false) }
        repeat(7) { feed(false, 0f) }
        assertEquals(0, speechStarts)
        assertTrue(clips.isEmpty())
        assertEquals("Ready" to false, statuses.last())

        repeat(2) { feed(true) }
        assertEquals(0, speechStarts)
        feed(true)
        assertEquals(1, speechStarts)
        repeat(20) { feed(false) }
        repeat(7) { feed(false, 0f) }
        assertEquals(1, speechStarts)
        assertTrue(clips.isEmpty())
        assertEquals("Ready" to false, statuses.last())

        val freshFrames = mutableListOf(feed(true), feed(true))
        assertEquals(1, speechStarts)
        freshFrames += feed(true)
        assertEquals(2, speechStarts)
        repeat(7) { freshFrames += feed(true, 0f) }
        assertEquals(1, clips.size)
        assertClipFrames(freshFrames, clips.single())
        assertEquals((1L..timestamp).toList(), telemetry)
    }

    @Test
    fun recorderBuffersOnlyBetweenStartAndStopAndOnlyInRecorderMode() {
        val automaticClips = mutableListOf<CapturedClip>()
        var automaticStarts = 0
        val router = ModeFrameRouter(
            onClipReady = { automaticClips += it },
            onVadSpeechStarted = { automaticStarts++ },
        )
        var timestamp = 0L
        fun feed(): FrameTelemetry = syntheticFrame(++timestamp).also {
            router.onFrame(it, lipVadEnabled = false)
        }

        router.setMode(LazarusMode.RECORDER_MODE)
        feed() // Before start is not part of the recording.
        assertNull(router.stopRecorderCapture())
        router.startRecorderCapture()
        val expected = mutableListOf(feed(), feed())
        router.setMode(LazarusMode.WORD_MODE)
        repeat(3) { feed() }
        router.setMode(LazarusMode.EMERGENCY_MENU)
        repeat(3) { feed() }
        router.setMode(LazarusMode.RECORDER_MODE)
        expected += feed()
        assertClipFrames(expected, requireNotNull(router.stopRecorderCapture()))
        repeat(3) { feed() }
        assertNull(router.stopRecorderCapture())

        router.startRecorderCapture()
        feed()
        router.startRecorderCapture() // A fresh start abandons the old buffer.
        val freshFrame = feed()
        assertClipFrames(listOf(freshFrame), requireNotNull(router.stopRecorderCapture()))
        assertNull(router.stopRecorderCapture())
        assertTrue(automaticClips.isEmpty())
        assertEquals(0, automaticStarts)
    }

    @Test
    fun presetRoundTripReloadsCanonicalSeedsWithoutLosingPretrainedOnlyMode() = runTest {
        val vocab = VocabRepository.parse(File("src/main/assets/icu_vocab_v1.json").readText())
        val engine = LifecycleFakeEngine()
        val runtime = LazarusRuntime(temp.newFolder(), vocab, { _, _, _ -> }, this, "test-user", engine)
        val expectedVocabularies = listOf(
            vocab.core40Words,
            RecordedClipEnroller.CORE_25_WORD_IDS,
            vocab.core40Words,
        )
        try {
            listOf(VocabPreset.CORE_40, VocabPreset.CORE_25, VocabPreset.CORE_40)
                .forEachIndexed { index, preset ->
                    runtime.initialize(preset, VsrEngineMode.PRETRAINED_ONLY)
                    runCurrent() // Drain the controller's asynchronous configuration callback.
                    assertEquals(listOf(40, 25, 40)[index], engine.initializations.last().second.size)
                    assertEquals(expectedVocabularies[index], engine.initializations.last().second)
                    assertEquals(VsrEngineMode.PRETRAINED_ONLY, runtime.controller.uiState.value.engineMode)
                    assertEquals(index + 1, engine.initializations.size)
                    assertEquals(List(index + 1) { vocab.ngramSeedSentences }, engine.seedLoads)
                }
            assertEquals(
                expectedVocabularies.map { VsrEngineMode.PRETRAINED_ONLY to it },
                engine.initializations,
            )
            assertEquals(listOf("initialize", "seeds", "initialize", "seeds", "initialize", "seeds"), engine.configurationCalls)
        } finally {
            runtime.close()
        }
    }

    @Test
    fun ttsCompletionRequiresTrueToFalseEdgeAndRepeatedFalseDoesNotFinishNewSpeech() = runTest {
        val vocab = VocabRepository.parse(File("src/main/assets/icu_vocab_v1.json").readText())
        val spoken = mutableListOf<String>()
        val runtime = LazarusRuntime(temp.newFolder(), vocab, { text, _, _ -> spoken += text }, this, "test-user", LifecycleFakeEngine())
        try {
            runtime.controller.onEvent(LazarusEvent.EmergencyPhraseSelected("P02", "I need water"))
            val firstSpeech = runtime.controller.uiState.value
            assertTrue(firstSpeech.isSpeaking)
            repeat(3) { runtime.onTtsSpeaking(false) }
            assertEquals(firstSpeech, runtime.controller.uiState.value)
            repeat(2) { runtime.onTtsSpeaking(true) }
            assertEquals(firstSpeech, runtime.controller.uiState.value)
            runtime.onTtsSpeaking(false)
            val finished = runtime.controller.uiState.value
            assertFalse(finished.isSpeaking)
            repeat(3) { runtime.onTtsSpeaking(false) }
            assertEquals(finished, runtime.controller.uiState.value)

            runtime.controller.onEvent(LazarusEvent.EmergencyPhraseSelected("P02", "I need water"))
            repeat(3) { runtime.onTtsSpeaking(false) }
            assertTrue(runtime.controller.uiState.value.isSpeaking)
            runtime.onTtsSpeaking(true)
            runtime.onTtsSpeaking(false)
            assertFalse(runtime.controller.uiState.value.isSpeaking)
            assertEquals(listOf("I need water", "I need water"), spoken)
        } finally {
            runtime.close()
        }
    }

    @Test
    fun closingRuntimeTwiceReleasesEngineOnceAndLeavesCallerScopeUsable() = runTest {
        val vocab = VocabRepository.parse(File("src/main/assets/icu_vocab_v1.json").readText())
        val engine = LifecycleFakeEngine()
        val runtime = LazarusRuntime(temp.newFolder(), vocab, { _, _, _ -> }, this, "test-user", engine)
        try {
            runtime.initialize(VocabPreset.CORE_40, VsrEngineMode.PRETRAINED_ONLY)
            runCurrent()
            runtime.close()
            runtime.close()
            assertEquals(1, engine.closes)
            assertTrue(coroutineContext[Job]!!.isActive)
            var callerWorkFinished = false
            launch { callerWorkFinished = true }
            runCurrent()
            assertTrue(callerWorkFinished)
        } finally {
            runtime.close()
        }
    }

    @Test
    fun duplicateEnrollmentBeforeDispatchAndWhileSuspendedPreservesProgressAndSummary() = runTest {
        val nextProgress = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        var calls = 0
        val coordinator = DiagnosticsCoordinator(
            scope = this,
            enroller = { progress ->
                calls++
                progress(EnrollmentProgress(1, 3, 1, 0, "water", 1))
                nextProgress.await()
                progress(EnrollmentProgress(2, 3, 1, 1, null, 2))
                finish.await()
                EnrollmentSummary(2, 1, mapOf("water" to 2), 3)
            },
            benchmark = { error("Benchmark must not run in enrollment test") },
            onEngineModeSelected = {}, onVocabPresetSelected = {},
            onRecalibrateGaze = {}, onClearSentence = {},
            ioDispatcher = StandardTestDispatcher(testScheduler),
        )
        coordinator.enrollRecordedClips()
        coordinator.enrollRecordedClips()
        assertTrue(coordinator.state.value.isEnrolling)
        runCurrent()
        assertEquals(1, calls)
        assertEquals("Enrolling 1/3 clips; 0 skipped", coordinator.state.value.enrollProgressText)
        coordinator.enrollRecordedClips()
        runCurrent()
        assertEquals(1, calls)
        assertEquals("Enrolling 1/3 clips; 0 skipped", coordinator.state.value.enrollProgressText)
        nextProgress.complete(Unit)
        runCurrent()
        assertTrue(coordinator.state.value.isEnrolling)
        assertEquals("Enrolling 2/3 clips; 1 skipped", coordinator.state.value.enrollProgressText)
        finish.complete(Unit)
        runCurrent()
        assertFalse(coordinator.state.value.isEnrolling)
        assertFalse(coordinator.state.value.isBenchmarking)
        assertEquals("Enrolled 2 clips; 1 skipped", coordinator.state.value.enrollProgressText)
        assertEquals(1, calls)
    }

    @Test
    fun overlappingDiagnosticsFailuresReleaseIndependentGuardsAndAllowRetry() = runTest {
        var enrollmentFailure: Exception = IllegalStateException("recording unreadable")
        var benchmarkFailure: Exception = IllegalStateException("model unavailable")
        var releaseEnrollment = CompletableDeferred<Unit>()
        var releaseBenchmark = CompletableDeferred<Unit>()
        var enrollCalls = 0
        var benchmarkCalls = 0
        val coordinator = DiagnosticsCoordinator(
            scope = this,
            enroller = { progress ->
                enrollCalls++
                progress(EnrollmentProgress(1, 2, 1, 0, "water", 1))
                releaseEnrollment.await()
                throw enrollmentFailure
            },
            benchmark = {
                benchmarkCalls++
                releaseBenchmark.await()
                throw benchmarkFailure
            },
            onEngineModeSelected = {}, onVocabPresetSelected = {},
            onRecalibrateGaze = {}, onClearSentence = {},
            ioDispatcher = StandardTestDispatcher(testScheduler),
        )

        repeat(2) { attempt ->
            if (attempt == 1) {
                // Missing exception messages use the class name, not a literal "null".
                enrollmentFailure = IllegalArgumentException()
                benchmarkFailure = UnsupportedOperationException()
                releaseEnrollment = CompletableDeferred()
                releaseBenchmark = CompletableDeferred()
            }
            coordinator.enrollRecordedClips()
            coordinator.runOnnxBenchmark()
            assertTrue(coordinator.state.value.isEnrolling)
            assertTrue(coordinator.state.value.isBenchmarking)
            assertEquals("Starting enrollment", coordinator.state.value.enrollProgressText)
            assertNull(coordinator.state.value.lastBenchmarkSummary)
            runCurrent()
            coordinator.enrollRecordedClips()
            coordinator.runOnnxBenchmark()
            runCurrent()
            assertEquals(attempt + 1, enrollCalls)
            assertEquals(attempt + 1, benchmarkCalls)
            assertEquals("Enrolling 1/2 clips; 0 skipped", coordinator.state.value.enrollProgressText)

            releaseEnrollment.complete(Unit)
            runCurrent()
            val enrollmentSummary = "Enrollment failed: " +
                (enrollmentFailure.message ?: enrollmentFailure.javaClass.simpleName)
            assertFalse(coordinator.state.value.isEnrolling)
            assertTrue(coordinator.state.value.isBenchmarking)
            assertEquals(enrollmentSummary, coordinator.state.value.enrollProgressText)
            assertNull(coordinator.state.value.lastBenchmarkSummary)

            releaseBenchmark.complete(Unit)
            runCurrent()
            assertFalse(coordinator.state.value.isEnrolling)
            assertFalse(coordinator.state.value.isBenchmarking)
            assertEquals(enrollmentSummary, coordinator.state.value.enrollProgressText)
            assertEquals(
                "Benchmark failed: " + (benchmarkFailure.message ?: benchmarkFailure.javaClass.simpleName),
                coordinator.state.value.lastBenchmarkSummary,
            )
        }
    }

    private fun syntheticFrame(timestamp: Long, energy: Float = 0.2f) = FrameTelemetry(
        timestampMs = timestamp,
        faceDetected = true,
        lipsTracked = true,
        eyesTracked = false,
        faceBoxNorm = floatArrayOf(0f, 0f, 1f, 1f),
        nineNeutralDotsNorm = FloatArray(18),
        lipMotionEnergy = energy,
        mouthCrop96Gray = ByteArray(96 * 96) { timestamp.toByte() },
        articulatory128 = FloatArray(128).also { it[(timestamp % 128).toInt()] = 1f },
        gazeRawSignal = null,
    )

    private fun assertClipFrames(expected: List<FrameTelemetry>, actual: CapturedClip) {
        assertEquals(expected.first().timestampMs, actual.startMs)
        assertEquals(expected.last().timestampMs, actual.endMs)
        assertEquals(expected.size, actual.mouthCrops96.size)
        assertEquals(expected.size, actual.articulatorySeq.size)
        expected.forEachIndexed { index, frame ->
            assertArrayEquals(frame.mouthCrop96Gray, actual.mouthCrops96[index])
            assertArrayEquals(frame.articulatory128, actual.articulatorySeq[index], 0f)
        }
        assertEquals(expected.maxOf { it.lipMotionEnergy }, actual.peakMotionEnergy, 0f)
    }

    /** Lifecycle-only fake: no model inference, enrollment, or performance measurements. */
    private class LifecycleFakeEngine : WordVsrEngine, LazarusEngineLifecycle {
        val initializations = mutableListOf<Pair<VsrEngineMode, List<String>>>()
        val seedLoads = mutableListOf<List<String>>()
        val configurationCalls = mutableListOf<String>()
        var closes = 0
        override fun isPretrainedAvailable() = true
        override suspend fun initialize(mode: VsrEngineMode, activeVocabIds: List<String>) {
            configurationCalls += "initialize"
            initializations += mode to activeVocabIds.toList()
        }
        override fun loadSeedSentences(sentences: List<String>) {
            configurationCalls += "seeds"
            seedLoads += sentences.toList()
        }
        override fun enrolledWordCounts() = emptyMap<String, Int>()
        override suspend fun getLearningStats(userId: String) = LearningMeterStats(0, emptyList())
        override fun close() { closes++ }
        override suspend fun predict(clip: CapturedClip, prevWords: List<String>): VsrPredictionResult =
            error("Inference must not run in lifecycle tests")
        override suspend fun commitConfirmation(
            userId: String, confirmedWordId: String, prevWords: List<String>,
            clipEmbedding: FloatArray?, clipArticulatory: FloatArray, wasTop1: Boolean,
        ): Long = error("Learning must not run in lifecycle tests")
        override suspend fun undoLastConfirmation(userId: String): Boolean =
            error("Undo must not run in lifecycle tests")
    }
}
