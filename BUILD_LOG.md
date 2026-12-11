# Lazarus Build Log & Swarm Boss Handover (Epoch 8 — Dec 11, 2026 21:20 IST)

> **BOSS HANDOVER NOTE (READ FIRST — 5-MINUTE TAKEOVER):**
> - **Current Swarm Boss:** `vivek-pc/neon` (epoch 8, ~86% Gemini 5h quota remaining, resets `01:49 IST` Dec 12).
> - **Boss Backup Order:** `vivek-pc/neon → utkarsh-pc/utkarsh-neon → utkarsh-pc/claude → vivek-pc/claude` (last resort boss failover ONLY; never use `vivek-pc/claude` as a worker; never use any Astra model).
> - **Phones (Authorized & Online):**
>   - **Vivek's Demo Phone (CONNECTED & AUTHORIZED):** Realme 9 Pro+ `RMX3392` (Android 14, Dimensity 920), serial `EILZRCFQLZIZ6H6P` (USB on `vivek-pc`). ALL lip accuracy, learning, and pitch numbers MUST come from Vivek's face on `RMX3392`.
>   - **Utkarsh's Phone:** `RMX5108`, serial `VCU4AAP7KVN7FQGQ` (USB on `utkarsh-pc`, reachable via `adb -H 100.68.32.39 -P 5037 -s VCU4AAP7KVN7FQGQ`).
> - **Hard Rules:**
>   1. **NEVER commit `.task`, `.onnx`, or raw face recordings** to git. Pulled recordings stay strictly outside the repo (`%TEMP%\lazarus-vivek-eval-20261211\`).
>   2. **NEVER fabricate metrics** or claim phone runs that didn't happen. Separate JVM simulation vs real phone measurements clearly.
>   3. **Pitch rules:** Never use `"first"`, `"world's first"`, `"novel"`, or `"breakthrough"`. Prototype tested on healthy volunteers, not a medical device.
>   4. **Locked Product Decisions:** Emergency card speaks immediately on tap / full dwell (SOS bar only opens Emergency menu); Word Mode NEVER auto-speaks on word pick (explicit Speak tap or gaze Speak chip only); Top-1 Centre, Top-2 Left, Top-3 Right; Look Up = Retry; **Centre Re-Arm Rule** (`900 ms` settle grace / glance-away arming) mandatory.
>   5. **Finish Line Tagging:** Do NOT start stretch work (`feat/advanced-mode`) until all 8 Finish Line gates pass on `RMX3392` in Airplane Mode (3 consecutive runs, 0 crashes), `BUILD_LOG.md` has all real measured numbers, `main` is tagged `v1.0-core-demo`, and Vivek gives explicit OK.

---

## 1. Current Status — Where We Are Right Now

### Done & Verified on `main` + `RMX3392`
- **All 7 Android modules fully implemented, unit-tested, and integrated in `MainActivity.kt`:**
  - **`:core-contracts`** *(locked)*: `VisionContracts.kt`, `GazeContracts.kt` (Centre Re-Arm `900 ms`), `VsrContracts.kt` (`768-D`, `T=29`), `StateContracts.kt`.
  - **`:core-vision`**: `FrontCameraView`, `FaceLandmarkerEngine`, `OneEuroFilter`, `LoadGovernor`, `MouthRoiExtractor` (`0.78` scale), `ArticulatoryExtractor` (128-D), `VisualVad` (5f pre-roll), `GazeRawExtractor`. **Verified live on `RMX3392`**: `24.9–27 fps` GPU, `22–27 ms` median.
  - **`:core-gaze`**: `GazeSelectorImpl.kt` (5s calib, blink gate, L/C/R/Up dwell, **Centre Re-Arm Rule**, Speak chip, double-blink) — **34/34 `:core-gaze:test` PASS** (JVM; live phone gaze test next!).
  - **`:core-lm`**: `IcuNgramLm.kt` (Add-k trigram/bigram/unigram, 40 canonical ICU seeds, online inc + exact Undo dec) — **`:core-lm:test` PASS**.
  - **`:core-vsr`**: `ArticulatoryDtwMatcher`, `PersonalClassifier` (**calibrated `80/20` Hybrid A+B**), `OovRejectionGate` (**calibrated on Vivek's 321 real clips**: `tauSimA=0.840`, `tauSimB=0.990`, `tauSimHybrid=0.868`, `tauMinMargin=0.002`, `tauTop3SoftmaxMass=0.08`), `OnnxVisualEncoder` (**optional XNNPACK EP + CPU fallback + configurable threads**), `OnnxBenchmarkRunner`, `LazarusDao`, `LazarusDatabase`, `PersonalizationRepository` (Room + InMemory + atomic Undo + idempotent `clearSeedExemplars`), `WordVsrEngineImpl`.
  - **`:app`**: `MainActivity.kt` (full Steps 4–7 integration: `LazarusRuntime`, `ModeFrameRouter`, `DiagnosticsHost`, `LaunchOptions`, Hero `WordModeScreen`, hands-free `EmergencyMenuScreen`, `RecorderScreen`, idempotent seed re-enrollment), `VocabRepository` (all 40 canonical seeds in EN/HI/KN — 120/120 tested!), `OfflineTtsManager` (24 bundled EN/HI/KN WAVs + offline Android TTS), `ClipRecordingStore` (`encodeDefaults=true`), `RecordedClipEnroller` (clean `CORE_25_WORD_IDS` strictly inside `core_40_words`), `CalibrationProfileStore`, `GazeTelemetryLogger`, `LazarusViewModel` (`LazarusStateController`), `HeroWordModeWidgets`, `GazeCalibrationOverlay`, `DemoDiagnosticsSheet`, `EmergencyGazeHelper`, `EmergencyGazeDriver`, `LazarusHeader`.
  - **`ml-python/` & `android/scripts/`**: `eval_suite.py`, `check_android_parity.py`, `vocab_and_oov_advisor.py`, `learning_curve_eval.py`, `recording_audit.py`, `sentence_lm_eval.py`, `pull_and_eval.ps1`, `metrics_report_harness.py`, `run_onnx_bench_adb.py`, `compare_onnx_bench.py`, `gaze_accuracy_test.py`, `demo_preflight.py`, `smoke_e2e_core.py`, `run_finish_line_3x.py`, `docs/DEMO_RUNBOOK.md`.
- **Integrated APK Verified Live on `RMX3392` (`EILZRCFQLZIZ6H6P`):**
  - `demo_preflight.py --repo-only --apk`: **PASS** (0 tracked binaries, 40/60/8/40 vocab, 24 non-empty WAVs, `.task` & `.onnx` uncompressed `ZIP_STORED`).
  - Cold launch on `RMX3392` (`--ez skip_calib true`): `TotalTime=2494 ms`, `FaceLandmarkerEngine initialized delegate=GPU ready=true`, Hero Word Mode rendering at **`GPU 27 fps · 27 ms`**, zero crashes/errors.
  - Real on-device ONNX INT8 benchmark (`run_onnx_bench_adb.py`, CPU EP `threads=4`): **`317.3 ms` median / `321.5 ms` mean / `394.6 ms` p90** (`dim=768`, `norm=1.000000`). **Next:** rebuild with newly merged XNNPACK EP + calibrated `OovThresholds` + `80/20` hybrid and re-benchmark on `RMX3392`!

---

## 2. Real Measured Numbers — Vivek's Face on `RMX3392` (Android 14)

### A. Real Held-Out Lip-Reading Evaluation (321 Real Clips on `RMX3392`)
*Dataset pulled outside repo (`%TEMP%\lazarus-vivek-eval-20261211\vivek`): **200 Train** (5 takes × 40 words), **81 Test** (2–3 takes × 40 words), **40 OOV** (36 unseen words + 4 still/blink controls). Audit: **40/40 words healthy, 0 corrupt/dark/flat clips**. ONNX INT8 vs FP32 real-clip parity (`check_android_parity.py`): `cosine = 0.997415`, `max_abs_diff = 0.011314`, `norm = 1.000000` (**PASS**).*

| Model / Configuration | Vocab Size | Held-Out Test Clips | Top-1 Accuracy | Top-3 Accuracy | OOV Rejection (at FR) |
|---|---|---:|---:|---:|---|
| Engine A (`vsr_encoder_int8.onnx`, 768-D, no LM) | 40 words | 81 | **40.7%** | **69.1%** | 37.5% @ 9.9% FR (`tau=0.844`) |
| Engine B (Sakoe-Chiba DTW, 128-D, no LM) | 40 words | 81 | **18.5%** | **34.6%** | 22.5% @ 8.6% FR (`tau=0.993`) |
| Hybrid A+B (65/35, no LM) | 40 words | 81 | **42.0%** | **71.6%** | — |
| **Hybrid A+B (80/20, calibrated, no LM)** | **40 words** | **81** | **39.5%** | **74.1%** | **45.0% @ 9.9% FR** (`tau=0.868`) / **62.5% @ 13.6% FR** (`tau=0.890`) |
| **Hybrid A+B (80/20, calibrated, no LM)** | **25 words (`Core-25`)** | **50** | **54.0%** | **80.0%** | **42.5% @ 8.0% FR** / **50.0% @ 14.0% FR** |
| Hybrid A+B + ICU N-gram LM *(canonical seed sentences, 264 combos)* | 40 words | 264 combos | **76.6%** *(+39.4 pts)* | **87.2%** *(+31.5 pts)* | Full-sentence Top-3: `17.4% → 65.2%` (`"i need blanket"`: `0/8 → 8/8`) |

### B. Real 1-to-5-Shot Personalization Learning Curve (Engine A, 81 Held-Out Test Clips, 40 Words)
| Enrolled Takes / Word | Top-1 | Top-3 | Mean Correct Rank |
|---:|---:|---:|---:|
| 1 take | 27.2% | 43.2% | 10.54 |
| 2 takes | 32.1% | 51.9% | 7.07 |
| 3 takes | 33.3% | 60.5% | 5.30 |
| 4 takes | 37.0% | 66.7% | 4.88 |
| **5 takes** | **40.7%** | **69.1%** | **4.63** *(+25.9 pts Top-3)* |

*Standout real recovery examples (rank from 1→5 takes): `worse` (`25→5→1→1→1` and `29→8→2→1→1`), `family` (`37→2→1→2→1`), `medicine` (`38→5→2→2→1`).*

### C. Real On-Device Performance (`RMX3392`, Android 14)
| Metric | Measured Value | Condition |
|---|---|---|
| Cold launch `WaitTime` (Integrated Steps 4–7 APK) | **`2,509 ms`** (`TotalTime 2,494 ms`) | `adb shell am start -W --ez skip_calib true`, `RMX3392` |
| MediaPipe FaceLandmarker GPU live throughput | **`24.9–27 fps`** (`22–27 ms` median, `34–35 ms` p90) | `RMX3392` live front cam, `480×640` upright |
| Built-sentence offline Android TTS (`"I need water"`) | **`145 ms`** to `onStart`, 0 errors | `en-IN` offline on `RMX3392` |
| Offline Emergency WAV playback (EN/HI/KN) | **0 errors** across EN/HI/KN `P02` | 24 bundled Piper/MMS WAVs via `AudioTrack` |
| **ONNX INT8 Encoder (`vsr_encoder_int8.onnx`, CPU EP 4T — default)** | **Median `317.3 ms`, Mean `321.5 ms`, P90 `394.6 ms`** (`min 213.1 ms`, `max 456.0 ms`, `dim=768`, `norm=1.000000`) | `run_onnx_bench_adb.py`, 20 runs on `RMX3392` |
| ONNX INT8 Encoder (`vsr_encoder_int8.onnx`, XNNPACK EP 4T — tested & rejected) | Median `413.2 ms`, Mean `426.6 ms`, P90 `513.0 ms` (`+95.9 ms` slower on QLinear/ConvInteger INT8) | `run_onnx_bench_adb.py`, 20 runs on `RMX3392` — reverted default `useXnnpack=false` |
| Live Gaze 30-pick accuracy & 2-min 0-FP Midas check | *Pending live run with Vivek on `RMX3392`* | `gaze_accuracy_test.py --serial EILZRCFQLZIZ6H6P --mode both` |
| Finish Line 3× Consecutive Airplane Mode Run | *Pending live run with Vivek on `RMX3392`* | Gates 1–8 on `RMX3392` before tagging `v1.0-core-demo` |

---

## 3. In-Flight Tasks & Remaining Critical Path

### Currently Running on Swarm
- `t261211-2114-c7d3` (`utkarsh-pc/codex-terra`): `FinishLineFlowSimulationTest.kt` (full JVM end-to-end state machine + VSR + LM + Gaze simulation).
- `t261211-2116-0a6d` (`utkarsh-pc/codex-sol`): Python regression tests for omitted `meta.json` defaults (`ml-python/`).
- `t261211-2116-fb44` (`utkarsh-pc/utkarsh-neon`): Peer code review of `MainActivity.kt` + Hero Word/Emergency UI audit & polish.
- `t261211-2117-281e` (`vivek-pc/codex-terra`): `:core-lm` Finish Line demo sentences & Undo unit tests.
- `t261211-2117-e520` (`vivek-pc/codex-sol`): `:core-gaze` Finish Line scenarios & Centre Re-Arm stress tests.

### Remaining Critical Path to `v1.0-core-demo`
1. **Rebuild & Reinstall Calibrated + XNNPACK APK on `RMX3392`:** Run full Gradle test suite (`:core-vision:test :core-gaze:test :core-lm:test :core-vsr:test :app:testDebugUnitTest :app:assembleDebug`), install on `RMX3392`, re-run `run_onnx_bench_adb.py` (compare XNNPACK vs CPU EP), and run `run_finish_line_3x.py` smoke check.
2. **Decide 40 vs 25 Words WITH VIVEK:** Core-40 (`74.1%` isolated Top-3 / `87.2%` LM-assisted) vs Core-25 (`80.0%` isolated Top-3 before LM); both toggleable in Diagnostics.
3. **Enroll Vivek's 200 Train Clips on `RMX3392`** (Settings → Enroll Recorded Train Clips — now idempotent via `clearSeedExemplars`).
4. **Live Gaze Test + All 8 Finish Line Gates in Airplane Mode on `RMX3392`** (3 consecutive crash-free runs).
5. **Log Final Numbers, Tag `v1.0-core-demo`, and STOP for Vivek's Explicit OK** before any stretch work on `feat/advanced-mode`.

---

## 4. Stack & Versions (Phone-Proven on `RMX3392`)
Gradle `9.6.0` (JDK 25) · AGP `9.4.0` · Kotlin `2.2.10` · `compileSdk 37 (37.0)` · `minSdk 28` · Compose BOM `2026.02.01` · CameraX `1.6.2` · MediaPipe `tasks-vision:1.2.0` (`noCompress += "task"`) · ONNX Runtime Android `1.32.0` (`arm64-v8a`, `noCompress += "onnx"`) · Room `2.8.5` + KSP `2.3.15` · OkHttp `4.12.0` · Kotlinx Serialization `1.8.1`.

## 5. Open Problems
1. **Offline arbitrary Kannada sentences in Word Mode** still need the `kn-IN` Google Speech offline pack on `RMX3392` (`isLanguageAvailable=1` unverified offline); **Emergency Kannada works 100% offline** via bundled MMS WAVs (`clips/kn/P01..P08.wav`).
2. **ONNX INT8 CPU latency (`317 ms` median)** is slightly above our `<250 ms` ideal target; testing newly merged XNNPACK EP next (and FP32 if needed).
3. **Live Gaze & 3× Airplane Mode Finish Line verification on `RMX3392`** are the final remaining live gates before tagging `v1.0-core-demo`.
