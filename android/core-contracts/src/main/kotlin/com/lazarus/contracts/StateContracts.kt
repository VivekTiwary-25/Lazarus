// Approved by Vivek on Dec 11, 2026:
// - Top-1 in Centre card (index 0), Top-2 Left (index 1), Top-3 Right (index 2), Look Up = Retry.
// - Emergency phrase card speaks on single tap/dwell; red SOS bar opens Emergency menu.
// - Word Mode speaks ONLY on explicit Speak tap or hands-free gaze Speak chip (never auto-speaks).
// - Visual embeddings are 768-D (snv1x_dsmstcn3x).
package com.lazarus.contracts

/**
 * Top-level operating mode of the Lazarus app.
 */
enum class LazarusMode {
    EMERGENCY_MENU,
    WORD_MODE,
    ADVANCED_USB_MODE,
    RECORDER_MODE
}

/**
 * Mutually exclusive finite state machine states (Doc 01 §5 + Doc 05 §4 + Agent D).
 *
 * Critical safety invariant:
 * - Lip V-VAD is active ONLY when [isLipVadEnabled] is true.
 * - Eye-gaze confirmation is active ONLY when [isGazeConfirmationEnabled] is true.
 * These two sets are strictly disjoint to prevent accidental gaze picks while mouthing
 * and mouthing noise while gazing.
 */
enum class LazarusFsmState {
    CALIBRATING,
    LISTENING_LIPS,
    CAPTURING_WORD,
    INFERRING,
    GAZE_CONFIRMING,
    SPEAKING,
    ADV_CAPTURING,
    ADV_REVIEW;

    val isLipVadEnabled: Boolean
        get() = this == LISTENING_LIPS || this == CAPTURING_WORD || this == ADV_CAPTURING

    val isGazeConfirmationEnabled: Boolean
        get() = this == GAZE_CONFIRMING || this == ADV_REVIEW
}

/**
 * Step within the 5-second startup / on-demand gaze calibration flow (Doc 01 §5).
 */
enum class CalibrationStep {
    CENTER,
    LEFT,
    RIGHT,
    COMPLETE
}

/**
 * Supported offline Android TextToSpeech locales (Doc 01 §4, Doc 05 §3).
 */
enum class SupportedLocale(val bcp47Tag: String) {
    EN_IN("en-IN"),
    HI_IN("hi-IN"),
    KN_IN("kn-IN")
}

/**
 * Per-word decode item returned by the Laptop Advanced Mode server (Doc 05 §4).
 */
data class AdvancedSentenceWord(
    val text: String,
    val confidence: Float,
    val uncertain: Boolean,
    val alternatives: List<String>
)

/**
 * Sentence decode payload returned by `ws://127.0.0.1:8765/vsr` (Doc 05 §4).
 */
data class AdvancedSentenceResult(
    val sessionId: String,
    val latencyMs: Long,
    val words: List<AdvancedSentenceWord>
)

/**
 * Single immutable UI & FSM snapshot observed by Jetpack Compose screens (`:app`).
 *
 * Card placement rule (Doc 01 §5 & Agent D):
 * - [top3Candidates].getOrNull(0) -> CENTRE card (Top-1 guess, lowest eye effort)
 * - [top3Candidates].getOrNull(1) -> LEFT card (Top-2 guess)
 * - [top3Candidates].getOrNull(2) -> RIGHT card (Top-3 guess)
 */
data class LazarusUiState(
    val mode: LazarusMode = LazarusMode.WORD_MODE,
    val fsmState: LazarusFsmState = LazarusFsmState.CALIBRATING,
    val engineMode: VsrEngineMode = VsrEngineMode.RULES_SAFE_ARTICULATORY_ONLY,
    val locale: SupportedLocale = SupportedLocale.EN_IN,
    val usbConnected: Boolean = false,
    val calibrationStep: CalibrationStep = CalibrationStep.CENTER,
    val calibrationProgress: Float = 0f,
    val faceDetected: Boolean = false,
    val lipsTracked: Boolean = false,
    val eyesTracked: Boolean = false,
    val top3Candidates: List<WordCandidate> = emptyList(),
    val notSureReason: String? = null,
    val gazeState: GazeUiState = GazeUiState(
        activeZone = GazeZone.NONE,
        dwellProgress = 0f,
        confirmedZone = null,
        doubleBlinkDetected = false
    ),
    val sentenceWords: List<String> = emptyList(),
    val canUndo: Boolean = false,
    val learningStats: LearningMeterStats = LearningMeterStats(
        totalConfirmedWords = 0,
        rollingTop1History = emptyList()
    ),
    val advancedReviewWords: List<AdvancedSentenceWord> = emptyList(),
    val advancedReviewIndex: Int = -1,
    val isSpeaking: Boolean = false
)

/**
 * Explicit events processed by the Lazarus state machine (`LazarusViewModel`).
 * Speech may ONLY be triggered after explicit confirmation (`SpeakRequested` or
 * `EmergencyPhraseSelected`), never automatically from raw VSR output.
 */
sealed interface LazarusEvent {
    data object StartCalibration : LazarusEvent
    data class CalibrationCompleted(val profile: GazeCalibrationProfile) : LazarusEvent
    data object VadSpeechStarted : LazarusEvent
    data class ClipCaptured(val clip: CapturedClip) : LazarusEvent
    data class PredictionReady(val result: VsrPredictionResult) : LazarusEvent
    data class CardConfirmed(val candidateIndex: Int, val viaTouch: Boolean = false) : LazarusEvent
    data object RetryRequested : LazarusEvent
    data object UndoRequested : LazarusEvent
    data object SpeakRequested : LazarusEvent
    data object SpeechFinished : LazarusEvent
    data class EmergencyPhraseSelected(val phraseId: String, val spokenText: String) : LazarusEvent
    data class LocaleChanged(val locale: SupportedLocale) : LazarusEvent
    data class ModeChanged(val mode: LazarusMode) : LazarusEvent
    data class UsbConnectionChanged(val connected: Boolean) : LazarusEvent
    data class AdvancedResultReceived(val result: AdvancedSentenceResult) : LazarusEvent
}
