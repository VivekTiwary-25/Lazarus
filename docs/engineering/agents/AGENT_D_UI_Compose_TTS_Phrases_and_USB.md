# AGENT BRIEF — TRACK D: Jetpack Compose UI, State Machine, Offline Multilingual TTS & USB Client

**Owned Modules (EDIT ONLY THESE):** `android/app/`, `android/core-usb/`  
**Read-Only Reference:** `android/core-contracts/`, `01_Architecture_and_Tech_Decisions.md`, `04_Data_Protocol_Vocabulary_and_Evaluation.md`, `05_Interface_Contracts_and_Repo_Blueprint.md`, `Lazarus_Hero.jpg`

## 1. Mission
Build the complete user-facing Android app in Jetpack Compose matching the locked visual design (`Lazarus_Hero.jpg`), the mutually exclusive interaction state machine, the Emergency Phrase Menu, offline multilingual TTS (English, Hindi, Kannada), the Day-1 Data Recorder screen, and the `adb reverse` WebSocket client (`:core-usb`) for Advanced Mode.

## 2. Dependencies to Add
- Jetpack Compose Material 3 (`androidx.compose.material3:material3`), Navigation Compose, Lifecycle ViewModel Compose
- `com.squareup.okhttp3:okhttp:4.12.0` (in `:core-usb`)
- `org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3`

## 3. Exact Implementation Requirements

### UI Visual Fidelity (Matches `Lazarus_Hero.jpg` & Palette Spec)
- **Palette:** Navy `#141B2D` (primary text/Speak chip), Teal `#2EE6C5` (tracking box, active dwell ring, learning sparkline), Accent Red `#FF4D5A` (SOS / emergency button), Soft Surface `#F6F8FC`, White cards with rounded corners (`20.dp`).
- **Main Word Mode Screen (`WordModeScreen.kt`):**
  1. **Top Bar:** Lazarus logo/title + green **"Offline"** pill badge (turns teal **"USB Connected"** in Advanced Mode) + Settings/Recorder gear icon.
  2. **Camera Feed Card:** Live CameraX front preview with teal corner brackets (`FACE LOCKED` pill bottom-right) and **9 small teal dots with white rims** rendered from `FrameTelemetry.nineNeutralDotsNorm` (never draw creepy meshes over pupils or lips!).
  3. **Status Row:** `Lips ✓  Eyes ✓` status chip (left) + Language selector pill `EN · हिंदी · ಕನ್ನಡ` (right).
  4. **Gaze Hint & Top-3 Word Cards:**
     - Header: `"Choose a word"` + `"← left · • centre · right →"`.
     - **Card Placement Rule:** Place **Top-1 guess in the CENTRE card** (index 0, lowest eye effort), Top-2 on the LEFT card (index 1), Top-3 on the RIGHT card (index 2).
     - Each card shows a smooth circular **dwell progress ring** driven by `GazeUiState.dwellProgress` AND is directly **tappable as instant backup**.
     - When `VsrPredictionResult.NotSure` arrives, display a clear amber banner: **"Not sure, try again"** for 1.2 s without adding any word.
  5. **Sentence Bar:** Displays built sentence (e.g., `"I need → water"`), **Undo** icon button, and navy **Speak** button.
  6. **"Learning Your Lips" Strip:** Sparkline canvas plotting `LearningMeterStats.rollingTop1History` + `"+N words learned"` chip.
  7. **Emergency SOS Bar:** Full-width soft-red button **"SOS · Call nurse"** (opens Emergency Phrase Menu or immediately speaks/triggers call nurse).

### State Machine (`LazarusViewModel.kt`)
- Implement exact FSM from Doc 01 §5: `CALIBRATING` → `LISTENING_LIPS` → `CAPTURING_WORD` → `INFERRING` → `GAZE_CONFIRMING` → `SPEAKING` (+ `ADV_CAPTURING` / `ADV_REVIEW` for Stretch).
- **Critical Invariant:** Never allow gaze confirmation during `LISTENING_LIPS`/`CAPTURING_WORD`, and never trigger lip V-VAD during `GAZE_CONFIRMING`.
- Include a manual **"Hold to Mouth"** fallback button on screen in case hall lighting makes auto-VAD noisy.

### Emergency Phrase Menu & Offline TTS (`OfflineTtsManager.kt`, `EmergencyMenuScreen.kt`)
- Load 8 multilingual phrases (`EN`, `HI`, `KN`) and bilingual word map from `assets/icu_vocab_v1.json`.
- Wrap Android `TextToSpeech`: check `tts.voices` for offline voices (`!voice.isNetworkConnectionRequired`) matching `en-IN`, `hi-IN`, `kn-IN`. Surface a clear warning toast in Settings if an offline Hindi/Kannada voice pack is not yet downloaded on the phone.
- **Safety Invariant:** `OfflineTtsManager.speak(...)` may ONLY be invoked after explicit user confirmation (gaze dwell or tap). Never auto-speak unconfirmed predictions.

### Day-1 Data Recorder Screen (`RecorderScreen.kt` — Built FIRST on Dec 11 Morning!)
- Prompt teammate word-by-word through the 40 Core words (5 reps each, plus 2 fresh-test reps and 50 OOV clips) with a `3..2..1` countdown and 1.2 s capture bar.
- Save raw `mouthCrops96` (`.bin`) + `articulatorySeq` (`.bin`) + metadata JSON directly to `/sdcard/Android/data/com.lazarus.app/files/recordings/<userId>/<split>/<wordId>_<rep>.json` so Track B can pull them via `adb pull` for `verify_parity.py` and `eval_suite.py`, AND Track C can enroll them directly into Room DB!

### USB Advanced Mode Client (`:core-usb`, `UsbVsrClient.kt` — Stretch Branch)
- Connect OkHttp WebSocket to `ws://127.0.0.1:8765/vsr` (forwarded over USB via `adb reverse tcp:8765 tcp:8765`).
- Implement exact JSON/binary protocol from Doc 05 §4. Handle disconnect gracefully without crashing Core Mode.
- In `ADV_REVIEW`, highlight each `uncertain == true` word sequentially and map its `alternatives[0..2]` onto the Centre/Left/Right gaze cards.

## 4. Acceptance Criteria
- App launches and runs end-to-end in **Airplane Mode** with zero crashes or network requests.
- Data Recorder screen is operational by **Dec 11, 13:30** so the team can record the Day-1 dataset on schedule.
- Offline TTS speaks all 8 emergency phrases audibly in `en-IN`, `hi-IN`, and `kn-IN` in Airplane Mode.
