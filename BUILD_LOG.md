# Lazarus Build Log & 02:30 IST Wake-Up Briefing (Dec 12, 2026)

### Back From Break Summary (05:16 IST — Zero Phone Installs, `main` Untouched)
1. **`release/v1-demo` (`f8e19f4`):** Merged `fix/gaze-calibration-and-zones` + Option A real-glass UI (`EmergencyMenuScreen` keeps Option A clay/glass + 48 dp Look-Up banner / 88 dp L/C/R cards); `282/282` Gradle tests, `50/50` Python tests, `6/6` preflight PASS with bundled models; APK staged at `%TEMP%\lazarus-release-v1-demo-debug.apk` (`168.4 MB`).
2. **`feat/gaze-tuning` (`45baf56`):** Cut `headYawDeg` weight `-0.015f -> -0.003f` and `DEFAULT_PROFILE` horizontal `±0.35f -> ±0.12f`; `215/215` tests (`core-gaze 46`, `core-vision 21`, `app 148`), 10-seed Midas = `0` FP phone-scale (`σ=0.010, offset=±0.018`) / `2` FP high-noise stress (`σ=0.025, offset=±0.05`); `6/6` preflight PASS; APK staged at `%TEMP%\lazarus-feat-gaze-tuning-debug.apk`.
3. **`feat/gaze-practice-mode` (`23e7c5c`):** Standalone in-app "Gaze Practice" from gear sheet (offline TTS prompts, real calibrated `GazeSelectorImpl`, 20 trials + 60 s Midas, saves JSON + `LAZARUS_GAZE_DIAG` to app storage, no laptop needed); `167/167` app tests (19 new), `6/6` preflight PASS; APK staged at `%TEMP%\lazarus-feat-gaze-practice-mode-debug.apk`.
4. **Venue tooling (`feat/gaze-script-improvements` `5a66b89`, `feat/gaze-practice-analyzer` `352d5a7`):** `gaze_accuracy_test.py` dumps `LAZARUS_GAZE_DIAG` before every `logcat -c` and auto-opens Emergency tab (`53/53` tests); added `analyze_gaze_practice.py` log analyzer (`57/57` tests).
5. **Phone-friendly PDF & docs (`docs/pitch-demo-handbook-pdf` `71a14af`, `docs/pitch-order-sync` `700248e`):** 15-page portrait PDF combining 3-min script (`i feel pain -> i want blanket -> call nurse please -> Emergency`), pitch cheatsheet & Judge Q&A with real numbers (`87.7%` Word Top-3 with LM) and 0 banned words at `docs/LAZARUS_DEMO_PITCH_HANDBOOK.pdf` & `%TEMP%\LAZARUS_DEMO_PITCH_HANDBOOK.pdf`.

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
