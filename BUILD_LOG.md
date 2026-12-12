# Lazarus Build Log & Venue Handoff (Dec 12, 2026 — 18:10 IST)

### Branch `feat/eyes-closed-undo` (off `release/v1-final` `a0ed807` / tag `v1.0-core-demo` — Built & Tested, Awaiting RMX3392 USB)
- **Fallback saved & verified:**
  - Tagged `a0ed807` (`release/v1-final`) as **`v1.0-core-demo`** and pushed to `origin`.
  - Copied exact installed APK to `D:\projects\lazarus_v1_final_GOOD.apk` (SHA-256 verified against `%TEMP%\lazarus-release-v1-final-debug.apk`).
- **Looking-away behavior verified (Word Mode `GAZE_CONFIRMING`):**
  - Harmless — Top-3 guesses wait indefinitely with zero timeout (`LazarusViewModel.kt:184-193` resets gaze state on `!frame.faceDetected` without dropping candidates; `GazeSelectorImpl.kt:274` only decays dwell in `NONE`). Look Up = Retry stays the only gaze discard path.
- **Eyes-Closed Undo (`~2.0 s` both eyes closed):**
  - `EyesClosedUndoDetector.kt` (`:core-gaze`, pure Kotlin): triggers once per closure when both `blinkLeft` and `blinkRight` stay closed for `2,000 ms` (`closedThreshold = 0.65f`, `closedSustainThreshold = 0.56f` > `SPEAK_CHIP_BLINK_GATE = 0.55f`, `openThreshold = 0.35f`); latches `firedForCurrentClosure` so holding 6 s still fires once until both eyes reopen; requires eyes open first if already shut on enable or face recovery.
  - `LazarusViewModel.kt` / `LazarusRuntime.kt` / `MainActivity.kt` / `WordModeScreen.kt` / `OfflineTtsManager.kt`: enabled strictly in `WORD_MODE` when `sentenceWords.isNotEmpty()`, `fsmState != CALIBRATING`, and `!isSpeaking` (never fires during calibration, Gaze Practice, or Emergency); dispatches exact `LazarusEvent.UndoRequested` path (reverts Room exemplar + confirmation_log + n-gram counts + learning stats), never speaks, plays an offline `55 ms` 660 Hz soft tick (`OfflineTtsManager.playSoftTick`), and shows `"Removed '<word>'"` pill for `2,000 ms`.
- **Verification (JVM + APK only; NOT installed yet — `RMX3392` unplugged, `RMX5108` intentionally untouched on `v1.0-core-demo` `a0ed807`):**
  - **`374/374` Gradle unit tests PASS** (`app: 219` incl. 6 new eyes-closed-undo & look-away tests, `core-contracts: 1`, `core-gaze: 52` incl. 6 new `EyesClosedUndoDetectorTest`, `core-lm: 10`, `core-vision: 33`, `core-vsr: 59`; `FAIL=0 ERR=0 SKIP=0`).
  - **`50/50` Python script tests PASS**, **`6/6` `demo_preflight.py --repo-only --apk` PASS** (models uncompressed).
  - Staged APK ready for `RMX3392`: `%TEMP%\lazarus-feat-eyes-closed-undo-debug.apk`.

---

### Branch `release/v1-final` (off `ui/calib-on-facelock` `9c7fab1` — Tagged `v1.0-core-demo`, Installed on BOTH RMX3392 & RMX5108)
- **Gaze mirror root cause & fix (evidence: `RMX3392` `16:27:08–16:27:12` `LAZARUS_GAZE_DIAG`):**
  - During `CALIB_LEFT` (screen LEFT dot), raw `GazeRawExtractor` reported `iris=+0.157, lookR=0.725, yaw=+24.5°, fused=+0.326` (`left=+0.286`), while `CALIB_RIGHT` (screen RIGHT dot) reported `iris=-0.058, lookL=0.470, yaw=-10.8°, fused=-0.228` (`right=-0.120`), causing both swapped L/R selection AND every calibration to fail (`calib valid=false`).
  - Fix in `GazeRawExtractor.kt`: removed erroneous `-` on `irisHorizontalRatio` (`+0.5 * (posR + posL)`) and swapped `lookLeft` (`eyeLookInLeft`/`eyeLookOutRight`) ↔ `lookRight` (`eyeLookOutLeft`/`eyeLookInRight`), leaving `headYawDeg` untouched so all 3 signals align cleanly (mouth ROI crops untouched).
- **Speak by Gaze (`~2.0 s` Look-Down with visible ring):**
  - Added backward-compatible `lookDownBlendshape: Float = 0f` (`GazeRawFrame`, populated from `eyeLookDownLeft`/`eyeLookDownRight`) and `GazeZone.DOWN_SPEAK` (unused by `classify()` so L/C/R/UP_RETRY and Midas 10-seed 0-FP are unchanged).
  - `GazeSelectorImpl.processSpeakChipFrame` triggers `DOWN_SPEAK` strictly in `LISTENING_LIPS` when sentence is non-empty (`!isSpeaking`), after a blink-gated **`2,000 ms`** downward dwell (arming guard + `1,500 ms` cooldown; no head-nod gestures). `HeroSentenceBar` shows a `3.dp` FocusRing border + `34.dp` circular `HeroDwellRing` directly inside the bottom Speak button plus `"Look ↓ 2 s to speak"`.
- **Verification:** **`362/362` Gradle unit tests PASS** (`app: 213` incl. `GazeMirrorAndSpeakEndToEndTest 3/3`, `StepwiseCalibrationTest 14/14`, `UiRedesignV2Test 27/27`, `core-contracts: 1`, `core-gaze: 46`, `core-lm: 10`, `core-vision: 33` incl. `PrimaryFaceLockTest 5/5`, `core-vsr: 59`), **`50/50` Python script tests PASS**, **`6/6` `demo_preflight.py --repo-only --apk` PASS** (uncompressed models). Staged APK: `%TEMP%\lazarus-release-v1-final-debug.apk`.
- **Installed via `adb install -r` (no uninstall/clear data):**
  - **`RMX3392` (`EILZRCFQLZIZ6H6P`):** `23.9–26.3 fps` GPU (`21–22 ms` median, `num_faces=4`, 0 crashes), 479 Train / 81 Test / 40 OOV clips intact, 16 MiB logcat buffer preserved.
  - **`RMX5108` (`VCU4AAP7KVN7FQGQ`):** `19.6–20.6 fps` GPU (`29–37 ms` median, `num_faces=4`, 0 crashes), 479 Train clips synced + enrolled (`"Enrolled 479 clips; 0 skipped"`), Emergency EN/HI/KN WAV playback verified.

---

### Branch `ui/calib-on-facelock` (off `fix/face-lock` `2e476f4` — Built & Preflight Verified, Not Installed Yet)
- **What changed (7 `:app`-only files transplanted from `acb39b4`, zero `:core-*`/`OfflineTtsManager`/`ModeFrameRouter` changes):** Added `StepwiseCalibrationSession.kt`, `StepwiseCalibrationOverlay.kt`, and `StepwiseCalibrationTest.kt`; wired `autoCalibration = false`, visibility-gated tick/telemetry routing, clean reset on recalibrate/camera-start, and `WordModeScreen(..., calibrationContent)` onto `fix/face-lock`.
- **Verification (JVM + APK only, not installed on any phone):** `358/358` Gradle unit tests PASS (`app: 210` incl. 14 `StepwiseCalibrationTest` + 27 `UiRedesignV2Test`, `core-gaze: 46`, `core-lm: 10`, `core-vision: 33` incl. 5 `PrimaryFaceLockTest`, `core-vsr: 59`; 0 failures/errors/skips), `6/6` `demo_preflight.py --repo-only --apk` PASS (models uncompressed). Staged APK: `%TEMP%\lazarus-ui-calib-on-facelock-debug.apk`.

---

### Branch `fix/face-lock` (off `ui/redesign-v2-final` `1068a25` — Installed on RMX3392 & Verified)
- **Root cause fixed (Round 2 judge demo log `%TEMP%\judge_round2.log`):**
  - `FaceLandmarkerEngine.kt` previously ran `.setNumFaces(1)` + `firstOrNull()`, so bystanders walking behind caused single-face ping-pong (`dyaw = 28°–57.5°` in `< 0.5 s`), cross-person velocity spikes (`peak = 0.94–1.77`), `21/54 (38.9%)` V-VAD discards, and repeated 15-frame warmup resets on 1-frame drops.
- **What changed (zero `:core-contracts`, `:core-gaze`, `:core-vsr`, `:core-lm`, UI, or locked-rule changes):**
  - `PrimaryFaceLock.kt` (`:core-vision`, pure Kotlin): locks onto the largest, most central foreground face (`minFaceHeightNorm = 0.14f`), tracks across MediaPipe multi-face index reorders (`maxLockCenterDist = 0.18f`, `sizeRatio ∈ [0.55, 1.80]`), rejects distant/side bystanders from hijacking, and unlocks after `5` consecutive missed frames with `faceSwitched = true`.
  - `FaceLandmarkerEngine.kt`: `.setNumFaces(DEFAULT_NUM_FACES)` (`4`), selects locked face via `PrimaryFaceLock`, indexes `faceLandmarks`, `faceBlendshapes`, AND `facialTransformationMatrixes` by `selectedIndex`, holds `articulatoryExtractor`/`dotFilters` across brief `<= 3`-frame drops (resets on `> 3` drops or `faceSwitched = true`), and logs `num_faces=4 faces=detected/selected` in `LAZARUS_VISION`.
  - `VisualVad.kt`: `faceLossGraceFrames = 3` so 1–3 missed frames never abort an active capture or re-arm the 15-frame warmup; `>= 4` missed frames finalize and re-arm warmup.
  - `OfflineTtsManager.kt`: 1-line `AudioTrack` state/playState guard before `playbackHeadPosition` to prevent non-fatal `IllegalStateException` during rapid Emergency WAV overlaps.
- **Verification:** `346/346` Gradle unit tests PASS (`app: 196`, `core-contracts: 1`, `core-gaze: 46`, `core-lm: 10`, `core-usb: 1`, `core-vision: 33`, `core-vsr: 59`, including 5 new `PrimaryFaceLockTest` + 1 new grace-period `VisualVad` test), `6/6` `demo_preflight.py --repo-only --apk` PASS (both `.task` and `.onnx` uncompressed). Staged APK: `%TEMP%\lazarus-fix-face-lock-debug.apk`.
- **Phone verification (`RMX3392` / `EILZRCFQLZIZ6H6P`):** Installed via `adb install -r` (app data preserved; 479 Train / 81 Test / 40 OOV clips on disk; 16 MiB logcat buffer preserved, not cleared). Live `LAZARUS_VISION` GPU heartbeat with `num_faces=4` (5 consecutive 5 s windows, `15:59:40–16:00:00`, 0 faces in frame): **`24.1–27.0 fps`**, median latency **`24–26 ms`**, p90 **`31–34 ms`**, `camera_fps=29.9–30.0`, `thermal_status=0` (well above `20 fps` threshold; multi-face live fps to be confirmed during Step 3 bystander test).

---

### Branch `fix/live-word-mode-vvad-oov` (Venue Live Tuning & Stabilization — Tagged `checkpoint-1430`)
- **What changed (zero gaze, UI, `:core-contracts`, or locked-rule changes):**
  - `VisualVad.kt`: hysteresis burst trigger (`startThreshold = 0.110`, `endThreshold = 0.055`, 3 consecutive active frames with burst peak `>= 0.20`), `preRollFrames = 12`, `minClipPeakEnergy = 0.125`, `warmupFrames = 15` (~0.5 s) after startup/`reset()`/`onFaceLost()`, exact peak-centred `34`-frame window (pad `<34f` AND crop `>34f`), and within-clip brightness-jump quiet discard (`maxClipBrightnessJump = 30f` vs max `17.1` across all 321 real Train+Test clips).
  - `ModeFrameRouter.kt` / `LazarusViewModel.kt` / `MainActivity.kt`: disable V-VAD auto-trigger while `|headYawDeg| > 18°`, and return quietly from `CAPTURING_WORD → LISTENING_LIPS` via `onVadCaptureDiscarded` when an auto capture is discarded.
  - `OovRejectionGate.kt`: working venue thresholds `tauSimHybrid = 0.825` (`tauSimEngineA = 0.785`, `tauMinMargin = 0.0005`, `minMotionEnergy = 0.125`).
  - `WordVsrEngineImpl.kt` / `PersonalClassifier.kt`: pre-gate `LAZARUS_VSR` diagnostic log on every `predict()` emitting frames, peak, meanGray, decision, maxSim, margin, latency, after-LM `top3`, and pre-LM visual `visTop3`.
- **Verification:** `312/312` Gradle unit tests PASS (`app: 169`, `core-gaze: 46`, `core-lm: 10`, `core-usb: 1`, `core-vision: 27`, `core-vsr: 59`), `50/50` Python script tests PASS, `6/6` `demo_preflight.py --repo-only --apk` PASS (both `.task` and `.onnx` uncompressed).
- **Phone state (`RMX3392` / `EILZRCFQLZIZ6H6P`):** Room DB backed up to `D:\projects\lazarus_db_backup_20261212_124038.db`; 60 poisoned `isSeed=0` confirmations cleaned; **280 Train clips** (+40 venue takes enrolled across 40 words, 0 skipped; 81 Test + 40 OOV clips intact = 401 clips on disk).
- **Real measured post-enrolment numbers (280 seeds, no fabricated metrics):**
  - **81 real Test clips (no LM):** Live `PAD+CROP34` simulation **Top-1 `43.2%` (`35/81`) / Top-3 `74.1%` (`60/81`)**, FR `7.4%` (`6/81`); full 34f Recorder `40.7%` / `72.8%`.
  - **40 real OOV clips @ `tau=0.825`:** **`27.5%` (`11/40`) rejected** (`0/4` still/blink fires; spoken OOV rejected: `airplane`, `bicycle`, `camera`, `computer`, `guitar`, `umbrella`).
  - **Venue Round 2 live tripod test (`13:17–13:22`, LM active):** **`24/24` (100%) gate pass**, **0** `food`/`family` noise fires during sentences, **0** still-face fires across **77.8 s** (`13:21:31–13:22:49`), median inference `~330 ms` (`223–485 ms`). Under strict sentence order: `16/24` Top-1 / `19/24` Top-3 (`20/24` Top-1 / `23/24` Top-3 if Round 2 S2 repeated `i feel pain`, matching LM `better` context). `tauSimHybrid = 0.825` is the highest value in `{0.855, 0.845, 0.835, 0.825}` that passes all live demo words (`0.835` rejects Top-1 `nurse 0.826` and `i 0.828`).
- **What's next (before 14:30 IST):**
  1. Rebase `ui/redesign-v2-on-fix` onto latest `fix/live-word-mode-vvad-oov` (preserving all `core-*` and `ModeFrameRouter`/`VisualVad` fixes), build with models, and verify on `RMX3392` when Vivek approves UI switch.
  2. Optional: tap Undo once for the post-unmount `suction` confirmation (`13:22:53`), record 5 venue takes for `call` if desired (`you` got +5 → 15, `call` stayed at 10 and scored 2/2 Top-1 live), and run final Airplane Mode demo rehearsal + Emergency HI/KN check.

---

# Lazarus Build Log & 02:30 IST Wake-Up Briefing (Dec 12, 2026)

### Branch ui/option-a-glass (Option A Real Glass UI)
1. **What changed:** Option A "Warm Linen & Calm Teal" real glass + soft clay + post-confirm motion across Theme, Header, Word Mode, and Emergency Menu (Emergency: glass header/gaze frame, clay phrase cards + gaze pills, solid status strip).
2. **Library + version:** `dev.chrisbanes.haze:haze:1.7.0` (Apache-2.0, API 31+ RenderEffect blur, API 28-30 solid fallback).
3. **RMX5108 FPS before / after:** PENDING - RMX5108 disconnected (`adb devices -l` empty on utkarsh-pc); no fps measured, none claimed. JVM: 279 tests, 0 failures; `assembleDebug` OK.
4. **Screenshot paths:** PENDING (no `rmx5108_word.png` / `rmx5108_emergency.png` captured; planned dir `%TEMP%\lazarus-ui-verify\`, outside git).
5. **Known gaps / review items for `utkarsh-neon`:** no blocking defects found statically; nits (confirm pulse 85 ms vs ~200 ms, 10-11 sp cue/telemetry text) in `swarm/reports/t261212-0356-911e.md`; on-device fps >= 24 still unverified.


## 02:30 IST WAKE-UP BRIEFING FOR VIVEK (READ IN 30 SECONDS)

- **Safety Checkpoint Tagged & Pushed:** `v0.9-pre-ui` (`caf6919`) is pushed on `origin` — full revert point before any overnight or UI changes. **RMX3392 (`EILZRCFQLZIZ6H6P`) was NEVER touched overnight.** **ZERO Kotlin UI files were modified** (waiting for your Option A/B/C pick!).
- **1. PICK YOUR UI MOCKUP (Option A / B / C — same locked layout, zero Kotlin changed yet):**
  - **6 Nano Banana Phone Renders + Notes:** `docs/ui-mockups/README.md` (`option_{a,b,c}_{word,emergency}.png`)
    - **Option A:** *Warm Linen & Calm Teal* (daylight bedside, WCAG AAA min `7.83:1`)
    - **Option B:** *Night Watch Slate & Soft Mint* (dim/night ICU, WCAG AAA min `9.90:1`)
    - **Option C:** *Serene Mist & Clinical Indigo* (crisp neutral clinical, WCAG AAA min `8.05:1`)
  - **Interactive 100% Offline `390×844` HTML Previews (open directly in browser):** `docs/ui-mockups/index.html`, `option_a.html`, `option_b.html`, `option_c.html`, and `states_preview.html` (Calibration + OOV "Not Sure" states).
  - **Copy-Paste Compose Tokens:** `docs/ui-mockups/ACCESSIBILITY_AND_TOKENS.md` (all hex colours, typography sizes, corner radii, and WCAG AAA ratios verified — ~5-minute apply into `LazarusTheme.kt` once you pick!).
- **2. MAJOR VSR & SAFETY FIXES LANDED TONIGHT (Verified on Your 321 Real Clips + Full JVM Suite):**
  - **P0 Parity Bug Fixed (`PersonalClassifier.kt`):** Static audit (`docs/VSR_PARITY_AUDIT.md`) discovered Android defaulted to `shortlistK = 15` (coarse-only penalty on 25/40 words), which dropped real-clip Hybrid Top-3 to **`63.0% (51/81)`**! Passing `shortlistK = active.size` recovers **`+12.3 pts` -> `75.3% (61/81)`** and matches Python 100%.
  - **Per-Clip Brightness Normalization + Exact Half-Up Parity Shipped (`OnnxVisualEncoder.kt` + `eval_suite.py`):** Engine A Top-3 jumped **`69.1% -> 75.3% (+6.2 pts)`**; Hybrid 80/20 Top-3 is **`75.3% (61/81, +1.2 pts vs fixed-mean 74.1%)`** under exact unified Android/Python half-up float32 parity (earlier `np.rint` half-even prototype saw `79.0% / +4.9 pts`), with **+20-gray-level lighting-shift invariance** and INT8 vs FP32 parity `cos = 0.997776`.
  - **Re-Calibrated `OovThresholds` (`OovRejectionGate.kt`):** Updated to `tauSimEngineA = 0.849f`, `tauSimHybrid = 0.877f`, `tauSimEngineB = 0.993f` (`42.5%` raw-sim / `47.5%` full-gate OOV rejection), AND fixed an Engine B `tauMinMargin = 0.002f` bug that falsely rejected `92.6%` of clips in Engine-B-only fallback mode.
  - **P1 Undo-vs-Confirm Race Fixed (`LazarusViewModel.kt`):** Static safety audit (`docs/FINISH_LINE_SAFETY_AUDIT.md`) caught an async `Dispatchers.IO` race where rapid Undo could outrace its preceding Confirm. Fixed with a strict FIFO controller operation queue + deterministic `CompletableDeferred` regression test.
  - **NaN / Degenerate Vision Hardening (`:core-vision`):** Hardened `GazeRawExtractor`, `OneEuroFilter`, and `LoadGovernor` against NaN/Infinite/degenerate MediaPipe frames with 21/21 passing JVM tests.
  - **Fix B/C (`brightness_plus_ridge_b_tnorm`) HELD as requested:** Ready in `ml-python/magnet_word_eval.py` (`pull_and_eval.ps1 -RunMagnetEval`). Currently scores **`46.9%` Top-1 (`+7.4 pts`) / `77.8%` Top-3 (`+3.7 pts`)** and cuts `pain` false Top-1s `7 -> 3` (details in `docs/MAGNET_WORD_ANALYSIS.md`).
- **3. PITCH DECK, DEMO SCRIPT & JUDGE Q&A READY (0 Banned Words Verified by `demo_preflight.py`):**
  - `docs/DEMO_SCRIPT_3MIN.md` (timed 3:00 `"I need blanket"` script with fallbacks)
  - `docs/PITCH_CHEATSHEET.md`, `docs/DEMO_RUNBOOK.md`, `docs/JUDGE_QA_BRIEF.md` (16 tough clinical/ML/gaze/privacy Q&As)
  - **4 Keynote-Grade 16:9 Nano Banana Pitch Slides:** `docs/ui-mockups/PITCH_VISUALS.md` (`pitch_architecture_diagram.png`, `pitch_centre_rearm_diagram.png`, `pitch_learning_curve_slide.png`, `pitch_elderly_icu_ergonomics.png`).
- **4. YOUR 02:30 IST ACTION CHECKLIST TO TAG `v1.0-core-demo`:**
  1. **Prep `RMX3392`:** Charge phone (`> 30%`; was 10% last check) and **turn media speaker volume UP** (was muted).
  2. **Pick UI Mockup:** Open `docs/ui-mockups/index.html` (or PNGs in `docs/ui-mockups/README.md`) and tell Neon **Option A, B, or C** (~5 min to restyle `LazarusTheme.kt` + rebuild APK).
  3. **Install Rebuilt Debug APK** (`android/app/build/outputs/apk/debug/app-debug.apk` — built & verified tonight with all VSR/OOV/Undo/Vision fixes!) and run `python android/scripts/demo_preflight.py --serial EILZRCFQLZIZ6H6P --apk android/app/build/outputs/apk/debug/app-debug.apk`.
  4. **Optional Extra Takes (~5 takes each):** Record `need, call, light, cough, blanket, you, chest, better` on `RMX3392`, then run `.\android\scripts\pull_and_eval.ps1 -Serial EILZRCFQLZIZ6H6P -User vivek -OutDir "$env:TEMP\lazarus-eval-0230" -OnnxPath "android\app\src\main\assets\models\vsr_encoder_int8.onnx" -RunMagnetEval` to compare Baseline vs Brightness-only vs Brightness+Ridge+B_TNorm and decide whether to port Fix B/C.
  5. **Enroll Train Clips** (Settings -> Enroll Recorded Train Clips — idempotent!).
  6. **Live Gaze Benchmark (`RMX3392`):** `python android/scripts/gaze_accuracy_test.py --serial EILZRCFQLZIZ6H6P --mode both` (30-pick + 2-min Midas Touch 0-FP check).
  7. **Finish Line (3x Consecutive Airplane Mode Runs of Gates 1–8):** Turn ON Airplane Mode, run `python android/scripts/run_finish_line_3x.py --serial EILZRCFQLZIZ6H6P --out-dir "$env:TEMP\lazarus-finish-line"`.
  8. **Log final gaze & 3x numbers -> Tag `v1.0-core-demo` -> STOP for your explicit OK** before any `feat/advanced-mode` stretch work!

---

> **BOSS HANDOVER NOTE (5-MINUTE TAKEOVER):**
> - **Current Swarm Boss:** `vivek-pc/neon` (Boss Backup Order: `vivek-pc/neon -> utkarsh-pc/utkarsh-neon -> utkarsh-pc/claude -> vivek-pc/claude` last-resort failover ONLY; never use `vivek-pc/claude` as a worker; never use any Astra model).
> - **Phones:** Vivek's `RMX3392` (`EILZRCFQLZIZ6H6P`, USB on `vivek-pc`) = demo phone / Vivek's face. Utkarsh's `RMX5108` (`VCU4AAP7KVN7FQGQ`, USB on `utkarsh-pc`).
> - **Hard Rules:** Never commit `.task`, `.onnx`, or raw face recordings (recordings stay at `%TEMP%\lazarus-vivek-eval-20261211\`); never fabricate metrics; never use `"first"`, `"world's first"`, `"novel"`, or `"breakthrough"`; prototype tested on healthy volunteers, not a medical device; Emergency card speaks immediately on tap/dwell (SOS bar only opens Emergency menu); Word Mode NEVER auto-speaks (explicit Speak tap/chip only); Top-1 Centre, Top-2 Left, Top-3 Right; Look Up = Retry; **Centre Re-Arm Rule (`900 ms`)** locked.

---

## 1. Current Status — Verified on `main` (Dec 12, 2026 00:25 IST)

- **All 7 Android modules verified & green on `main`:**
  - `:core-contracts` *(locked)*: `VisionContracts`, `GazeContracts` (`900 ms` Centre Re-Arm), `VsrContracts` (`768-D`, `T=29`), `StateContracts`.
  - `:core-vision`: `FaceLandmarkerEngine` (verified live on `RMX3392`: `24.9–27 fps` GPU, `22–27 ms` median), `MouthRoiExtractor`, `ArticulatoryExtractor`, `VisualVad`, plus NaN/degenerate-hardened `GazeRawExtractor`, `OneEuroFilter`, `LoadGovernor`.
  - `:core-gaze`: `GazeSelectorImpl` (5s calib, blink gate, L/C/R/Up dwell, **Centre Re-Arm Rule**, Speak chip, double-blink).
  - `:core-lm`: `IcuNgramLm` (Add-k trigram/bigram/unigram, 40 canonical ICU seeds, online inc + exact Undo dec).
  - `:core-vsr`: `OnnxVisualEncoder` (CPU EP default `317.3 ms`, per-clip brightness norm + exact half-up frame resampling), `ArticulatoryDtwMatcher`, `PersonalClassifier` (full-vocab `shortlistK = active.size`, `80/20` Hybrid), `OovRejectionGate` (calibrated `0.849 / 0.877 / 0.993` + Engine B margin fix), Room `LazarusDao`/`LazarusDatabase`/`PersonalizationRepository`, `WordVsrEngineImpl`.
  - `:app`: Full Steps 4–7 `MainActivity` + FIFO-serialized `LazarusViewModel` (P1 Confirm/Undo race fixed) + `OfflineTtsManager` (24 verified audible EN/HI/KN WAVs) + `RecorderScreen` + `HeroWordModeWidgets` + `EmergencyMenuScreen` + `CalibrationProfileStore` + `GazeTelemetryLogger` + `RecordedClipEnroller`.
  - `ml-python/` & `android/scripts/`: Full parity evaluation, 3-way `magnet_word_eval.py`, `learning_curve_eval.py`, `sentence_lm_eval.py`, `vocab_and_oov_advisor.py`, `check_android_parity.py`, `pull_and_eval.ps1`, `demo_preflight.py` (with pitch-hygiene, offline-HTML, volume & Airplane checks), `gaze_accuracy_test.py`, `run_finish_line_3x.py`, `run_onnx_bench_adb.py`.

---

## 2. Real Measured Numbers — Vivek's Face on `RMX3392` (Android 14)

### A. Real Held-Out Lip-Reading Evaluation (321 Real Clips on `RMX3392`, 40 Core Words, No LM Unless Noted)
*Dataset stored outside git (`%TEMP%\lazarus-vivek-eval-20261211\vivek`): **200 Train** (5 takes × 40 words), **81 Test**, **40 OOV**. Audit: **40/40 healthy**. INT8 vs FP32 real-clip parity (`check_android_parity.py`, `clip_meanshift`): **`cosine = 0.997776`**, `max_abs_diff = 0.011266`, `norm = 1.000000`, `+20` brightness shift invariance **PASS**.*

| Configuration | Vocab | Test Clips | Top-1 | Top-3 | OOV Rejection (at FR) | Status |
|---|---|---:|---:|---:|---|---|
| Old Kotlin bug (`shortlistK=15` + `clip_meanshift`) | 40 | 81 | 40.7% | **63.0%** | 37.5% @ 19.8% FR | **FIXED** (`+12.3 pts` T3 recovered) |
| Baseline fixed-mean `0.421` — Engine A | 40 | 81 | 40.7% | 69.1% | 37.5% @ 9.9% FR | Superseded |
| Baseline fixed-mean `0.421` — Hybrid 80/20 | 40 | 81 | 39.5% | 74.1% | 45.0% @ 9.9% FR | Superseded |
| **Shipped `clip_meanshift` — Engine A** | **40** | **81** | **42.0%** | **75.3%** *(+6.2 pts)* | **42.5% @ 9.9% FR** (`tau=0.848`) *(47.5% full gate)* | **SHIPPED** |
| **Shipped `clip_meanshift` — Engine B (DTW)** | **40** | **81** | **18.5%** | **34.6%** | 22.5% @ 8.6% FR (`tau=0.993`) | **SHIPPED** |
| **Shipped `clip_meanshift` — Hybrid 80/20 (full DTW)** | **40** | **81** | **40.7%** | **75.3%** *(+1.2 pts vs base; +12.3 vs old k=15)* | **42.5% @ 9.9% FR** (`tau=0.877`) *(47.5% full gate)* | **SHIPPED** |
| Shipped `clip_meanshift` — Priority-25 (within 40-way ranking) | 25/40 | 50 | **44.0%** | **78.0%** | — | **SHIPPED** |
| Shipped `clip_meanshift` + ICU N-gram LM *(264 canonical seed combos)* | 40 | 812 occ. | **81.5%** *(+48.8 pts)* | **86.7%** *(+27.1 pts)* | Sentence Top-3 pass: `20.8% -> 63.6%` | **SHIPPED** |
| Candidate Fix B/C: `brightness_plus_ridge_b_tnorm` (`lambda=0.05` Train-LOOCV) | 40 | 81 | **46.9%** *(+7.4 pts)* | **77.8%** *(+3.7 pts)* | `pain` FP cut `7 -> 3` | **HELD for 02:30** (`magnet_word_eval.py`) |

*(Transparency note: Under earlier scratch `half-even` `np.rint` + float64 mean, `clip_meanshift` Hybrid scored `79.0%` (`+4.9 pts`); exact unified Android/Python `half-up` float32 parity scores `75.3%` (`+1.2 pts` vs fixed-mean baseline, `+6.2 pts` on Engine A, `+12.3 pts` vs old `shortlistK=15`). Full breakdown in `docs/MAGNET_WORD_ANALYSIS.md`.)*

### B. Real 1-to-5-Shot Personalization Learning Curve (Engine A, `clip_meanshift`, 81 Held-Out Test Clips, 40 Words)
| Enrolled Takes / Word | Top-1 | Top-3 | Mean Correct Rank |
|---:|---:|---:|---:|
| 1 take | 28.4% | 42.0% | 10.58 |
| 2 takes | 33.3% | 53.1% | 7.04 |
| 3 takes | 35.8% | 56.8% | 5.41 |
| 4 takes | 35.8% | 70.4% | 4.85 |
| **5 takes** | **42.0%** | **75.3%** | **4.59** *(+33.3 pts Top-3)* |

*(Fixed-mean baseline 1->5 shot curve for reference: `43.2% -> 51.9% -> 60.5% -> 66.7% -> 69.1%`, `+25.9 pts`.)*

### C. Real On-Device Performance (`RMX3392`, Android 14, Dimensity 920)
| Metric | Measured Value | Condition |
|---|---|---|
| Cold launch `WaitTime` (Integrated Steps 4–7 APK) | **`2,509 ms`** (`TotalTime 2,494 ms`) | `adb shell am start -W --ez skip_calib true`, `RMX3392` |
| MediaPipe FaceLandmarker GPU live throughput | **`24.9–27 fps`** (`22–27 ms` median, `34–35 ms` p90) | `RMX3392` live front cam, `480×640` upright |
| Built-sentence offline Android TTS (`"I need water"`) | **`145 ms`** to `onStart`, 0 errors | `en-IN` offline on `RMX3392` |
| Offline Emergency WAV playback (EN/HI/KN) | **0 errors** across EN/HI/KN `P02` | 24 bundled Piper/MMS WAVs via `AudioTrack` |
| **ONNX INT8 Encoder (CPU EP 4T — default)** | **Median `317.3 ms`**, Mean `321.5 ms`, P90 `394.6 ms` (`min 213.1 ms`, `dim=768`, `norm=1.000000`) | `run_onnx_bench_adb.py`, 20 runs on `RMX3392` |
| ONNX INT8 Encoder (XNNPACK EP 4T — rejected) | Median `413.2 ms`, Mean `426.6 ms`, P90 `513.0 ms` (`+95.9 ms` slower on QLinear/ConvInteger) | 20 runs on `RMX3392` — default kept `useXnnpack=false` |
| Live Gaze 30-pick accuracy & 2-min 0-FP Midas check | *Pending 02:30 live run with Vivek on `RMX3392`* | `gaze_accuracy_test.py --serial EILZRCFQLZIZ6H6P --mode both` |
| Finish Line 3x Consecutive Airplane Mode Run | *Pending 02:30 live run with Vivek on `RMX3392`* | `run_finish_line_3x.py` before tagging `v1.0-core-demo` |

---

## 3. Open Problems & Notes for 02:30 IST
1. **Live phone sign-offs still pending (by design while Vivek sleeps):** Live 30-pick gaze accuracy, 2-minute Midas Touch check, arbitrary Kannada Word Mode offline TTS pack check on `RMX3392`, and 3x consecutive Airplane Mode Finish Line runs.
2. **Stale `vivek-pc` swarm queue items (`8891`, `e45a`, `abba`, `b47c`, `67f2`):** `vivek-pc` swarm watchdog restarted the listener every ~10m during slow GitHub backoffs overnight. All five pieces were completed cleanly on `utkarsh-pc` / orchestrator and are ALREADY merged & verified on `main` — if any of those old `vivek-pc` branches ever surface in `WAITING REVIEW`, simply `swarm reject` them as superseded.
3. **Vertical layout budget note (`docs/ui-mockups/ACCESSIBILITY_AND_TOKENS.md`):** On 1080×2400 density-3 screens (`800 dp` tall), applying `64 dp` card/bar heights across all Word Mode rows leaves tight room around the camera preview; keep the locked layout proportions when applying the chosen Option A/B/C theme palette into `LazarusTheme.kt`.
