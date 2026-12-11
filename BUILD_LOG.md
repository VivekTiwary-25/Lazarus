# Lazarus Build Log

Updated continuously during the Dec 11, 2026 sprint on branch `build/app` (cloned at `D:\projects\Lazarus-app`).
All claims below distinguish strictly between **host JVM / build verified** and **real phone verified**.

---

## 1. Current Status

- **Step 1 (App shell + Emergency phrase menu + offline EN/HI/KN TTS): DONE & VERIFIED ON `RMX3392` (Android 14).** (`2eb0a13`)
- **Step 2 (Front CameraX + MediaPipe Face Landmarker + 96×96 mouth ROI + 128-D articulatory features + V-VAD): DONE & VERIFIED ON `RMX3392` (Android 14).**
  - MediaPipe `FaceLandmarker` (`tasks-vision:1.2.0`, `face_landmarker.task` float16) runs live on **GPU delegate at 24.9 fps, 25–27 ms median latency (34–35 ms p90)** on `RMX3392` (`480×640` upright un-mirrored).
  - Visually inspected 11 pulled real mouth crops (`96×96` grayscale PNG) + upright full frames: **upright, un-mirrored, V-VAD auto-captured 5 silent word clips**. Widened crop scale ratio from `0.55` → `0.78` so wide-open vowels and chin stay comfortably inside the `88×88` center crop for Engine A.
- **Next — Step 3:** Data Recorder screen (record N takes per Core word locally: aligned `96×96` crops + `128-D` articulatory clips) + parallel implementation of `:core-lm`, `:core-gaze`, and `:core-vsr`.

---

## 2. Locked Product / Safety Decisions (Confirmed by Vivek, Dec 11)

1. **Emergency & SOS:** Emergency phrase card single tap/dwell speaks immediately; red `SOS · Call nurse` bar opens Emergency Phrase Menu.
2. **Word Mode Speech Safety:** Explicit Tap **Speak** + hands-free gaze **Speak** chip (only when sentence is non-empty); **never** auto-speaks on word selection.
3. **Card Layout & Contracts:** Top-1 in **Centre** card (index 0), Top-2 **Left** (index 1), Top-3 **Right** (index 2); **Look Up** = Retry; `StateContracts.kt` (768-D embeddings) approved.

---

## 3. Chosen Stack & Versions (Why)

Prioritized **CPR Coach's phone-proven stack** over Gemini's unverified `compileSdk 37.2` / Compose `2026.12.00` setup:

| Component | Chosen Version | Source | Rationale |
|---|---|---|---|
| **Gradle Wrapper** | `9.6.0` (`toolchainVersion=25`) | CPR Coach | Matches local OpenJDK 25.0.4 and AGP 9.4.0 cleanly. |
| **AGP** | `9.4.0` | CPR Coach | Phone-proven; works with installed `android-37.0`. |
| **Kotlin** | `2.2.10` | CPR Coach | Phone-proven with AGP 9.4.0 built-in Kotlin. |
| **Android SDK** | `compileSdk = 37` (`37.0`), `minSdk = 28`, `targetSdk = 37` | CPR Coach | `minSdk = 28` enables phone-proven MediaPipe `1.2.0`. |
| **Compose BOM** | `2026.02.01` | CPR Coach | Phone-proven & compatible with `android-37.0`. |
| **CameraX** | `1.6.2` | CPR Coach | Proven live on `RMX3392` (`FrontCameraView`). |
| **MediaPipe Tasks Vision** | `1.2.0` | CPR Coach | Proven live on `RMX3392` GPU delegate (`24.9 fps`, `25 ms` median). |
| **ONNX Runtime Android** | `1.32.0` | Gemini recipe | Stable Maven Central; `arm64-v8a` + `noCompress += "onnx"`. |
| **Room + KSP** | Room `2.8.5` + KSP `2.3.15` | Gemini recipe | KSP2 codegen verified (`embedding768`). |
| **Kotlinx Serialization / OkHttp** | `1.8.1` / `4.12.0` | Kotlin 2.2 / Doc 01 | Avoids `compileSdk 37.1` metadata blockers. |

---

## 4. What Works on the Phone Right Now (`RMX3392`, Android 14)

- **Emergency Phrase Menu:** All 8 ICU phrases speak 100% offline in EN / HI / KN via bundled Piper/MMS WAV clips (`AudioTrack`), plus Android offline TTS for built sentences (`en-IN`, `hi-IN`).
- **Live Camera + Face Tracking:** Front CameraX + MediaPipe `FaceLandmarker` GPU delegate (`24.9 fps`, `25–27 ms` median latency), Hero 9-dot teal overlay (`OneEuroFilter` smoothed) + `FACE LOCKED` pill + live `96×96` mouth ROI preview inset.
- **Articulatory 128-D + V-VAD:** Procrustes-normalized lip features + 18 mouth/jaw blendshapes + 6 geometric ratios + 64 deltas + 5-frame pre-roll V-VAD (auto-captured 5 silent word clips on `RMX3392`) + manual `Hold Mouth` fallback + `Save Crop` debug dumper.

---

## 5. Measured Numbers (Real Phone: `RMX3392`, Android 14)

| Metric | Measured Value | Scope / Condition |
|---|---|---|
| Cold launch `WaitTime` (Step 1 / Step 2) | `1,609 ms` / `1,496 ms` | `adb shell am start -W`, `RMX3392` |
| Built-sentence Android TTS (`"I need water"`) | `145 ms` to `onStart`, 0 errors | `en-IN-language` on `RMX3392` |
| Offline Emergency WAV playback (EN/HI/KN) | `0` errors across EN/HI/KN `P02` | Bundled Piper/MMS WAVs via `AudioTrack` |
| MediaPipe FaceLandmarker throughput (GPU) | **`24.9 fps`** (out of `24.9` cam fps) | `RMX3392` live front camera, `480×640` upright |
| MediaPipe FaceLandmarker latency (GPU) | **median `22–27 ms`, p90 `34–35 ms`** | `RMX3392` sustained across 5×5s windows (beats `<33 ms` target!) |

---

## 6. Open Problems / Risks

1. **Mouth scale tweak verification:** Updated `EYE_TO_MOUTH_SCALE_RATIO` from `0.55` to `0.78` based on visual crop inspection; will verify the wider margin in Step 3 Data Recorder clips.
2. **Offline Kannada arbitrary sentences:** Emergency Kannada phrases use bundled MMS WAVs; arbitrary built Kannada sentences in Word Mode still require the phone's `kn-IN` Google Speech offline pack if desired.
3. **VSR accuracy & ONNX latency:** Not yet measured on real recorded clips (coming in Steps 3–5).
