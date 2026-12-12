package com.lazarus.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.lazarus.app.data.CalibrationProfileStore
import com.lazarus.app.data.GazeTelemetryLogger
import com.lazarus.app.data.VocabRepository
import com.lazarus.contracts.CalibrationStep
import com.lazarus.contracts.CapturedClip
import com.lazarus.contracts.FrameTelemetry
import com.lazarus.contracts.GazeUiState
import com.lazarus.contracts.GazeZone
import com.lazarus.contracts.LazarusEvent
import com.lazarus.contracts.LazarusFsmState
import com.lazarus.contracts.LazarusMode
import com.lazarus.contracts.LazarusUiState
import com.lazarus.contracts.SupportedLocale
import com.lazarus.contracts.VsrEngineMode
import com.lazarus.contracts.VsrPredictionResult
import com.lazarus.contracts.WordCandidate
import com.lazarus.contracts.WordVsrEngine
import com.lazarus.gaze.EyesClosedUndoDetector
import com.lazarus.gaze.GazeSelectorImpl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Immutable telemetry snapshot of the most recent real VSR prediction and its OOV gate decision.
 * Defaults represent "nothing has happened yet"; `null` fields mean "not measured" (never fabricated).
 */
data class LastPredictionAnalytics(
    val top3: List<WordCandidate> = emptyList(),
    val gateDecision: String = "No predictions yet",
    val accepted: Boolean? = null,
    val maxSimilarity: Float? = null,
    val latencyMs: Long? = null,
    val timestampMs: Long = 0L,
)

/**
 * Pure-Kotlin Lazarus finite state machine + safety orchestration (host-JVM testable).
 *
 * Locked safety invariants enforced here:
 * - Lip V-VAD clips are accepted ONLY while `fsmState.isLipVadEnabled`; gaze candidate
 *   confirmation runs ONLY while in [LazarusFsmState.GAZE_CONFIRMING]. Never both.
 * - Centre Re-Arm Rule: dwell is reset on every entry into GAZE_CONFIRMING (delegated to
 *   [GazeSelectorImpl]), so resting eyes on Centre never auto-confirm Top-1.
 * - Card mapping: CENTER -> index 0, LEFT -> 1, RIGHT -> 2, UP_RETRY -> Retry (learns nothing).
 * - Confirming a word NEVER speaks. Word Mode speaks only on explicit [LazarusEvent.SpeakRequested]
 *   (tap, or hands-free Look-Up dwell on the Speak chip) with a non-empty sentence.
 * - Emergency phrases speak immediately on explicit selection; mode changes never speak.
 *
 * Thread-safety: all public entry points serialise on an internal lock, so camera-analyzer
 * telemetry and UI events may arrive on different threads. `onSpeak` is invoked under that
 * lock; it must only enqueue speech (not block) and may call back into [onEvent].
 */
class LazarusStateController(
    private val vsrEngine: WordVsrEngine,
    private val gazeSelector: GazeSelectorImpl = GazeSelectorImpl(),
    private val onSpeak: (text: String, locale: SupportedLocale, phraseId: String?) -> Unit,
    private val scope: CoroutineScope,
    private val userId: String = "vivek",
    private val activeVocabIds: List<String> = emptyList(),
    private val notSureDisplayMs: Long = NOT_SURE_DISPLAY_MS,
    private val speakingTimeoutMs: Long = SPEAKING_TIMEOUT_MS,
    private val calibrationStore: CalibrationProfileStore? = null,
    private val gazeLogger: GazeTelemetryLogger = GazeTelemetryLogger(),
    private val autoCalibration: Boolean = true,
    private val onUndoFeedbackTick: () -> Unit = {},
    private val undoFeedbackDisplayMs: Long = UNDO_FEEDBACK_DISPLAY_MS,
) {
    private val lock = Any()
    private val pendingEngineOps = ArrayDeque<suspend () -> Unit>()
    private var engineQueueJob: Job? = null
    /** Successful confirmations persisted in FIFO order and eligible for Undo rollback. */
    private var undoableConfirmations = 0

    private val _uiState = MutableStateFlow(LazarusUiState())
    val uiState: StateFlow<LazarusUiState> = _uiState.asStateFlow()

    private val _speakChipGazeProgress = MutableStateFlow(0f)
    /** Hands-free Speak chip dwell ring, `0f..1f`. Always `0f` when the sentence is empty. */
    val speakChipGazeProgress: StateFlow<Float> = _speakChipGazeProgress.asStateFlow()

    private val _undoFeedbackMessage = MutableStateFlow<String?>(null)
    /** Brief visual confirmation banner (e.g. "Removed 'water'") shown for ~2 s after eyes-closed undo. */
    val undoFeedbackMessage: StateFlow<String?> = _undoFeedbackMessage.asStateFlow()

    private val eyesClosedUndoDetector = EyesClosedUndoDetector()

    private val _lastPredictionLatencyMs = MutableStateFlow<Long?>(null)
    /**
     * Latency reported by the VSR engine for the most recent prediction it actually produced.
     * `null` until a real prediction arrives; never fabricated (engine-failure fallbacks don't count).
     */
    val lastPredictionLatencyMs: StateFlow<Long?> = _lastPredictionLatencyMs.asStateFlow()

    private val _lastPredictionAnalytics = MutableStateFlow(LastPredictionAnalytics())
    /**
     * Read-only telemetry snapshot of the most recent prediction and its OOV gate decision, for the
     * Analytics screen. Observational only: it never drives FSM transitions, learning or speech.
     */
    val lastPredictionAnalytics: StateFlow<LastPredictionAnalytics> = _lastPredictionAnalytics.asStateFlow()

    private val _isGazeCalibrated = MutableStateFlow(false)
    /** True only after a saved profile was loaded or a valid calibration completed; false after skip. */
    val isGazeCalibrated: StateFlow<Boolean> = _isGazeCalibrated.asStateFlow()

    /** Embeddings of the prediction currently shown as Top-3 cards (needed for learning). */
    private var pendingPrediction: VsrPredictionResult.Candidates? = null
    private var notSureJob: Job? = null
    private var undoFeedbackJob: Job? = null
    private var speakingJob: Job? = null
    /** Incremented whenever the FSM leaves INFERRING, so stale predictions are dropped. */
    private var inferenceGeneration = 0L

    /** `centerArmed` as reported by the selector on the previous GAZE_CONFIRMING frame. */
    private var lastObservedCenterArmed = false

    private val state: LazarusUiState get() = _uiState.value

    private fun resetGazeTelemetry() {
        gazeLogger.reset()
        lastObservedCenterArmed = false
    }

    /**
     * [GazeSelectorImpl] clears its arming flag in the same frame it confirms (to force re-arming for
     * the next pick), so the confirming [GazeUiState] always reports `centerArmed=false`. A CENTER dwell
     * only accumulates while armed, so for the telemetry line we report the flag the selector
     * had on the frame before the confirmation. Non-confirming frames are passed through untouched.
     */
    private fun loggedGazeState(g: GazeUiState): GazeUiState {
        if (g.confirmedZone == null) {
            lastObservedCenterArmed = g.centerArmed
            return g
        }
        val armed = lastObservedCenterArmed || g.centerArmed
        lastObservedCenterArmed = false
        return g.copy(centerArmed = armed)
    }

    private inline fun mutate(block: (LazarusUiState) -> LazarusUiState) {
        _uiState.value = block(_uiState.value)
    }

    init {
        // Calibrated users survive restarts: reuse the saved profile and skip straight to listening.
        val saved = calibrationStore?.load(userId)
        if (saved != null) {
            gazeSelector.setCalibration(saved)
            _isGazeCalibrated.value = true
            mutate {
                it.copy(
                    fsmState = LazarusFsmState.LISTENING_LIPS,
                    calibrationStep = CalibrationStep.COMPLETE,
                    calibrationProgress = 1f,
                    gazeState = idleGazeState(false),
                )
            }
        }
    }

    // =================================================================== telemetry

    fun onTelemetry(frame: FrameTelemetry): Unit = synchronized(lock) {
        mutate {
            it.copy(
                faceDetected = frame.faceDetected,
                lipsTracked = frame.lipsTracked,
                eyesTracked = frame.eyesTracked,
            )
        }

        if (!frame.faceDetected) {
            gazeSelector.onFaceLost()
            eyesClosedUndoDetector.onFaceLost()
            resetGazeTelemetry()
            _speakChipGazeProgress.value = 0f
            if (state.fsmState == LazarusFsmState.GAZE_CONFIRMING) {
                mutate { it.copy(gazeState = idleGazeState(it.gazeState.centerArmed)) }
            }
            return
        }

        val gaze = frame.gazeRawSignal
        if (gaze == null) {
            if (state.sentenceWords.isEmpty()) _speakChipGazeProgress.value = 0f
            return
        }

        val eyesClosedUndoEnabled = state.mode == LazarusMode.WORD_MODE &&
            state.sentenceWords.isNotEmpty() &&
            state.fsmState != LazarusFsmState.CALIBRATING &&
            !state.isSpeaking
        val undoHold = eyesClosedUndoDetector.update(gaze, enabled = eyesClosedUndoEnabled)
        if (undoHold.triggered) {
            val removedWord = state.sentenceWords.lastOrNull()
            onEvent(LazarusEvent.UndoRequested)
            if (removedWord != null) {
                showUndoFeedback("Removed '$removedWord'")
                onUndoFeedbackTick()
            }
        }

        when (state.fsmState) {
            LazarusFsmState.CALIBRATING -> {
                if (!autoCalibration) return
                val progress = gazeSelector.feedCalibrationFrame(gaze)
                gazeLogger.observeDiagnostic(
                    mode = "CALIB_${gazeSelector.currentCalibrationStep.name}",
                    raw = gaze,
                    fused = gazeSelector.lastFusedSignal(),
                    state = null,
                    profile = gazeSelector.getCalibrationProfile(),
                )
                if (progress >= 1f) {
                    gazeSelector.lastCalibrationDiagnostics?.let { gazeLogger.logCalibration(it) }
                    finishCalibration(valid = gazeSelector.lastCalibrationValid)
                } else {
                    mutate {
                        it.copy(
                            calibrationStep = gazeSelector.currentCalibrationStep,
                            calibrationProgress = progress,
                        )
                    }
                }
            }

            LazarusFsmState.LISTENING_LIPS -> {
                val chipEnabled = state.mode == LazarusMode.WORD_MODE &&
                    state.sentenceWords.isNotEmpty() && !state.isSpeaking
                val chip = gazeSelector.processSpeakChipFrame(gaze, chipEnabled)
                if (!chipEnabled) {
                    _speakChipGazeProgress.value = 0f
                } else if (chip.confirmedZone == GazeZone.DOWN_SPEAK) {
                    _speakChipGazeProgress.value = 0f
                    onEvent(LazarusEvent.SpeakRequested)
                } else {
                    _speakChipGazeProgress.value = chip.dwellProgress.coerceIn(0f, 1f)
                }
            }

            LazarusFsmState.GAZE_CONFIRMING -> {
                _speakChipGazeProgress.value = 0f
                if (state.mode != LazarusMode.WORD_MODE) return
                val g = gazeSelector.processFrame(gaze, selectionActive = true)
                mutate { it.copy(gazeState = g) }
                val logged = loggedGazeState(g)
                gazeLogger.observe(logged, frame.timestampMs)
                gazeLogger.observeDiagnostic(
                    mode = "WORD",
                    raw = gaze,
                    fused = gazeSelector.lastFusedSignal(),
                    state = logged,
                    profile = gazeSelector.getCalibrationProfile(),
                )
                when (g.confirmedZone) {
                    GazeZone.CENTER -> confirmByGaze(0)
                    GazeZone.LEFT -> confirmByGaze(1)
                    GazeZone.RIGHT -> confirmByGaze(2)
                    GazeZone.UP_RETRY -> onEvent(LazarusEvent.RetryRequested)
                    GazeZone.DOWN_SPEAK, GazeZone.NONE, null -> Unit
                }
            }

            else -> {
                // Gaze selection is disabled in every other state (mutual exclusion).
                _speakChipGazeProgress.value = 0f
                gazeSelector.processFrame(gaze, selectionActive = false)
            }
        }
    }

    private fun confirmByGaze(index: Int) {
        if (index < state.top3Candidates.size) {
            onEvent(LazarusEvent.CardConfirmed(index, viaTouch = false))
        } else {
            // Picked an empty card slot: ignore and require a fresh dwell.
            gazeSelector.resetDwell()
        }
    }

    // =================================================================== events

    fun onEvent(event: LazarusEvent): Unit = synchronized(lock) {
        when (event) {
            LazarusEvent.StartCalibration -> startCalibration()
            is LazarusEvent.CalibrationCompleted -> {
                gazeSelector.setCalibration(event.profile)
                finishCalibration(valid = CalibrationProfileStore.isValid(event.profile))
            }
            LazarusEvent.VadSpeechStarted -> {
                if (state.fsmState == LazarusFsmState.LISTENING_LIPS && state.mode == LazarusMode.WORD_MODE) {
                    cancelNotSure()
                    _speakChipGazeProgress.value = 0f
                    mutate { it.copy(fsmState = LazarusFsmState.CAPTURING_WORD, notSureReason = null) }
                }
            }
            is LazarusEvent.ClipCaptured -> onClipCaptured(event.clip)
            is LazarusEvent.PredictionReady -> onPrediction(event.result)
            is LazarusEvent.CardConfirmed -> confirmCard(event.candidateIndex)
            LazarusEvent.RetryRequested -> retry()
            LazarusEvent.UndoRequested -> undo()
            LazarusEvent.SpeakRequested -> speakSentence()
            LazarusEvent.SpeechFinished -> speechFinished()
            is LazarusEvent.EmergencyPhraseSelected -> speakEmergency(event.phraseId, event.spokenText)
            is LazarusEvent.LocaleChanged -> mutate { it.copy(locale = event.locale) }
            is LazarusEvent.ModeChanged -> changeMode(event.mode)
            is LazarusEvent.UsbConnectionChanged -> mutate { it.copy(usbConnected = event.connected) }
            is LazarusEvent.AdvancedResultReceived -> mutate {
                it.copy(
                    advancedReviewWords = event.result.words,
                    advancedReviewIndex = if (event.result.words.isEmpty()) -1 else 0,
                )
            }
        }
    }

    /** Skip gaze calibration and use [GazeSelectorImpl.DEFAULT_PROFILE]. */
    fun skipCalibration(): Unit = synchronized(lock) {
        gazeSelector.setCalibration(GazeSelectorImpl.DEFAULT_PROFILE)
        finishCalibration(valid = false)
        _isGazeCalibrated.value = false
    }

    /** Dismisses the "not sure" banner (e.g. on tap) without waiting for the auto-clear timer. */
    fun dismissNotSure(): Unit = synchronized(lock) {
        cancelNotSure()
        if (state.notSureReason != null) mutate { it.copy(notSureReason = null) }
    }

    /** Returns quietly to LISTENING_LIPS when an active V-VAD capture is discarded without a clip. */
    fun onVadCaptureDiscarded(): Unit = synchronized(lock) {
        if (state.fsmState == LazarusFsmState.CAPTURING_WORD && state.mode == LazarusMode.WORD_MODE) {
            mutate { it.copy(fsmState = LazarusFsmState.LISTENING_LIPS) }
        }
    }

    private fun startCalibration() {
        gazeSelector.startCalibration()
        eyesClosedUndoDetector.reset()
        cancelUndoFeedback()
        resetGazeTelemetry()
        dropCandidates()
        _speakChipGazeProgress.value = 0f
        mutate {
            it.copy(
                fsmState = LazarusFsmState.CALIBRATING,
                calibrationStep = CalibrationStep.CENTER,
                calibrationProgress = 0f,
                gazeState = idleGazeState(false),
            )
        }
    }

    /**
     * @param valid true if a usable calibration was applied: persists it and marks the gaze calibrated.
     * A rejected calibration keeps the previous profile and the previous calibrated flag.
     */
    private fun finishCalibration(valid: Boolean) {
        gazeSelector.resetDwell()
        if (valid) {
            _isGazeCalibrated.value = true
            try {
                calibrationStore?.save(userId, gazeSelector.getCalibrationProfile())
            } catch (e: Exception) {
                // Persistence is best-effort (IO error / invalid profile); calibration still applies.
            }
        }
        mutate {
            it.copy(
                fsmState = LazarusFsmState.LISTENING_LIPS,
                calibrationStep = CalibrationStep.COMPLETE,
                calibrationProgress = 1f,
                gazeState = idleGazeState(false),
            )
        }
    }

    // =================================================================== capture & inference

    fun onClipCaptured(clip: CapturedClip): Unit = synchronized(lock) {
        val s = state
        // Mutual exclusion: clips are only accepted while lip V-VAD is enabled in Word Mode.
        if (s.mode != LazarusMode.WORD_MODE || !s.fsmState.isLipVadEnabled ||
            s.fsmState == LazarusFsmState.ADV_CAPTURING
        ) return
        cancelNotSure()
        _speakChipGazeProgress.value = 0f
        val generation = ++inferenceGeneration
        val prevWords = s.sentenceWords
        mutate { it.copy(fsmState = LazarusFsmState.INFERRING, notSureReason = null, top3Candidates = emptyList()) }
        scope.launch {
            val result = try {
                vsrEngine.predict(clip, prevWords)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            synchronized(lock) {
                if (generation == inferenceGeneration) {
                    // Engine failure: show NOT_SURE but record no latency (nothing was measured).
                    if (result != null) {
                        onPrediction(result)
                    } else {
                        onPrediction(
                            VsrPredictionResult.NotSure(reason = "ENGINE_ERROR", maxSimilarity = 0f, latencyMs = 0L),
                            recordLatency = false,
                        )
                    }
                }
            }
        }
    }

    private fun onPrediction(result: VsrPredictionResult, recordLatency: Boolean = true) {
        if (state.fsmState != LazarusFsmState.INFERRING) return
        inferenceGeneration++
        if (recordLatency) {
            _lastPredictionLatencyMs.value = when (result) {
                is VsrPredictionResult.Candidates -> result.latencyMs
                is VsrPredictionResult.NotSure -> result.latencyMs
            }
        }
        when (result) {
            is VsrPredictionResult.Candidates -> {
                val top3 = result.top3.take(3)
                if (top3.isEmpty()) {
                    _lastPredictionAnalytics.value = LastPredictionAnalytics(
                        top3 = emptyList(),
                        gateDecision = "REJECTED · NO_CANDIDATES",
                        accepted = false,
                        maxSimilarity = null,
                        latencyMs = if (recordLatency) result.latencyMs else null,
                        timestampMs = System.currentTimeMillis(),
                    )
                    showNotSure("NO_CANDIDATES")
                    return
                }
                _lastPredictionAnalytics.value = LastPredictionAnalytics(
                    top3 = top3,
                    gateDecision = "ACCEPTED",
                    accepted = true,
                    maxSimilarity = top3.firstOrNull()?.visualSimilarity,
                    latencyMs = if (recordLatency) result.latencyMs else null,
                    timestampMs = System.currentTimeMillis(),
                )
                pendingPrediction = result
                // Centre Re-Arm Rule: fresh dwell on every entry into GAZE_CONFIRMING.
                gazeSelector.resetDwell()
                resetGazeTelemetry()
                _speakChipGazeProgress.value = 0f
                mutate {
                    it.copy(
                        fsmState = LazarusFsmState.GAZE_CONFIRMING,
                        top3Candidates = top3,
                        notSureReason = null,
                        gazeState = idleGazeState(false),
                    )
                }
            }
            is VsrPredictionResult.NotSure -> {
                _lastPredictionAnalytics.value = LastPredictionAnalytics(
                    top3 = emptyList(),
                    gateDecision = "REJECTED · ${result.reason}",
                    accepted = false,
                    // Engine-failure fallbacks measured nothing: never surface their placeholder values.
                    maxSimilarity = if (recordLatency) result.maxSimilarity else null,
                    latencyMs = if (recordLatency) result.latencyMs else null,
                    timestampMs = System.currentTimeMillis(),
                )
                showNotSure(result.reason)
            }
        }
    }

    /** OOV safety: show the reason briefly, add nothing, speak nothing, keep listening. */
    private fun showNotSure(reason: String) {
        dropCandidates()
        mutate { it.copy(fsmState = LazarusFsmState.LISTENING_LIPS, notSureReason = reason) }
        cancelNotSure()
        notSureJob = scope.launch {
            delay(notSureDisplayMs)
            synchronized(lock) {
                if (state.notSureReason == reason) mutate { it.copy(notSureReason = null) }
            }
        }
    }

    private fun cancelNotSure() {
        notSureJob?.cancel()
        notSureJob = null
    }

    private fun showUndoFeedback(message: String) {
        _undoFeedbackMessage.value = message
        undoFeedbackJob?.cancel()
        undoFeedbackJob = scope.launch {
            delay(undoFeedbackDisplayMs)
            synchronized(lock) {
                if (_undoFeedbackMessage.value == message) {
                    _undoFeedbackMessage.value = null
                }
            }
        }
    }

    private fun cancelUndoFeedback() {
        undoFeedbackJob?.cancel()
        undoFeedbackJob = null
        _undoFeedbackMessage.value = null
    }

    // =================================================================== confirmation

    private fun confirmCard(index: Int) {
        val s = state
        if (s.fsmState != LazarusFsmState.GAZE_CONFIRMING) return
        val candidate = s.top3Candidates.getOrNull(index) ?: return
        val prediction = pendingPrediction ?: return
        val prevWords = s.sentenceWords
        pendingPrediction = null
        gazeSelector.resetDwell()
        mutate {
            it.copy(
                fsmState = LazarusFsmState.LISTENING_LIPS,
                sentenceWords = prevWords + candidate.text,
                canUndo = true,
                top3Candidates = emptyList(),
                gazeState = idleGazeState(false),
            )
        }
        // NO ACCIDENTAL SPEECH: confirming a card never calls onSpeak.
        enqueueEngineOpLocked {
            val txId = runCatchingEngine {
                vsrEngine.commitConfirmation(
                    userId = userId,
                    confirmedWordId = candidate.wordId,
                    prevWords = prevWords,
                    clipEmbedding = prediction.clipEmbedding,
                    clipArticulatory = prediction.clipArticulatory,
                    wasTop1 = index == 0,
                )
            }
            if (txId != null) {
                synchronized(lock) { undoableConfirmations++ }
            }
            refreshLearningStatsLocked()
        }
    }

    private fun retry() {
        val fsm = state.fsmState
        if (fsm != LazarusFsmState.GAZE_CONFIRMING && fsm != LazarusFsmState.INFERRING) return
        inferenceGeneration++
        dropCandidates()
        mutate { it.copy(fsmState = LazarusFsmState.LISTENING_LIPS) }
    }

    private fun undo() {
        val s = state
        if (s.sentenceWords.isEmpty() || s.fsmState == LazarusFsmState.CALIBRATING) return
        val remaining = s.sentenceWords.dropLast(1)
        mutate { it.copy(sentenceWords = remaining, canUndo = remaining.isNotEmpty()) }
        if (remaining.isEmpty()) _speakChipGazeProgress.value = 0f
        enqueueEngineOpLocked {
            val shouldUndo = synchronized(lock) { undoableConfirmations > 0 }
            if (shouldUndo) {
                val undone = runCatchingEngine { vsrEngine.undoLastConfirmation(userId) } == true
                if (undone) {
                    synchronized(lock) { if (undoableConfirmations > 0) undoableConfirmations-- }
                }
            }
            refreshLearningStatsLocked()
        }
    }

    /** Clears the built sentence (does not un-learn already confirmed words). */
    fun clearSentence(): Unit = synchronized(lock) {
        _speakChipGazeProgress.value = 0f
        eyesClosedUndoDetector.reset()
        cancelUndoFeedback()
        mutate { it.copy(sentenceWords = emptyList(), canUndo = false) }
    }

    private fun dropCandidates() {
        pendingPrediction = null
        resetGazeTelemetry()
        gazeSelector.resetDwell()
        mutate { it.copy(top3Candidates = emptyList(), gazeState = idleGazeState(false)) }
    }

    private fun enqueueEngineOpLocked(operation: suspend () -> Unit) {
        pendingEngineOps.addLast(operation)
        if (engineQueueJob == null || engineQueueJob?.isActive != true) {
            engineQueueJob = scope.launch { drainEngineOps() }
        }
    }

    private suspend fun drainEngineOps() {
        while (true) {
            val next = synchronized(lock) {
                if (pendingEngineOps.isEmpty()) {
                    engineQueueJob = null
                    return
                }
                pendingEngineOps.removeFirst()
            }
            next()
        }
    }

    private suspend fun refreshLearningStatsLocked() {
        val stats = runCatchingEngine { vsrEngine.getLearningStats(userId) } ?: return
        synchronized(lock) { mutate { it.copy(learningStats = stats) } }
    }

    private suspend fun <T> runCatchingEngine(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    // =================================================================== speech

    private fun speakSentence() {
        val s = state
        if (s.sentenceWords.isEmpty() || s.isSpeaking) return
        if (s.mode != LazarusMode.WORD_MODE || s.fsmState == LazarusFsmState.CALIBRATING) return
        val text = VocabRepository.formatSentenceForLocale(s.sentenceWords, s.locale)
        if (text.isBlank()) return
        // Explicit Speak abandons any in-flight capture/candidates without learning.
        inferenceGeneration++
        dropCandidates()
        _speakChipGazeProgress.value = 0f
        mutate { it.copy(fsmState = LazarusFsmState.SPEAKING, isSpeaking = true) }
        invokeSpeak(text, s.locale, null)
    }

    private fun speakEmergency(phraseId: String, spokenText: String) {
        if (spokenText.isBlank()) return
        // Explicit single tap/dwell (locked): speak immediately regardless of Word Mode state.
        mutate { it.copy(isSpeaking = true) }
        invokeSpeak(spokenText, state.locale, phraseId)
    }

    private fun invokeSpeak(text: String, locale: SupportedLocale, phraseId: String?) {
        speakingJob?.cancel()
        speakingJob = scope.launch {
            // Fail-safe in case the host never reports SpeechFinished.
            delay(speakingTimeoutMs)
            synchronized(lock) { if (state.isSpeaking) speechFinished() }
        }
        try {
            onSpeak(text, locale, phraseId)
        } catch (e: Exception) {
            speechFinished()
        }
    }

    private fun speechFinished() {
        speakingJob?.cancel()
        speakingJob = null
        mutate {
            it.copy(
                isSpeaking = false,
                fsmState = if (it.fsmState == LazarusFsmState.SPEAKING) LazarusFsmState.LISTENING_LIPS else it.fsmState,
            )
        }
    }

    // =================================================================== mode / engine

    private fun changeMode(mode: LazarusMode) {
        if (state.mode == mode) return
        // Leaving Word Mode abandons any capture / candidates (never learns, never speaks).
        if (state.mode == LazarusMode.WORD_MODE) {
            val fsm = state.fsmState
            if (fsm == LazarusFsmState.CAPTURING_WORD || fsm == LazarusFsmState.INFERRING ||
                fsm == LazarusFsmState.GAZE_CONFIRMING
            ) {
                inferenceGeneration++
                dropCandidates()
                mutate { it.copy(fsmState = LazarusFsmState.LISTENING_LIPS) }
            }
        }
        _speakChipGazeProgress.value = 0f
        eyesClosedUndoDetector.reset()
        cancelUndoFeedback()
        mutate { it.copy(mode = mode) }
    }

    fun updateEngineMode(mode: VsrEngineMode): Unit = synchronized(lock) {
        mutate { it.copy(engineMode = mode) }
        enqueueEngineOpLocked {
            runCatchingEngine { vsrEngine.initialize(mode, activeVocabIds) }
        }
    }

    private fun idleGazeState(centerArmed: Boolean) = GazeUiState(
        activeZone = GazeZone.NONE,
        dwellProgress = 0f,
        confirmedZone = null,
        doubleBlinkDetected = false,
        centerArmed = centerArmed,
    )

    companion object {
        const val NOT_SURE_DISPLAY_MS = 1400L
        const val UNDO_FEEDBACK_DISPLAY_MS = 2_000L
        const val SPEAKING_TIMEOUT_MS = 15_000L
    }
}

/**
 * Thin Android ViewModel wrapper around [LazarusStateController].
 * Pass [scope] for tests; otherwise a Main-dispatcher scope owned by this ViewModel is used.
 */
class LazarusViewModel(
    vsrEngine: WordVsrEngine,
    onSpeak: (text: String, locale: SupportedLocale, phraseId: String?) -> Unit,
    gazeSelector: GazeSelectorImpl = GazeSelectorImpl(),
    userId: String = "vivek",
    activeVocabIds: List<String> = emptyList(),
    scope: CoroutineScope? = null,
    calibrationStore: CalibrationProfileStore? = null,
    gazeLogger: GazeTelemetryLogger = GazeTelemetryLogger(),
) : ViewModel() {
    private val ownedScope: CoroutineScope? =
        if (scope == null) CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) else null

    val controller = LazarusStateController(
        vsrEngine = vsrEngine,
        gazeSelector = gazeSelector,
        onSpeak = onSpeak,
        scope = scope ?: ownedScope!!,
        userId = userId,
        activeVocabIds = activeVocabIds,
        calibrationStore = calibrationStore,
        gazeLogger = gazeLogger,
    )

    val uiState: StateFlow<LazarusUiState> get() = controller.uiState
    val speakChipGazeProgress: StateFlow<Float> get() = controller.speakChipGazeProgress
    val undoFeedbackMessage: StateFlow<String?> get() = controller.undoFeedbackMessage
    val lastPredictionLatencyMs: StateFlow<Long?> get() = controller.lastPredictionLatencyMs
    val isGazeCalibrated: StateFlow<Boolean> get() = controller.isGazeCalibrated
    val lastPredictionAnalytics: StateFlow<LastPredictionAnalytics> get() = controller.lastPredictionAnalytics

    fun onTelemetry(frame: FrameTelemetry) = controller.onTelemetry(frame)
    fun onEvent(event: LazarusEvent) = controller.onEvent(event)
    fun onClipCaptured(clip: CapturedClip) = controller.onClipCaptured(clip)
    fun clearSentence() = controller.clearSentence()
    fun skipCalibration() = controller.skipCalibration()
    fun dismissNotSure() = controller.dismissNotSure()
    fun updateEngineMode(mode: VsrEngineMode) = controller.updateEngineMode(mode)

    override fun onCleared() {
        ownedScope?.cancel()
        super.onCleared()
    }

    companion object {
        fun factory(
            vsrEngine: WordVsrEngine,
            onSpeak: (text: String, locale: SupportedLocale, phraseId: String?) -> Unit,
            userId: String = "vivek",
            activeVocabIds: List<String> = emptyList(),
            calibrationStore: CalibrationProfileStore? = null,
            gazeLogger: GazeTelemetryLogger = GazeTelemetryLogger(),
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                LazarusViewModel(
                    vsrEngine, onSpeak,
                    userId = userId,
                    activeVocabIds = activeVocabIds,
                    calibrationStore = calibrationStore,
                    gazeLogger = gazeLogger,
                ) as T
        }
    }
}
