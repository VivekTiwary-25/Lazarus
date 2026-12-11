# 01 — Definitive Technical Architecture & Technology Decisions

## 1. Locked Product Requirements (Non-Negotiable)

From `04_Final_Product_Spec.md`, `06_Decision_Log.md`, and the submitted HACK-Z 2026 Abstract:

- **Core Loop:** *Lips suggest → Eyes confirm → Phone learns → Phone speaks.*
- **Offline Android Core:** Zero wearable hardware, zero internet, camera frames never leave the phone in Core modes.
- **Modes:**
  1. **Emergency Phrase Menu (Core):** Large one-glance / one-word instant phrases (*"I'm in pain"*, *"I need water"*, *"Call the nurse"*, *"Help"*, plus 4 more ICU essentials).
  2. **Word Mode (Default Baseline):** Build arbitrary sentences from a curated ICU word box (start at **40 visually distinct Core words**, expand to **100 words** once Day-1 Go/No-Go holds). Show top-3 guesses per mouthed word; glance left/centre/right to confirm (tap backup); every pick updates personal lip model + n-gram next-word predictor; includes Undo; speaks finished sentence offline in English, Hindi, Kannada (and extensible locales).
  3. **Safety Rejection ("Not sure, try again"):** Never speak unconfirmed words; reject low-confidence / OOV mouthing rather than guessing.
  4. **Advanced Mode (Stretch — Laptop over USB):** Mouth a full sentence at natural speed; USB-connected GPU laptop runs vocabulary-constrained Auto-AVSR; app steps through uncertain words one by one so the user fixes them via left/centre/right glance (plus optional cancellable double-blink to speak).
- **Explicitly Cut:** Boom headset, jaw IMU (MPU6050/ESP32), EMG, contact mic, lidar, open-vocabulary dictation as a core promise, native on-phone sentence VSR as a core promise.

---

## 2. Challenged Archive Assumptions & Architectural Upgrades

| # | Archive Assumption | Independent Ground-Truth Finding | Adopted Engineering Decision |
|---|---|---|---|
| 1 | Pick word-box words from LRW's 500-word classifier list | LRW only contains 500 BBC News words of **5–10 characters** (Chung & Zisserman 2016). Essential ICU words (`I`, `need`, `pain`, `help`, `yes`, `no`, `hot`, `cold`) are **absent** from LRW. | **Use pretrained VSR strictly as a frozen 512-D embedding backbone** (strip 500-class head) + **on-device Cosine Prototype & Exemplar kNN personal classifier**. Supports *any* custom word box and <0.1 ms online learning/undo. |
| 2 | Stream phone camera to laptop via `scrcpy --video-source=camera` (Android 12+) | `scrcpy`'s `--v4l2-sink` virtual webcam is **Linux-only** (`Genymobile/scrcpy`). Team laptops run Windows 11, and `scrcpy` locks the camera so the Android app cannot run MediaPipe or UI simultaneously. | **Replace `scrcpy` with `adb reverse tcp:8765 tcp:8765` + WebSocket binary stream** from the Lazarus Android app sending pre-aligned `96×96` uint8 mouth crops (~225 KB/s at 25 fps). Works on Windows/macOS/Linux and Android 8+; Android keeps camera & gaze control. |
| 3 | Run full PyTorch + ESPnet Auto-AVSR on laptop; ONNX quantization is a risky side experiment | `eschmechel/auto-avsr-lrs3-vsr-int8-onnx` (Oct 2026) already ships an **opset-17, standard-ops INT8 ONNX** export of `LRS3_V_WER19.1` outputting `[T, 5049]` CTC log-probs. | **Adopt INT8 ONNX Auto-AVSR via ONNX Runtime** on the laptop server + **Prefix-Trie Vocabulary-Constrained CTC Beam Search** (6.24 ms in Python). Eliminates ESPnet dependency hell and yields per-word CTC confidence + top-3 alternatives natively. |
| 4 | Gaze via raw iris position; rules-safe fallback via raw 2D landmark DTW | MediaPipe `face_landmarker.task` (3.76 MB FP16) outputs **478 3D landmarks + 52 ARKit blendshapes + head-pose matrix** in a single pass. Raw 2D landmarks degrade under head scale/tilt. | **Upgrade Gaze:** fuse iris ratio + `eyeLookIn/Out` blendshapes + head-yaw compensation + `eyeBlink` dwell-freeze. **Upgrade Rules-Safe Engine:** Procrustes-normalized lip contour + 18 mouth/jaw blendshapes + $\Delta$ velocities (128-D) with **Coarse-to-Fine Sakoe-Chiba DTW** (13.87 ms for 100 words). |
| 5 | Separate fallback codebase if pretrained models are banned | Building two separate apps risks integration failure in 12 hours. | **Unified Dual-Engine Strategy Pattern** behind `LipFeatureExtractor` & `WordClassifier` interfaces: Engine A (Pretrained ONNX Visual Embedding + Articulatory Late Fusion) and Engine B (Zero-Pretrained-VSR 128-D Articulatory DTW / Scratch 1D-TCN) are hot-swappable via a single config flag. |

---

## 3. High-Level System Architecture

```text
+================================================================================+
|                        ANDROID DEVICE (100% OFFLINE CORE)                      |
|                                                                                |
|  [CameraX Front Camera: 640x480 @ 25-30fps, YUV_420_888 -> upright Bitmap]     |
|                                      |                                         |
|                                      v                                         |
|  [MediaPipe Face Landmarker (tasks-vision, GPU delegate, LIVE_STREAM mode)]    |
|    Outputs per frame: 478 3D landmarks + 52 Blendshapes + Transform Matrix     |
|           |                                             |                      |
|           +----------------------+----------------------+                      |
|           v                      v                      v                      |
|  [Mouth ROI & VAD Gate]  [Articulatory Extractor]  [Gaze & Blink Engine]       |
|   - Affine warp 96->88    - 20 Procrustes lip pts   - Iris H-ratio + yaw comp  |
|   - Motion energy VAD     - 18 mouth blendshapes    - eyeLookIn/Out fusion     |
|   - Ring buffer (29-45f)  - 6 MAR/area + 64 delta   - Blink freeze (>0.5)      |
|           |                      |                  - 5s L/C/R calibration     |
|           v                      v                  - Dwell ring (750ms)       |
|  +----------------------------------------+                 |                  |
|  |   DUAL-ENGINE VSR (Strategy Pattern)   |                 |                  |
|  |  Engine A (Pretrained):                |                 |                  |
|  |   ONNX Runtime Mobile (snv1x / LipLrn) |                 |                  |
|  |   -> 512-D L2-norm clip embedding      |                 |                  |
|  |  Engine B (Rules-Safe / Zero-Pretrain):|                 |                  |
|  |   128-D Articulatory Sequence          |                 |                  |
|  |   -> Coarse-to-Fine Sakoe-Chiba DTW    |                 |                  |
|  |   (optional: Scratch 1D-DS-TCN ONNX)   |                 |                  |
|  +----------------------------------------+                 |                  |
|                      |                                      |                  |
|                      v                                      |                  |
|  [Personal Few-Shot Classifier + OOV Rejection Gate]        |                  |
|   - Cosine Prototype (0.6) + Max Exemplar kNN (0.4)         |                  |
|   - Late fusion with N-gram Next-Word LM (alpha=0.25)       |                  |
|   - OOV Gate: max_sim < tau_sim OR margin < tau_margin      |                  |
|     -> "Not sure, try again"                                |                  |
|                      |                                      |                  |
|                      +------------------> [Lazarus State Machine] <------------+
|                                             |       |       |
|              +------------------------------+       |       +------------------+
|              v                                      v                          v
|  [Online Learning & Undo (Room DB)]    [Jetpack Compose UI]       [Offline Android TTS]
|   - Append confirmed embedding/seq      - Camera preview + 9 dots  - EN / HI / KN voices
|   - Recompute prototype (<0.1ms)        - Top-3 cards + dwell ring - Phrase dictionary
|   - Increment N-gram bigram/trigram     - Sentence bar + Undo/SOS  - Offline voice check
|   - Update "Learning Your Lips" meter   - Mode switch (Emerg/Word/Adv)
+================================================================================+
                                       |
               (Stretch Only: USB `adb reverse tcp:8765 tcp:8765`)
               Binary WebSocket: 96x96 uint8 mouth crops (~225 KB/s)
                                       v
+================================================================================+
|                   LAPTOP SERVER (ADVANCED MODE — STRETCH ONLY)                 |
|  [FastAPI + Uvicorn WebSocket Server (ws://127.0.0.1:8765/vsr)]                |
|   -> Normalize (crop88/255 - 0.421)/0.165 -> ONNX Runtime (CUDA / CPU)         |
|   -> Auto-AVSR INT8 ONNX (LRS3_V_WER19.1) -> CTC log_probs [T, 5049]           |
|   -> Prefix-Trie Vocabulary-Constrained CTC Beam Search (100-word ICU lexicon) |
|   -> Per-word CTC confidence + Top-3 N-best alternatives -> JSON back to phone |
+================================================================================+
```

---

## 4. Definitive Technology Stack (Verified Versions)

| Layer | Technology | Exact Artifact / Version | Justification |
|---|---|---|---|
| **Android Language & UI** | Kotlin + Jetpack Compose (Material 3) | Kotlin 2.0+, AGP 8.5+, `minSdk = 26` (Android 8.0), `targetSdk = 34` | Matches team's existing Compose experience; `minSdk = 26` removes Android 12+ restriction thanks to `adb reverse`. |
| **Camera Pipeline** | AndroidX CameraX | `camera-camera2`, `camera-lifecycle`, `camera-view` `1.4.x` | Stable `ImageAnalysis` with `STRATEGY_KEEP_ONLY_LATEST`, target 640×480 @ 30fps, zero lifecycle leaks. |
| **Face, Lip & Iris Tracking** | Google MediaPipe Tasks Vision | `com.google.mediapipe:tasks-vision:latest.release` (`0.10.x`) + `face_landmarker.task` (3.76 MB FP16) | Verified Dec 2026 Google AI Edge docs. Single GPU pass yields 478 3D landmarks (10 iris) + 52 ARKit blendshapes + head pose matrix. |
| **On-Device ML Runtime** | ONNX Runtime Android | `com.microsoft.onnxruntime:onnxruntime-android:1.26.0` (verified Maven Central May 2026) | Native opset-17 support, XNNPACK CPU + NNAPI acceleration, exact numerical parity with Python `onnxruntime` for debugging. |
| **Local Persistence** | AndroidX Room (SQLite) | `androidx.room:room-ktx:2.6.x` | Stores user profiles, personal word embeddings/DTW templates, undo history stack, n-gram counts, and learning-meter accuracy log. |
| **Speech Synthesis** | Android Offline `TextToSpeech` | Built-in `android.speech.tts.TextToSpeech` | Zero extra APK size; verify offline `en-IN`, `hi-IN`, `kn-IN` voices via `Voice.isNetworkConnectionRequired() == false`. |
| **USB Advanced Transport** | OkHttp WebSocket over `adb reverse` | `com.squareup.okhttp3:okhttp:4.12.x` | Standard ADB port forwarding (`adb reverse tcp:8765 tcp:8765`) works identically on Windows 11, Linux, and macOS over USB cable. |
| **Laptop VSR Server (Stretch)** | Python 3.11 + FastAPI + ONNX Runtime | `onnxruntime-gpu` (CUDA 12.4) / `onnxruntime`, `fastapi`, `uvicorn`, `sentencepiece` | Loads `eschmechel/auto-avsr-lrs3-vsr-int8-onnx` without ESPnet/Fairseq; runs on RTX 4050/4060 Ti or even fast CPU. |

---

## 5. Core Interaction State Machine

To prevent the two biggest UX failure modes—**accidental gaze picks while mouthing** and **mouthing noise while gazing**—the app uses a strict, mutually exclusive finite state machine:

1. **`CALIBRATING` (5 s on startup / on demand):** Prompts user to look Centre (1.5 s) → Past Left Edge (1.5 s) → Past Right Edge (1.5 s). Computes personalized `centerMean`, `leftThreshold`, `rightThreshold`, and baseline blink rate.
2. **`LISTENING_LIPS` (Idle / Ready for Mouthing):** Gaze confirmation is **DISABLED** so the user can look freely at the screen or think. Visual Speech Activity Detection (V-VAD) monitors lip motion energy (delta of Mouth Aspect Ratio + lip landmark velocity).
   - **Auto-Trigger:** When lip motion exceeds `VAD_START_THRESH` for 3 consecutive frames (~100 ms), state transitions to `CAPTURING_WORD` (including a 5-frame pre-roll buffer so initial bilabials `p/b/m` are never clipped!).
   - **Manual Fallback:** User can also tap/hold a large "Mouth Word" button or use a dedicated Emergency Phrase glance.
3. **`CAPTURING_WORD` (0.4 s – 1.8 s):** Buffers aligned `88×88` mouth crops + `128-D` articulatory frames until lip motion drops below `VAD_END_THRESH` for 7 consecutive frames (~280 ms) or hits 1.8 s cap.
4. **`INFERRING` (<250 ms):** Runs active VSR engine (Engine A or B) + Personal Classifier + N-gram LM fusion + OOV Rejection Gate.
   - If rejected (`maxScore < tau_sim` or `margin < tau_margin`): displays **"Not sure, try again"** for 1.2 s and returns to `LISTENING_LIPS`.
   - If accepted: populates Top-3 word cards (`Left = #1`, `Centre = #2`, `Right = #3`, or `#1` placed in Centre for minimum eye effort—see UX note below) and transitions to `GAZE_CONFIRMING`.
     - **UX Optimization:** Place **Top-1 guess in the CENTRE card** (option 2), Top-2 on the LEFT (option 1), and Top-3 on the RIGHT (option 3). Since the user is already looking at the phone screen after mouthing, confirming the #1 guess requires zero saccade—just holding gaze steady for 750 ms!
5. **`GAZE_CONFIRMING`:** Lip V-VAD is **PAUSED**. Eye-gaze engine tracks Left / Centre / Right dwell rings (750 ms dwell, paused during blinks). Tap on any card acts as instant backup.
   - On confirmation: appends word to sentence buffer, commits clip embedding/template to Room DB (updates personal prototype in <0.1 ms), updates n-gram counts, increments the **"Learning Your Lips"** meter, and returns to `LISTENING_LIPS`.
   - A 4th action ("Retry / Not here") is triggered via **Look Up** (`eyeLookUp > 0.55` for 750 ms) or tapping a Retry/Undo chip.
6. **`SPEAKING`:** Triggered when user selects the "Speak" chip (tap or dedicated post-word prompt / optional cancellable double-blink in Advanced Mode). Speaks sentence via offline Android TTS in selected language, logs completed sentence to n-gram LM, clears sentence buffer.
