package com.lazarus.app

import android.content.Context
import com.lazarus.app.data.CalibrationProfileStore
import com.lazarus.app.data.GazeTelemetryLogger
import com.lazarus.app.data.IcuVocabData
import com.lazarus.app.data.RecordedClipEnroller
import com.lazarus.app.ui.EmergencyGazeDriver
import com.lazarus.app.ui.components.VocabPreset
import com.lazarus.contracts.LazarusEvent
import com.lazarus.contracts.LearningMeterStats
import com.lazarus.contracts.SupportedLocale
import com.lazarus.contracts.VsrEngineMode
import com.lazarus.contracts.WordVsrEngine
import com.lazarus.gaze.GazeSelectorImpl
import com.lazarus.vsr.WordVsrEngineImpl
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** App-only lifecycle capabilities absent from the locked WordVsrEngine contract.
 * Injected engines implement this alongside WordVsrEngine; production uses the adapter below.
 */
interface LazarusEngineLifecycle {
    fun isPretrainedAvailable(): Boolean
    fun loadSeedSentences(sentences: List<String>)
    fun enrolledWordCounts(): Map<String, Int>
    fun close()
}

/** Owns the Core-mode object graph, but never owns or cancels the caller's scope. */
class LazarusRuntime internal constructor(
    filesDir: File,
    private val vocabData: IcuVocabData,
    onSpeak: (String, SupportedLocale, String?) -> Unit,
    scope: CoroutineScope,
    private val userId: String,
    val engine: WordVsrEngine,
    autoCalibration: Boolean = true,
    onUndoFeedbackTick: () -> Unit = {},
) : AutoCloseable {
    constructor(
        context: Context,
        vocabData: IcuVocabData,
        onSpeak: (String, SupportedLocale, String?) -> Unit,
        scope: CoroutineScope,
        userId: String = "vivek",
        engineFactory: (Context, String) -> WordVsrEngine = { c, u -> WordVsrEngineImpl.createAndroid(c, u) },
        autoCalibration: Boolean = true,
        onUndoFeedbackTick: () -> Unit = {},
    ) : this(context.filesDir, vocabData, onSpeak, scope, userId, engineFactory(context, userId), autoCalibration, onUndoFeedbackTick)

    private val lifecycle: LazarusEngineLifecycle = when (engine) {
        is WordVsrEngineImpl -> object : LazarusEngineLifecycle {
            override fun isPretrainedAvailable() = engine.isPretrainedAvailable()
            override fun loadSeedSentences(sentences: List<String>) = engine.loadSeedSentences(sentences)
            override fun enrolledWordCounts() = engine.enrolledWordCounts()
            override fun close() = engine.close()
        }
        is LazarusEngineLifecycle -> engine
        else -> error("Injected WordVsrEngine must also implement LazarusEngineLifecycle")
    }
    private val runtimeJob = SupervisorJob(scope.coroutineContext[Job])
    private val runtimeScope = CoroutineScope(scope.coroutineContext + runtimeJob)
    private val configurationMutex = Mutex()
    private val closed = AtomicBoolean(false)
    private val calibrationStore = CalibrationProfileStore(File(filesDir, "calibration"))
    private val gazeLogger = GazeTelemetryLogger()
    private var preset = VocabPreset.CORE_40
    private var initializedVocab: List<String>? = null
    private var initializedMode: VsrEngineMode? = null
    private var seededVocab: List<String>? = null
    private var calibrationLoaded = false
    private var wasTtsSpeaking = false
    private val ttsLock = Any()
    private val mutableLearningStats = MutableStateFlow(LearningMeterStats(0, emptyList()))
    private val mutableEnrolledWordCounts = MutableStateFlow<Map<String, Int>>(emptyMap())

    val learningStats = mutableLearningStats.asStateFlow()
    val enrolledWordCounts = mutableEnrolledWordCounts.asStateFlow()
    val gazeSelector = GazeSelectorImpl()
    val emergencyGazeDriver = EmergencyGazeDriver(vocabData.emergencyPhrases, gazeLogger = gazeLogger)

    // The controller's default activeVocabIds is empty. Route its mode changes through the
    // runtime so toggling diagnostics cannot accidentally discard the selected vocabulary.
    private val controllerEngine = object : WordVsrEngine by engine {
        override suspend fun initialize(mode: VsrEngineMode, activeVocabIds: List<String>) {
            configure(preset, mode, updateControllerMode = false)
        }
    }
    val controller = LazarusStateController(
        vsrEngine = controllerEngine,
        gazeSelector = gazeSelector,
        onSpeak = onSpeak,
        scope = runtimeScope,
        userId = userId,
        autoCalibration = autoCalibration,
        onUndoFeedbackTick = onUndoFeedbackTick,
    )

    /** Idempotent for the same configuration; seeds are reloaded only when vocabulary changes. */
    suspend fun initialize(
        preset: VocabPreset,
        mode: VsrEngineMode? = null,
        loadSavedCalibration: Boolean = true,
    ) {
        configure(preset, mode, updateControllerMode = true, loadSavedCalibration = loadSavedCalibration)
    }

    private suspend fun configure(
        preset: VocabPreset,
        mode: VsrEngineMode?,
        updateControllerMode: Boolean,
        loadSavedCalibration: Boolean = true,
    ) {
        check(!closed.get()) { "LazarusRuntime is closed" }
        withContext(runtimeJob) {
            configurationMutex.withLock {
                val selectedMode = mode ?: if (lifecycle.isPretrainedAvailable()) {
                    VsrEngineMode.HYBRID_PRETRAINED_PLUS_ARTICULATORY
                } else {
                    VsrEngineMode.RULES_SAFE_ARTICULATORY_ONLY
                }
                val vocab = when (preset) {
                    VocabPreset.CORE_40 -> vocabData.core40Words
                    VocabPreset.CORE_25 -> RecordedClipEnroller.CORE_25_WORD_IDS.filter {
                        it in vocabData.core40Words || it in vocabData.extended60Words
                    }
                }
                if (initializedMode != selectedMode || initializedVocab != vocab) {
                    engine.initialize(selectedMode, vocab)
                    initializedMode = selectedMode
                    initializedVocab = vocab
                }
                if (seededVocab != vocab) {
                    lifecycle.loadSeedSentences(vocabData.ngramSeedSentences)
                    seededVocab = vocab
                }
                this@LazarusRuntime.preset = preset
                mutableLearningStats.value = engine.getLearningStats(userId)
                mutableEnrolledWordCounts.value = lifecycle.enrolledWordCounts()
                if (!calibrationLoaded) {
                    if (loadSavedCalibration) {
                        calibrationStore.load(userId)?.let {
                            controller.onEvent(LazarusEvent.CalibrationCompleted(it))
                            emergencyGazeDriver.applyCalibration(it)
                        }
                    }
                    calibrationLoaded = true
                }
                if (updateControllerMode) controller.updateEngineMode(selectedMode)
            }
        }
    }

    fun onTtsSpeaking(isSpeaking: Boolean) = synchronized(ttsLock) {
        val finished = wasTtsSpeaking && !isSpeaking
        wasTtsSpeaking = isSpeaking
        if (finished) controller.onEvent(LazarusEvent.SpeechFinished)
    }

    fun onCalibrationCompleted() {
        val profile = gazeSelector.getCalibrationProfile()
        emergencyGazeDriver.applyCalibration(profile)
        calibrationStore.save(userId, profile)
    }

    override fun close() {
        if (closed.compareAndSet(false, true)) {
            runtimeJob.cancel()
            emergencyGazeDriver.setActive(false)
            gazeLogger.reset()
            lifecycle.close()
        }
    }
}
