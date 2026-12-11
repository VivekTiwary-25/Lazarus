# 05 — Component Boundaries, Interface Contracts & Repository Blueprint

This document is the **canonical integration contract**. All 4 tracks and AI coding agents MUST implement these exact package names, interfaces, tensor shapes, Room schemas, and WebSocket message formats so parallel tracks merge cleanly with zero glue-code rewrites.

---

## 1. Monorepo Directory Structure & Strict Ownership

```text
lazarus/
├── android/                                   # Gradle Android Project (Kotlin, Compose, minSdk=26)
│   ├── settings.gradle.kts                    # Modules: :app, :core-contracts, :core-vision, :core-gaze, :core-vsr, :core-lm, :core-usb
│   ├── core-contracts/                        # [LOCKED — Shared DTOs & Interfaces, edited ONLY by Team Lead]
│   │   └── src/main/kotlin/com/lazarus/contracts/
│   │       ├── VisionContracts.kt
│   │       ├── VsrContracts.kt
│   │       ├── GazeContracts.kt
│   │       └── StateContracts.kt
│   ├── core-vision/                           # [TRACK A] CameraX + MediaPipe FaceLandmarker + Mouth ROI + 128-D Articulatory + V-VAD
│   ├── core-gaze/                             # [TRACK A] 5s L/C/R Calibration + Iris/Blendshape Fusion + Dwell State Machine + Blink Gate
│   ├── core-vsr/                              # [TRACK C] ONNX Engine A + DTW Engine B + Personal Prototype/kNN + OOV Gate + Room DB
│   ├── core-lm/                               # [TRACK C] On-device Trigram LM + ICU seed corpus + Online count updates
│   ├── core-usb/                              # [TRACK D] OkHttp WebSocket client over `adb reverse tcp:8765`
│   └── app/                                   # [TRACK D] Jetpack Compose UI, LazarusViewModel/FSM, Offline TTS, Phrase Menu, Recorder UI
├── ml-python/                                 # [TRACK B] Model download, ONNX export, INT8 quantization, parity test, Day-1 eval harness
│   ├── export_snv1x_onnx.py
│   ├── train_scratch_1dtcn.py                 # Optional Tier B2 rules-safe model trained from scratch on team recordings
│   ├── verify_parity.py                       # Asserts Python vs Android tensor/embedding parity (<0.02 diff)
│   ├── eval_suite.py                          # Day-1 Go/No-Go evaluator (Top-1, Top-3, OOV FAR, confusion matrix)
│   └── assets/icu_vocab_v1.json               # Canonical vocab & EN/HI/KN translations (copied to android/app/src/main/assets/)
└── laptop-server/                             # [TRACK B] Advanced Mode (Stretch) FastAPI WebSocket server
    ├── server.py                              # ws://127.0.0.1:8765/vsr
    ├── auto_avsr_onnx.py                      # Loads eschmechel/auto-avsr-lrs3-vsr-int8-onnx
    ├── ctc_trie_decoder.py                    # Prefix-Trie Vocabulary-Constrained CTC Beam Search + per-word confidence
    └── requirements.txt
```

**Zero-Conflict Rule:** No agent may edit files outside its assigned module. If a shared contract change is needed, update `core-contracts/` via a single 5-minute team sync.

---

## 2. Canonical Kotlin Interface Contracts (`:core-contracts`)

### A. Vision & Frame Packet (`VisionContracts.kt` — Track A produces, Tracks C & D consume)

```kotlin
package com.lazarus.contracts

data class FrameTelemetry(
    val timestampMs: Long,
    val faceDetected: Boolean,
    val lipsTracked: Boolean,
    val eyesTracked: Boolean,
    val faceBoxNorm: FloatArray,           // [left, top, right, bottom] in [0,1]
    val nineNeutralDotsNorm: FloatArray,   // 9x2 = 18 floats for non-creepy UI overlay (Hero spec)
    val lipMotionEnergy: Float,            // scalar >= 0 for V-VAD
    val mouthCrop96Gray: ByteArray?,       // 96*96 = 9216 uint8 bytes (aligned, upright, un-mirrored)
    val articulatory128: FloatArray?,      // 128-D L2-normalized feature vector (Engine B)
    val gazeRawSignal: GazeRawFrame?
)

data class GazeRawFrame(
    val timestampMs: Long,
    val irisHorizontalRatio: Float,        // [-1.0 = far left, 0.0 = center, +1.0 = far right]
    val lookLeftBlendshape: Float,         // mean(eyeLookOutLeft, eyeLookInRight)
    val lookRightBlendshape: Float,        // mean(eyeLookInLeft, eyeLookOutRight)
    val lookUpBlendshape: Float,           // mean(eyeLookUpLeft, eyeLookUpRight)
    val blinkLeft: Float,                  // eyeBlinkLeft [0,1]
    val blinkRight: Float,                 // eyeBlinkRight [0,1]
    val headYawDeg: Float                  // from facialTransformationMatrixes
)

data class CapturedClip(
    val clipId: String,
    val startMs: Long,
    val endMs: Long,
    val mouthCrops96: List<ByteArray>,     // N frames (12..45), each 9216 bytes
    val articulatorySeq: List<FloatArray>, // N frames, each 128 floats
    val peakMotionEnergy: Float
)
```

### B. Gaze Selector Contract (`GazeContracts.kt` — Track A implements, Track D consumes)

```kotlin
package com.lazarus.contracts

enum class GazeZone { LEFT, CENTER, RIGHT, UP_RETRY, NONE }

data class GazeCalibrationProfile(
    val centerBaseline: Float,
    val leftThreshold: Float,
    val rightThreshold: Float,
    val upThreshold: Float = 0.52f,
    val dwellDurationMs: Long = 750L
)

data class GazeUiState(
    val activeZone: GazeZone,
    val dwellProgress: Float,              // 0.0f .. 1.0f (drives circular dwell ring on card)
    val confirmedZone: GazeZone?,          // non-null for 1 tick when dwell completes
    val doubleBlinkDetected: Boolean       // Stretch: 2 blinks within 500ms (Advanced Mode)
)

interface GazeSelector {
    fun startCalibration()
    fun feedCalibrationFrame(frame: GazeRawFrame): Float // returns progress 0..1
    fun setCalibration(profile: GazeCalibrationProfile)
    fun processFrame(frame: GazeRawFrame, selectionActive: Boolean): GazeUiState
    fun resetDwell()
}
```

### C. VSR, Personal Classifier & LM Contracts (`VsrContracts.kt` — Track C implements, Track D consumes)

```kotlin
package com.lazarus.contracts

enum class VsrEngineMode {
    HYBRID_PRETRAINED_PLUS_ARTICULATORY,   // Engine A + Engine B late fusion (default if pretrained allowed)
    PRETRAINED_ONLY,                       // Engine A only
    RULES_SAFE_ARTICULATORY_ONLY           // Engine B only (zero pretrained VSR weights)
}

data class WordCandidate(
    val wordId: String,
    val text: String,
    val score: Float,                      // fused visual + LM score
    val visualSimilarity: Float,           // raw cosine/DTW similarity before LM
    val lmLogProb: Float
)

sealed class VsrPredictionResult {
    data class Candidates(
        val top3: List<WordCandidate>,     // ordered: index 0 = Top-1, 1 = Top-2, 2 = Top-3
        val latencyMs: Long,
        val clipEmbedding: FloatArray?,    // 512-D (Engine A) for online learning
        val clipArticulatory: FloatArray   // flattened 30*128 (Engine B) for online learning
    ) : VsrPredictionResult()

    data class NotSure(
        val reason: String,                // "LOW_SIMILARITY" | "FLAT_MARGIN" | "TOO_SHORT"
        val maxSimilarity: Float,
        val latencyMs: Long
    ) : VsrPredictionResult()
}

interface WordVsrEngine {
    suspend fun initialize(mode: VsrEngineMode, activeVocabIds: List<String>)
    suspend fun predict(clip: CapturedClip, prevWords: List<String>): VsrPredictionResult
    suspend fun commitConfirmation(
        userId: String,
        confirmedWordId: String,
        prevWords: List<String>,
        clipEmbedding: FloatArray?,
        clipArticulatory: FloatArray,
        wasTop1: Boolean
    ): Long                                // returns transactionId for Undo
    suspend fun undoLastConfirmation(userId: String): Boolean
    suspend fun getLearningStats(userId: String): LearningMeterStats
}

data class LearningMeterStats(
    val totalConfirmedWords: Int,
    val rollingTop1History: List<Float>    // last 10 points for "Learning your lips" sparkline
)
```

---

## 3. Room SQLite Schema (`:core-vsr`, Database v1)

Four lightweight tables keep persistence simple, fast, and 100% offline:

1. **`user_profiles`**: `userId (PK)`, `displayName`, `calibrationJson`, `preferredLocale ("en-IN"|"hi-IN"|"kn-IN")`, `createdAtMs`.
2. **`user_exemplars`**: `id (PK auto)`, `userId (IDX)`, `wordId (IDX)`, `isSeed (Boolean)`, `embedding512 (ByteArray?)`, `articulatory30x128 (ByteArray)`, `createdAtMs`.
3. **`confirmation_log`**: `txId (PK auto)`, `userId`, `exemplarId (FK)`, `wordId`, `prevWord1`, `prevWord2`, `wasTop1 (Boolean)`, `createdAtMs`. *(Enables exact 1-step Undo and drives the "Learning Your Lips" sparkline!)*
4. **`ngram_counts`**: `userId`, `contextKey ("<BOS>" | "w1" | "w1|w2")`, `nextWordId`, `count (Int)` — composite PK `(userId, contextKey, nextWordId)`.

---

## 4. USB Advanced Mode Protocol (`adb reverse tcp:8765 tcp:8765`)

**Setup command on Laptop (Windows 11 / Linux / macOS):**
```bash
adb reverse tcp:8765 tcp:8765
uvicorn server:app --host 127.0.0.1 --port 8765
```

**WebSocket Endpoint:** `ws://127.0.0.1:8765/vsr`

1. **Start Sentence (Android → Laptop, JSON Text Frame):**
   ```json
   { "type": "START_SENTENCE", "session_id": "s_001", "fps": 25, "vocab_tier": "100" }
   ```
2. **Stream Mouth Crops (Android → Laptop, Binary Frames):**
   - Each WebSocket binary message = exact `9216` bytes (`96×96` uint8 grayscale mouth crop, row-major).
   - At 25 fps, bandwidth is **225 KB/s** (<1% of USB 2.0 capacity).
3. **End Sentence (Android → Laptop, JSON Text Frame):**
   ```json
   { "type": "END_SENTENCE", "session_id": "s_001", "frame_count": 72 }
   ```
4. **Decode Result (Laptop → Android, JSON Text Frame):**
   ```json
   {
     "type": "SENTENCE_RESULT",
     "session_id": "s_001",
     "latency_ms": 480,
     "words": [
       { "text": "i", "confidence": 0.94, "uncertain": false, "alternatives": ["i"] },
       { "text": "need", "confidence": 0.89, "uncertain": false, "alternatives": ["need"] },
       { "text": "blanket", "confidence": 0.54, "uncertain": true, "alternatives": ["blanket", "water", "pillow"] }
     ]
   }
   ```
   - Android enters `ADV_REVIEW`, highlights each word with `"uncertain": true` sequentially, places `alternatives[0..2]` on Centre/Left/Right cards for gaze selection, and speaks the confirmed sentence offline via Android TTS!
