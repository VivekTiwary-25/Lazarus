# 07 — Reproducible Hardware Validation, Decision Gates & Risk Register

## 1. Reproducible On-Device Android Validation Suite

Every core claim must be verified on the **actual physical demo Android phone** (never emulator-only) using these 6 reproducible protocols:

### Test 1: Python-vs-Android Preprocessing & Embedding Parity (`P0 — Mandatory`)
- **Procedure:** Load 10 saved `640×480` test frames (captured on demo phone) into both `ml-python/verify_parity.py` and an Android instrumentation test (`ParityInstrumentedTest.kt`). Compare:
  1. Aligned `88×88` float32 normalized mouth tensor: assert `max_abs_diff < 0.02` and `mean_abs_diff < 0.005`.
  2. Exported ONNX `512-D` clip embedding: assert `cosine_similarity > 0.998`.
  3. `128-D` articulatory feature vector: assert `max_abs_diff < 0.01`.
- **Why:** Catches silent RGB/BGR channel swaps, front-camera mirroring bugs, rotation bugs, or normalization drift before wasting hours debugging "low accuracy."

### Test 2: Real Silent-Speech Top-3 & OOV Rejection Benchmark (`P0 — Day-1 Gate`)
- **Procedure:** Run `eval_suite.py` (and on-device replay mode) on the **Fresh Session Test Split** (40 Core words × 2 reps = 80 in-vocab clips + 50 OOV/non-speech clips across 2–3 teammates).
- **Pass Criteria:**
  - Top-3 Recall ≥ **85%** on Core 40 (or ≥ 85% on trimmed Core 25 if pivoted).
  - OOV Rejection Rate ≥ **85%** with In-Vocab False Reject Rate ≤ **10%**.
  - Document exact measured Top-1, Top-3, and confusion pairs (especially `hot/cold`, `no/now`, `want/wait`).

### Test 3: On-Device End-to-End Latency Profiler (`P0 — Real Phone`)
- **Procedure:** Instrument 4 timestamps via `SystemClock.elapsedRealtime()` across 20 live mouthed words on the demo phone:
  - `T_frame`: CameraX frame → MediaPipe + ROI + 128-D extraction (target: **< 33 ms** to sustain ≥25 fps).
  - `T_infer`: VAD end → ONNX Engine A + Engine B + Personal Classifier + LM fusion (target: **< 450 ms**).
  - `T_ui`: Result → Compose Top-3 cards rendered (target: **< 50 ms**).
  - `T_total = T_infer + T_ui` (Go threshold: **≤ 800 ms**).

### Test 4: Eye-Gaze Reliability & Midas-Touch Stress Test (`P0 — Venue Lighting`)
- **Procedure:** Mount phone on stand at 65 cm in the actual demo/hall lighting. Run 5 s calibration.
  - **Part A (Accuracy):** App displays 30 randomized targets (10 Left, 10 Centre, 10 Right). User glances to select each. **Pass:** ≥ **27/30 (90%)** correct on first attempt.
  - **Part B (Zero Accidental Picks):** Enter `GAZE_CONFIRMING` mode with dummy cards; user reads text, blinks normally, and glances briefly away for **2 continuous minutes**. **Pass:** **0 accidental confirmations**.

### Test 5: Online Learning & Undo Integrity Test (`P1`)
- **Procedure:** Pick a word initially ranked #2 or #3. Confirm it twice via gaze; verify `user_exemplars` row count increases by 2, `confirmation_log` increases by 2, prototype changes, and rank improves to #1 on next mouthing. Tap **Undo** twice; verify DB rows and prototype restore bit-for-bit to initial state.

### Test 6: Offline Airplane-Mode & Multilingual TTS Audit (`P0`)
- **Procedure:** Enable **Airplane Mode** (WiFi OFF, Mobile Data OFF). Cold-launch Lazarus. Confirm:
  1. MediaPipe Face Landmarker & ONNX models load from `assets/` with zero network calls.
  2. Emergency phrases speak audibly in `en-IN`, `hi-IN`, and `kn-IN` with zero `FEATURE_NOT_INSTALLED` errors.

---

## 2. Explicit Decision Gates & Fallback Architectures

| Gate | Timing | Pass Condition | Fallback Action if Failed |
|---|---|---|---|
| **Gate 1: VSR Accuracy & Latency** | Dec 11, 16:30 | Core 40 Top-3 ≥ 85% AND phone inference ≤ 600 ms. | **(a)** If ONNX Engine A > 600 ms on phone: switch default to **Engine B (128-D Articulatory DTW + Scratch 1D-TCN)** (<30 ms).<br>**(b)** If Core 40 Top-3 < 85%: prune viseme-colliding words to **Core 25 visually distinct words** and re-test.<br>**(c)** Extreme fallback: **Emergency Phrase Menu (8–12 phrases) + Gaze + Online Learning** is still a complete, shippable product. |
| **Gate 2: Policy Ruling** | Dec 11, Morning | Coordinators approve pretrained feature extractors. | If banned: flip `VsrEngineMode.RULES_SAFE_ARTICULATORY_ONLY` (Engine B only). Zero code rewrite required. |
| **Gate 3: Core Freeze** | Dec 12, Hour 7 | All 6 validation tests pass on `v1.0-core-demo` APK in Airplane Mode. | Do **NOT** start Advanced Mode until Core Freeze is green. Core beats a flaky stretch demo every time. |
| **Gate 4: Advanced Mode Readiness** | Dec 12, Hour 9.5 | USB `adb reverse` sentence mode returns results ≤ 1.5 s with ≥ 75% word accuracy on 10 test sentences. | Keep Advanced Mode off the main demo flow; mention it honestly as *"experimental USB mode under tuning"* and focus pitch time on the rock-solid offline Android Core. |

---

## 3. Comprehensive Technical Risk Register

| ID | Risk | Severity | Likelihood | Mitigation |
|---|---|---|---|---|
| **R1** | **Python vs. Android mouth crop mismatch** (mirroring, rotation, scale) kills Engine A accuracy on phone. | Critical | High | Enforced bit-for-bit ROI contract (Doc 03 §2) + mandatory `ParityInstrumentedTest` (Test 1) + recording directly from the Android app itself. |
| **R2** | **HACK-Z bans pretrained VSR weights** on Dec 11/12. | High | Medium | Dual-Engine Strategy Pattern: Engine B (`128-D` Articulatory DTW + optional scratch `1D-TCN`) uses zero pretrained VSR weights and runs in 13.87 ms. |
| **R3** | **Harsh/dim venue lighting** degrades MediaPipe iris tracking or causes false gaze picks. | High | Medium | Fuse iris ratio + MediaPipe `eyeLookIn/Out` blendshapes + head-yaw compensation + blink freeze; bring a cheap clip-on phone ring light / desk lamp as physical backup; always keep large Tap targets on all 3 cards. |
| **R4** | **V-VAD clips the start/end of words** (especially silent bilabials `p/b/m`). | High | Medium | Maintain a continuous **5-frame (200 ms) circular pre-roll buffer** prepended on VAD trigger + 7-frame post-roll tail + manual "Hold to Mouth" fallback button on UI. |
| **R5** | **Demo phone lacks offline Hindi/Kannada TTS packs** (fails in Airplane Mode). | Medium | High | Pre-download Google Speech Services offline `hi-IN` and `kn-IN` voice packs on Dec 11; verify in Test 6; fallback gracefully to `en-IN` with on-screen Hindi/Kannada text card if a locale is missing. |
| **R6** | **ONNX export of `snv1x_dsmstcn3x` hits unsupported ops** on Android NNAPI. | Medium | Medium | Export with opset 17 standard ops; default Android `OrtSession` to **CPU XNNPACK (4 threads)** first (rock-solid compatibility) and enable NNAPI only if verified faster & numerically identical. |
| **R7** | **`adb reverse` USB cable disconnects** during live Advanced Mode demo. | Medium | Low | Wrap OkHttp WebSocket with auto-reconnect + connection status badge (`USB: Connected / Offline`); if disconnected, seamlessly stay in Offline Core Word Mode with zero crash. |
| **R8** | **Glasses glare** disrupts iris landmarks for a teammate or judge. | Medium | Medium | MediaPipe `eyeLookIn/Out` blendshapes degrade more gracefully than raw iris centers; during live judge trial, offer Tap backup or 5 s recalibration. |
| **R9** | **Merge conflicts across 4 AI coding agents** during the 12-hour sprint. | High | Medium | Strict Gradle multi-module ownership (`:core-vision`, `:core-gaze`, `:core-vsr`, `:core-lm`, `:core-usb`, `:app`) with locked `:core-contracts` DTOs. |
