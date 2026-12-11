package com.lazarus.app

import com.lazarus.app.data.CalibrationProfileStore
import com.lazarus.app.data.EmergencyPhrase
import com.lazarus.app.data.RecordedClipEnroller
import com.lazarus.app.data.VocabRepository
import com.lazarus.app.ui.components.VocabPreset
import com.lazarus.contracts.CapturedClip
import com.lazarus.contracts.FrameTelemetry
import com.lazarus.contracts.GazeCalibrationProfile
import com.lazarus.contracts.GazeRawFrame
import com.lazarus.contracts.LazarusEvent
import com.lazarus.contracts.LazarusFsmState
import com.lazarus.contracts.LearningMeterStats
import com.lazarus.contracts.VsrEngineMode
import com.lazarus.contracts.VsrPredictionResult
import com.lazarus.contracts.WordVsrEngine
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class LazarusRuntimeTest {
    @get:Rule val temp = TemporaryFolder()
    private val vocab = VocabRepository.parse(File("src/main/assets/icu_vocab_v1.json").readText())

    /** Fake lifecycle/recognition engine: no model, inference, or measured performance. */
    private class FakeEngine(private val pretrained: Boolean = false) : WordVsrEngine, LazarusEngineLifecycle {
        val initializations = mutableListOf<Pair<VsrEngineMode, List<String>>>()
        val seedLoads = mutableListOf<List<String>>()
        val calls = mutableListOf<String>()
        val stats = LearningMeterStats(7, listOf(0f, 1f))
        val counts = mapOf("water" to 3, "help" to 2)
        var statsUser: String? = null
        var closes = 0
        override fun isPretrainedAvailable() = pretrained
        override suspend fun initialize(mode: VsrEngineMode, activeVocabIds: List<String>) {
            calls += "initialize"
            initializations += mode to activeVocabIds
        }
        override fun loadSeedSentences(sentences: List<String>) {
            calls += "seeds"
            seedLoads += sentences
        }
        override fun enrolledWordCounts() = counts
        override suspend fun getLearningStats(userId: String): LearningMeterStats {
            calls += "stats"
            statsUser = userId
            return stats
        }
        override fun close() { closes++ }
        override suspend fun predict(clip: CapturedClip, prevWords: List<String>): VsrPredictionResult =
            error("Fake engine must not recognize clips in lifecycle tests")
        override suspend fun commitConfirmation(
            userId: String, confirmedWordId: String, prevWords: List<String>,
            clipEmbedding: FloatArray?, clipArticulatory: FloatArray, wasTop1: Boolean,
        ): Long = error("Unexpected learning in lifecycle test")
        override suspend fun undoLastConfirmation(userId: String): Boolean = error("Unexpected undo")
    }

    private fun runtime(scope: CoroutineScope, engine: FakeEngine, root: File = temp.newFolder(),
                        spoken: MutableList<String> = mutableListOf()) = LazarusRuntime(
        root, vocab, { text, _, _ -> spoken += text }, scope, "test-user", engine,
    )

    @Test fun automaticModeUsesHybridWhenPretrainedIsAvailable() = runTest {
        val engine = FakeEngine(pretrained = true)
        val runtime = runtime(this, engine)
        try {
            runtime.initialize(VocabPreset.CORE_40)
            runCurrent()
            assertEquals(listOf(VsrEngineMode.HYBRID_PRETRAINED_PLUS_ARTICULATORY to vocab.core40Words), engine.initializations)
            assertEquals(VsrEngineMode.HYBRID_PRETRAINED_PLUS_ARTICULATORY, runtime.controller.uiState.value.engineMode)
            assertEquals(engine.stats, runtime.learningStats.value)
            assertEquals(engine.counts, runtime.enrolledWordCounts.value)
            assertEquals("test-user", engine.statsUser)
            assertEquals(listOf("initialize", "seeds", "stats"), engine.calls.take(3))
        } finally { runtime.close() }
    }

    @Test fun automaticModeUsesRulesAndCanonicalCore25WithoutPretrained() = runTest {
        val engine = FakeEngine()
        val runtime = runtime(this, engine)
        try {
            runtime.initialize(VocabPreset.CORE_25, null)
            runCurrent()
            assertEquals(listOf(VsrEngineMode.RULES_SAFE_ARTICULATORY_ONLY to
                RecordedClipEnroller.CORE_25_WORD_IDS), engine.initializations)
            assertEquals(RecordedClipEnroller.CORE_25_WORD_IDS.toSet(), engine.initializations.single().second.toSet())
        } finally { runtime.close() }
    }

    @Test fun explicitModesOverrideAvailability() = runTest {
        for (pretrained in listOf(false, true)) {
            for (mode in VsrEngineMode.entries) {
                val engine = FakeEngine(pretrained)
                val runtime = runtime(this, engine)
                try {
                    runtime.initialize(VocabPreset.CORE_40, mode)
                    runCurrent()
                    assertEquals(listOf(mode to vocab.core40Words), engine.initializations)
                    assertEquals(mode, runtime.controller.uiState.value.engineMode)
                } finally { runtime.close() }
            }
        }
    }

    @Test fun repeatedInitializeAndModeChangesLoadSeedsOnlyOnce() = runTest {
        val engine = FakeEngine()
        val runtime = runtime(this, engine)
        try {
            repeat(2) {
                runtime.initialize(VocabPreset.CORE_40)
                runCurrent()
            }
            runtime.initialize(VocabPreset.CORE_40, VsrEngineMode.PRETRAINED_ONLY)
            runCurrent()
            assertEquals(listOf(vocab.ngramSeedSentences), engine.seedLoads)
            assertEquals(2, engine.initializations.size)
        } finally { runtime.close() }
    }

    @Test fun changingVocabularyReloadsSeedsAndControllerModeChangeKeepsCore25() = runTest {
        val engine = FakeEngine()
        val runtime = runtime(this, engine)
        try {
            runtime.initialize(VocabPreset.CORE_40)
            runCurrent()
            runtime.initialize(VocabPreset.CORE_25)
            runCurrent()
            runtime.controller.updateEngineMode(VsrEngineMode.PRETRAINED_ONLY)
            runCurrent()
            assertEquals(2, engine.seedLoads.size)
            assertEquals(VsrEngineMode.PRETRAINED_ONLY, engine.initializations.last().first)
            assertEquals(RecordedClipEnroller.CORE_25_WORD_IDS.toSet(), engine.initializations.last().second.toSet())
        } finally { runtime.close() }
    }

    @Test fun speechFinishedIsSentOnlyOnTrueToFalseTransitions() = runTest {
        val runtime = runtime(this, FakeEngine())
        try {
            fun speak() = runtime.controller.onEvent(LazarusEvent.EmergencyPhraseSelected("P02", "I need water"))
            speak()
            repeat(2) { runtime.onTtsSpeaking(false) }
            assertTrue(runtime.controller.uiState.value.isSpeaking)
            repeat(2) { runtime.onTtsSpeaking(true) }
            assertTrue(runtime.controller.uiState.value.isSpeaking)
            runtime.onTtsSpeaking(false)
            assertFalse(runtime.controller.uiState.value.isSpeaking)
            speak()
            runtime.onTtsSpeaking(false)
            assertTrue(runtime.controller.uiState.value.isSpeaking)
            runtime.onTtsSpeaking(true)
            runtime.onTtsSpeaking(false)
            assertFalse(runtime.controller.uiState.value.isSpeaking)
        } finally { runtime.close() }
    }

    @Test fun calibrationIsPersistedRestoredAndAppliedToEmergencyDwell() = runTest {
        val root = temp.newFolder()
        val profile = GazeCalibrationProfile(0f, -0.3f, 0.3f, dwellDurationMs = 120L)
        val runtime = runtime(this, FakeEngine(), root)
        val confirmed = mutableListOf<EmergencyPhrase>()
        try {
            runtime.gazeSelector.setCalibration(profile)
            runtime.onCalibrationCompleted()
            assertEquals(profile, CalibrationProfileStore(File(root, "calibration")).load("test-user"))
            runtime.emergencyGazeDriver.setActive(true)
            for (ts in 1000L..1500L step 30L) {
                runtime.emergencyGazeDriver.onTelemetry(telemetry(ts)) { confirmed += it }
            }
            assertEquals(1, confirmed.size)
        } finally { runtime.close() }
        val restored = runtime(this, FakeEngine(), root)
        try {
            restored.initialize(VocabPreset.CORE_40)
            runCurrent()
            assertEquals(profile, restored.gazeSelector.getCalibrationProfile())
            assertEquals(LazarusFsmState.LISTENING_LIPS, restored.controller.uiState.value.fsmState)
        } finally { restored.close() }
        val forced = runtime(this, FakeEngine(), root)
        try {
            forced.initialize(VocabPreset.CORE_40, loadSavedCalibration = false)
            runCurrent()
            assertEquals(LazarusFsmState.CALIBRATING, forced.controller.uiState.value.fsmState)
        } finally { forced.close() }
    }

    @Test fun initializeDoesNotSpeakAndCloseReleasesEngineWithoutCancellingCaller() = runTest {
        val engine = FakeEngine()
        val spoken = mutableListOf<String>()
        val runtime = runtime(this, engine, spoken = spoken)
        runtime.initialize(VocabPreset.CORE_40)
        runCurrent()
        assertTrue(spoken.isEmpty())
        runtime.controller.onEvent(LazarusEvent.EmergencyPhraseSelected("P02", "I need water"))
        assertEquals(listOf("I need water"), spoken)
        runtime.close()
        runtime.close()
        assertEquals(1, engine.closes)
        assertTrue(coroutineContext[Job]!!.isActive)
    }

    private fun telemetry(ts: Long) = FrameTelemetry(
        ts, true, true, true, floatArrayOf(), floatArrayOf(), 0f, null, null,
        GazeRawFrame(ts, -0.9f, 0.9f, 0f, 0f, 0f, 0f, 0f),
    )
}
