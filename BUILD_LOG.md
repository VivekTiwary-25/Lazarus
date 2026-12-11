# Lazarus Build Log

Updated continuously during the Dec 11, 2026 sprint on branch `build/app` (cloned at `D:\projects\Lazarus-app`).
All claims below distinguish strictly between **host JVM / build verified** and **real phone verified**.

---

## 1. Current Status

- **Step 1 (App shell + Emergency phrase menu + offline EN/HI/KN TTS): DONE & VERIFIED ON `RMX3392` (Android 14).**
  - All 7 Gradle modules build cleanly (`.\gradlew.bat assembleDebug test`) with all unit tests passing.
  - Installed on Realme 9 Pro+ (`RMX3392`, Android 14), cold-launched, verified zero crashes, and tested tapping Emergency phrases in EN / HI / KN plus Word Mode built-sentence Speak (`"I need water"`).
  - *Note:* Live Airplane Mode listening check is ready for Vivek to verify directly on the phone (radios were not toggled via ADB).
- **Next — Step 2:** Live CameraX front camera + MediaPipe Face Landmarker (`face_landmarker.task` 1.2.0) + exact 96×96 mouth ROI crop + 128-D articulatory features + V-VAD + sample mouth crop inspection.

---

## 2. Chosen Stack & Versions (Why)

Prioritized **CPR Coach's phone-proven stack** (already verified live on real Android phone + matches local SDK `android-37.0` and `build-tools 36.0.0` + Temurin OpenJDK 25.0.4 on this PC) over Gemini's unverified `compileSdk 37.2` / Compose `2026.12.00` setup:

| Component | Chosen Version | Source | Rationale |
|---|---|---|---|
| **Gradle Wrapper** | `9.6.0` (`toolchainVersion=25`) | CPR Coach | Matches local OpenJDK 25.0.4 and AGP 9.4.0 cleanly. |
| **AGP** | `9.4.0` | CPR Coach | Phone-proven; works with installed `android-37.0` (Gemini's 9.5.3 + Compose 2026.12.00 required `android-37.2`, not installed locally). |
| **Kotlin** | `2.2.10` | CPR Coach | Phone-proven with AGP 9.4.0 built-in Kotlin. |
| **Android SDK** | `compileSdk = 37` (`37.0`), `minSdk = 28`, `targetSdk = 37` | CPR Coach | `minSdk = 28` enables phone-proven MediaPipe `1.2.0` (approved for demo phones). |
| **Compose BOM** | `2026.02.01` | CPR Coach | Phone-proven & compatible with `android-37.0`. |
| **AndroidX Core / Lifecycle / Activity** | `core-ktx:1.10.1`, `lifecycle:2.6.1`, `activity-compose:1.8.0` | CPR Coach | Phone-proven & locally cached. |
| **Coroutines** | `1.11.0` | CPR Coach | Phone-proven. |
| **CameraX** | `1.6.2` | CPR Coach | Proven live on real phone (`PoseCameraView`). |
| **MediaPipe Tasks Vision** | `1.2.0` | CPR Coach | Proven live on real phone (`noCompress += "task"` added so MediaPipe can mmap `.task`). |
| **ONNX Runtime Android** | `1.32.0` | Gemini recipe | Stable Maven Central release; `abiFilters += "arm64-v8a"` and `noCompress += "onnx"` added for fast installs & memory mapping. |
| **Room + KSP** | Room `2.8.5` + KSP `2.3.15` | Gemini recipe | Verified AGP 9 + KSP2 codegen for 4-table Room DB (`embedding768` updated from `512` to match `snv1x_dsmstcn3x`). |
| **Kotlinx Serialization JSON** | `1.8.1` | Kotlin 2.2 ecosystem | Typed JSON parsing for `icu_vocab_v1.json` (works identically in host JVM unit tests and Android). |
| **OkHttp** | `4.12.0` | Engineering Doc 01 | Avoids OkHttp 5.5's `compileSdk 37.1` requirement. |

### Key Fixes Discovered During Step 1
1. **768-D Visual Embedding (not 512-D):** Updated `:core-contracts` (`VsrContracts.kt`, `VsrDimensions.VISUAL_EMBEDDING_DIM = 768`) and `:core-vsr` (`UserExemplarEntity.embedding768`) to match `snv1x_dsmstcn3x` (`[1, 1, 29, 88, 88] -> [1, 768]`).
2. **Real-Phone Offline TTS Catch (`ERROR_NOT_INSTALLED_YET = -7` & missing `kn-IN`):**
   - On `RMX3392`, selecting `en-in-x-enc-local` directly from `tts.voices` failed with `code=-7`, and `kn-IN` had no installed offline Google TTS pack (`isLanguageAvailable=1`).
   - **Fix 1:** Generated 24 pre-synthesized offline mono 16-bit PCM WAV clips (`assets/clips/{en,hi,kn}/P01..P08.wav`, ~1.3 MB total) from Itantra's Piper (`en_US-ryan-medium`, `hi_IN-pratham-medium`) and MMS (`vits-mms-kan`) voices via `ml-python/generate_emergency_clips.py` (reusing CPR Coach's `clipgen` pipeline) — zero `sherpa-onnx` vs `onnxruntime-android` `.so` collision!
   - **Fix 2:** Switched Android `TextToSpeech` (used for arbitrary built sentences in Word Mode) to `engine.setLanguage(targetLocale)`, which resolved `en-IN-language` cleanly (`TTS utterance start` → `TTS utterance done`, 0 errors).

---

## 3. What Works on the Phone Right Now (`RMX3392`, Android 14)

- Clean cold launch (`WaitTime: 1609 ms`, 0 crashes).
- Emergency Phrase Menu with all 8 ICU phrases in **English (`en-IN`), Hindi (`hi-IN`), and Kannada (`kn-IN`)**, speaking offline via bundled Piper/MMS WAV clips (`AudioTrack`).
- Word Mode hero-layout shell: tap candidate cards → Sentence Bar + Undo + explicit **Speak** button (offline Android `TextToSpeech` verified on `"I need water"`).
- Offline voice readiness strip showing real-time `EN ✓  HI ✓  KN ✓ WAV` status.

---

## 4. Measured Numbers (Real Phone: `RMX3392`, Android 14)

| Metric | Measured Value | Scope / Condition |
|---|---|---|
| Debug APK size (`arm64-v8a` only) | `124.2 MiB` (130.3 MB before WAVs; ~131.6 MB with 24 WAVs) | Universal stripped to `arm64-v8a` |
| Cold launch `WaitTime` | `1,609 ms` | `adb shell am start -W`, `RMX3392` |
| Built-sentence Android TTS (`"I need water"`) | `145 ms` to `onStart`, `1,231 ms` speech duration, 0 errors | `en-IN-language` on `RMX3392` |
| Offline Emergency WAV clip playback | `0` errors across EN (`P02`), HI (`P02`), KN (`P02`) | Bundled Piper/MMS WAVs via `AudioTrack` |

---

## 5. Open Problems / Decisions Needed

1. **Arbitrary Kannada sentences in Word Mode (offline):** Emergency Kannada phrases work 100% offline via bundled MMS WAV clips, while arbitrary built Kannada sentences in Word Mode still need the `kn-IN` Google Speech Services offline voice pack installed on `RMX3392` (Settings → Speech Recognition & Synthesis) — or we can keep English/Hindi TTS for custom sentences and Kannada for Emergency + templated phrases.
2. **Product / Safety Decisions (`docs/OPEN_DECISIONS.md`):** Awaiting Vivek's confirmation on Emergency tap/dwell speak behavior, `SOS · Call nurse` bar action, Word Mode `Speak` trigger, and Centre = Top-1 gaze mapping.
3. **Airplane Mode manual verification:** Ready for Vivek to flip Airplane Mode ON and tap EN / हिंदी / ಕನ್ನಡ phrases on `RMX3392` to verify audible output offline.
