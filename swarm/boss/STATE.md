# Lazarus Build Log & Orchestrator Handover

**Active Branch:** `main` (working clone `D:\projects\Lazarus-app`; `build/app` Steps 1–2 merged at `be9800a`)
**Swarm Boss:** `vivek-pc/neon` (epoch 2) | **Backup Order:** `vivek-pc/neon, utkarsh-pc/claude, utkarsh-pc/codex-sol` *(never `vivek-pc/claude`, never `*astra*`; `utkarsh-pc/neon` not registered on `utkarsh-pc` yet)*
**Phones:**
- Vivek demo phone: Realme 9 Pro+ `RMX3392` (`EILZRCFQLZIZ6H6P`, Android 14) on `vivek-pc` (`100.89.161.1:5037`) — **ALL lip accuracy / learning / pitch metrics MUST use Vivek's face on this phone.**
- Utkarsh phone: `RMX5108` (`VCU4AAP7KVN7FQGQ`) on `utkarsh-pc` (`100.68.32.39:5037`) — UI & gaze checks.

---

## 1. Current Status & Finish Line Checklist (Core on `RMX3392` in Airplane Mode)

| # | Core Gate Item | Status | Owner |
|---|---|---|---|
| 0 | Step 3 Data Recorder (`RecorderScreen` + `ClipRecordingStore`) | **DONE & VERIFIED ON `RMX3392`** (`1827 ms` cold launch, MediaPipe GPU live) | Orchestrator (`vivek-pc/neon`) |
| 1 | 5 s gaze calibration | `GazeSelectorImpl` **MERGED** (`34/34` `:core-gaze:test` pass; Centre Re-Arm + 10×2-min 0-FP sim); phone calib test pending integration | `utkarsh-pc/claude` |
| 2 | Emergency card speaks offline on tap / full dwell (EN/HI/KN) | Tap **DONE on `RMX3392`** (24 Piper/MMS WAVs); `EmergencyGazePager` **MERGED** (8/8 tests) | Done (tap+pager) / wiring next |
| 3 | Word mode: `"I" -> "need" -> "blanket"`, Top-3 (Top-1 centre), gaze + Centre Re-Arm Rule, N-gram LM, explicit Speak chip | ALL core modules **MERGED** (`WordVsrEngineImpl`, `LazarusStateController`, `GazeSelectorImpl`, `IcuNgramLm`, `HeroWordModeWidgets`, `GazeCalibrationOverlay`, `CalibrationProfileStore`, `GazeTelemetryLogger`, `DemoDiagnosticsSheet`); final `WordModeScreen`/`EmergencyMenuScreen` wiring running -> `MainActivity.kt` next | Orchestrator |
| 4 | Learning loop: "Learning your lips" meter rises & hard word becomes right | `WordVsrEngineImpl` + Room + Prototype + `LearningLipsMeterCard` **MERGED** (`:core-vsr:test` pass); phone test next | Orchestrator |
| 5 | Safety: OOV word -> `"Not sure, try again"`, nothing spoken | `OovRejectionGate` + `WordVsrEngineImpl` + `NotSureRejectionBanner` **MERGED**; phone test next | Orchestrator |
| 6 | Undo removes last pick & reverts learning + LM counts | `WordVsrEngineImpl` + Room + `IcuNgramLm` + `LazarusStateController` Undo **MERGED**; 40-word stress test running | `vivek-pc/codex-luna` |
| 7 | Closer: Emergency phrase speaks in Hindi & Kannada offline | **DONE on `RMX3392`** (verified `P02` EN/HI/KN WAVs) | Done |
| 8 | 3 consecutive full runs (1–7) on `RMX3392` in Airplane Mode, 0 crashes + tag `v1.0-core-demo` | Pending integration | Orchestrator |

---

## 2. Dependency Graph & Parallel Work Split (Batch 1 + Backlog)

**Critical Path:** Step 3 Data Recorder (`vivek-pc/neon` hands-on) → Vivek's recording session on `RMX3392` → `eval_suite.py` real accuracy + 40 vs 25 vocab decision WITH VIVEK → Integration & E2E on `RMX3392` → Tag `v1.0-core-demo`.

### Batch 1 — Active / Queued Now (Zero File Overlap)
| Track | Worker | Owned Paths (STRICT) | Deliverable |
|---|---|---|---|
| **Step 3 Recorder** | `vivek-pc/neon` (Orchestrator, hands-on) | `android/app/.../data/ClipRecordingStore.kt`, `ui/RecorderScreen.kt`, `MainActivity.kt` | Data Recorder UI + local clip saver (`recordings/<user>/<split>/<word>_repNN_<ts>/`) + test on `RMX3392` |
| **T1 `:core-lm`** | `utkarsh-pc/codex-luna` | `android/core-lm/**` | `IcuNgramLm` (Add-k trigram/bigram/unigram, seeds, online inc + exact Undo dec + tests) |
| **T2 `:core-gaze`** | `utkarsh-pc/claude` | `android/core-gaze/**` | `GazeSelectorImpl` (5s calib, iris+blendshape+yaw, blink gate, Look Up=Retry, **Centre Re-Arm Rule**, 2-min 0-FP test) |
| **T3 `:core-vsr` Engine B + Classifier** | `vivek-pc/codex-sol` *(quota resets 20:17!)* | `android/core-vsr/.../ArticulatoryDtwMatcher.kt`, `PersonalClassifier.kt`, `OovRejectionGate.kt` + tests | Sakoe-Chiba DTW (30×128), 60/40 Prototype+kNN (768-D), A+B Z-score fusion, OOV gate + tests |
| **T4 `:core-vsr` Engine A ONNX** | `vivek-pc/codex-terra` *(quota resets 20:17!)* | `android/core-vsr/.../OnnxVisualEncoder.kt` + `OnnxVisualPreprocessorTest.kt` | 29-frame resampler + 96→88 crop + `(x/255-0.421)/0.165` + ONNX Runtime wrapper (`768-D`) + tests |
| **T5 `:core-vsr` Room DB + Undo** | `vivek-pc/codex-luna` *(quota resets 20:17!)* | `android/core-vsr/.../db/**`, `PersonalizationRepository.kt` + tests | Full Room DAO + Room/InMemory repository + exact 1-step Undo + `LearningMeterStats` + tests |
| **T6 Word Mode Hero UI Widgets** | `utkarsh-pc/codex-sol` | `android/app/.../ui/components/WordModeWidgets.kt`, `CalibrationOverlay.kt` | Dwell-ring Top-3 cards (Centre=Top-1, re-arm hint), NotSure banner, SentenceBar + gaze Speak chip, Sparkline meter, 5s Calibration overlay |
| **T7 Real-Clip Eval Suite** | `utkarsh-pc/codex-terra` | `ml-python/eval_suite.py`, `ml-python/test_eval_suite.py` | Evaluates Android-recorded clips on Engine A (INT8/FP32), Engine B (DTW), A+B fusion; Top-1/Top-3, confusion matrix, OOV calibration |

### Batch 2 — Ready Backlog (Queue immediately as Batch 1 merges)
- **B2-1 (`vivek-pc/codex-sol`):** `WordVsrEngineImpl.kt` + full E2E JVM unit tests (wires T1+T3+T4+T5).
- **B2-2 (`utkarsh-pc/claude`):** `LazarusViewModel.kt` FSM (wires T2+B2-1+TTS; strict mutual exclusion, Centre Re-Arm, explicit Speak only) + FSM unit tests.
- **B2-3 (`vivek-pc/codex-terra`):** On-device ONNX benchmark activity/runner for `RMX3392` (`vsr_encoder_int8.onnx` vs `fp32` 20-run timing + cosine parity).
- **B2-4 (`vivek-pc/codex-luna`):** Emergency Menu gaze dwell support + E2E smoke test script `android/scripts/smoke_e2e_core.py`.
- **B2-5 (`utkarsh-pc/codex-sol`):** Final Hero UI wiring (`WordModeScreen.kt` + `EmergencyMenuScreen.kt`) & UI verification on `RMX5108`.
- **B2-6 (`utkarsh-pc/codex-luna`):** Python-vs-Android mouth crop parity checker (`ml-python/check_android_parity.py`).

---

## 3. Canonical Contracts & Shared Formats (Single Source of Truth)

- **`:core-contracts` (Orchestrator-owned ONLY):** `VisionContracts.kt`, `GazeContracts.kt` (with `centerSettleGraceMs = 900L`, `centerArmed`), `VsrContracts.kt` (`768-D`, `T = 29`), `StateContracts.kt` (approved).
- **Recording Directory Format (`/sdcard/Android/data/com.lazarus.app/files/recordings/<userId>/<split>/<wordId>_rep<NN>_<ts>/`):**
  - `meta.json`: `clip_id, user_id, split, word_id, rep, frame_count, roi_size (96), articulatory_dim (128), start_ms, end_ms, peak_motion_energy, eye_to_mouth_scale_ratio (0.78)`
  - `crops96.bin`: `N * 96 * 96` uint8 bytes (upright, un-mirrored, BT.601 grayscale)
  - `art128.bin`: `N * 128` little-endian float32 (L2-normalized per frame)
  - `mid_96x96.png`: midpoint crop PNG for visual inspection.
- **Locked Decisions:** Emergency single tap/dwell speaks immediately; red SOS bar opens Emergency menu; Word Mode NEVER auto-speaks (only explicit Speak tap or gaze Speak chip when sentence non-empty); Top-1 Centre / Top-2 Left / Top-3 Right; Look Up = Retry; Centre Re-Arm Rule mandatory.

---

## 4. Stack & Versions (Phone-Proven on `RMX3392`)

Gradle `9.6.0` (JDK 25) · AGP `9.4.0` · Kotlin `2.2.10` · `compileSdk 37 (37.0)` · `minSdk 28` · Compose BOM `2026.02.01` · CameraX `1.6.2` · MediaPipe `tasks-vision:1.2.0` (`noCompress += "task"`) · ONNX Runtime Android `1.32.0` (`arm64-v8a`, `noCompress += "onnx"`) · Room `2.8.5` + KSP `2.3.15` · OkHttp `4.12.0` · Kotlinx Serialization `1.8.1`.

---

## 5. Real Measured Numbers (`RMX3392`, Android 14)

| Metric | Measured Value | Scope / Condition |
|---|---|---|
| Cold launch `WaitTime` (Step 1 / Step 2) | `1,609 ms` / `1,496 ms` | `adb shell am start -W`, `RMX3392` |
| Built-sentence Android TTS (`"I need water"`) | `145 ms` to `onStart`, 0 errors | `en-IN-language` on `RMX3392` |
| Offline Emergency WAV playback (EN/HI/KN) | `0` errors across EN/HI/KN `P02` | 24 bundled Piper/MMS WAVs via `AudioTrack` |
| MediaPipe FaceLandmarker GPU throughput | **`24.9 fps`** (out of `24.9` cam fps) | `RMX3392` live front cam, `480×640` upright |
| MediaPipe FaceLandmarker GPU latency | **median `22–27 ms`, p90 `34–35 ms`** | `RMX3392` across 5×5s windows |
| V-VAD silent capture & crop check | 5 auto-clips + 11 crops pulled: upright, un-mirrored | Widened scale ratio `0.55 -> 0.78` (re-check in Step 3) |
| Real VSR Top-1/Top-3 accuracy & ONNX phone ms | *Untested yet* | Measured after Step 3 recording session + Step 5 ONNX |
| Real Gaze 30-pick & 2-min FP test | *Untested yet* | Measured in Step 6 on `RMX3392` |

---

## 6. Review Log & Open Problems

- **Review Round 1 (18:59):** Rejected `t261211-1855-36b7`, `t261211-1855-939f`, `t261211-1855-34fc` (all 3 stopped on stale pre-work gate in `AGENTS.md`/`OPEN_DECISIONS.md`/`README.md` with zero code edits). Cleared gate with Vivek's authorization on `main` and requeued all 3 immediately (`4385 -> vivek-pc/codex-luna`, `3d4a -> vivek-pc/codex-terra`, `ae3a -> utkarsh-pc/codex-terra`).
- **Review Round 2 (19:06):** Merged `t261211-1900-ae3a` (`utkarsh-pc/codex-terra`: `ml-python/eval_suite.py` + `test_eval_suite.py`, 5/5 tests pass, owned paths verified, 0 binaries). Queued `check_android_parity.py + pull_and_eval.ps1` (`t261211-1906-b97b`) to `utkarsh-pc/codex-terra`.
- **Review Round 3 (19:09):** Merged `t261211-1854-857e` (`vivek-pc/codex-sol`: `ArticulatoryDtwMatcher`, `PersonalClassifier`, `OovRejectionGate`, `EngineBClassifierTest`, 20/20 `:core-vsr:test` pass, 39.2 ms synthetic 100-word DTW on JVM, 0 binaries) AND `t261211-1859-3d4a` (`vivek-pc/codex-terra`: `OnnxVisualEncoder`, `OnnxVisualPreprocessor`, `OnnxVisualPreprocessorTest`, `:core-vsr:test` pass, 0 binaries). Immediately queued `OnnxBenchmarkRunner` (`t261211-1909-17c6` -> `vivek-pc/codex-terra`) and `EmergencyGazeHelper + smoke_e2e_core.py` (`t261211-1910-9211` -> `vivek-pc/codex-sol`).
- **Review Round 4 (19:13–19:15):** Merged `t261211-1859-4385` (`vivek-pc/codex-luna`: Room DAO + PersonalizationRepository + atomic Undo, `:core-vsr:test` pass), `t261211-1906-b97b` (`utkarsh-pc/codex-terra`: `check_android_parity.py` + `pull_and_eval.ps1`, 8/8 unittest pass), and `t261211-1909-17c6` (`vivek-pc/codex-terra`: `OnnxBenchmarkRunner` + tests, `:core-vsr:compileDebugKotlin :core-vsr:test` pass). Rejected `t261211-1854-8080` (`utkarsh-pc/codex-luna` `IcuNgramLm` — Gradle hung on `utkarsh-pc` JDK 26 vs JDK 25 daemon + bigram test bug on line 270). Queued: verified `:core-lm` (`8bc7` -> `vivek-pc/codex-luna`), `RecordedClipEnroller` (`e752` -> `vivek-pc/codex-terra`), `vocab_and_oov_advisor.py` (`72ee` -> `utkarsh-pc/codex-terra`), and `metrics_report_harness.py` (`1728` -> `utkarsh-pc/codex-luna`).
- **Review Round 5 (19:18):** Merged `t261211-1854-606d` (`utkarsh-pc/claude`: `GazeSelectorImpl` + `GazeSelectorImplTest`, **34/34 `:core-gaze:test` PASS** — audited Centre Re-Arm Rule + 900 ms settle grace + glance-away arming + jitter protection + Speak chip + 10-seed × 2-min Midas simulation with 0 false positives, 0 binaries) AND `t261211-1913-72ee` (`utkarsh-pc/codex-terra`: `vocab_and_oov_advisor.py` + tests, 4/4 pass). Queued `LazarusViewModel` FSM -> `utkarsh-pc/claude` (`2b69`) and `learning_curve_eval.py` -> `utkarsh-pc/codex-terra` (`20d4`). Added `testImplementation(libs.kotlinx.coroutines.test)` to `:app/build.gradle.kts`.
- **Review Round 6 (19:19–19:23):** Merged `t261211-1913-1728` (`utkarsh-pc/codex-luna`: `metrics_report_harness.py` + tests, 3/3 pass) AND `t261211-1918-20d4` (`utkarsh-pc/codex-terra`: `learning_curve_eval.py` + tests, 7/7 pass, pitch-word guard verified). Queued `run_onnx_bench_adb.py` (`57c1` -> `utkarsh-pc/codex-luna`) and `recording_audit.py` (`eae3` -> `utkarsh-pc/codex-terra`).
- **Review Round 7 (19:29):** Merged 4 tasks: `t261211-1913-8bc7` (`vivek-pc/codex-luna`: `IcuNgramLm` + Undo, `:core-lm:test` PASS), `t261211-1914-e752` (`vivek-pc/codex-terra`: `RecordedClipEnroller` + Core 25 filter, `:app:testDebugUnitTest` PASS), `t261211-1919-57c1` (`utkarsh-pc/codex-luna`: `run_onnx_bench_adb.py`, 5/5 PASS), and `t261211-1923-eae3` (`utkarsh-pc/codex-terra`: `recording_audit.py`, 3/3 PASS). Immediately queued `WordVsrEngineImpl` (`7528` -> `vivek-pc/codex-luna`), `DemoDiagnosticsSheet` (`e5c4` -> `vivek-pc/codex-terra`), `gaze_accuracy_test.py` (`4d82` -> `utkarsh-pc/codex-luna`), `demo_preflight.py` (`5565` -> `utkarsh-pc/codex-terra`). All 7 workers running (0 idle).
- **Review Round 8 (19:36):** Merged 3 tasks: `t261211-1910-9211` (`vivek-pc/codex-sol`: `EmergencyGazePager` 8/8 tests + `smoke_e2e_core.py`), `t261211-1930-4d82` (`utkarsh-pc/codex-luna`: `gaze_accuracy_test.py`, 4/4 PASS), `t261211-1930-5565` (`utkarsh-pc/codex-terra`: `demo_preflight.py`, 10/10 PASS incl. `--repo-only`). Because `utkarsh-pc/codex-sol` (`60bc`) has been stuck at 39m (likely JDK 26 Gradle hang), queued `HeroWordModeWidgets + GazeCalibrationOverlay` (`08d7`) on `vivek-pc/codex-sol` (JDK 25, distinct filenames), plus `sentence_lm_eval.py` (`8c3d`) -> `utkarsh-pc/codex-terra` and `run_finish_line_3x.py` (`355f`) -> `utkarsh-pc/codex-luna`.
- **Review Round 9 (19:38):** Merged `t261211-1930-e5c4` (`vivek-pc/codex-terra`: `DemoDiagnosticsSheet` + `DemoDiagnosticsStateTest`, `:app:compileDebugKotlin :app:testDebugUnitTest` PASS). Rejected & requeued `t261211-1929-7528` (`WordVsrEngineImpl` -> `vivek-pc/codex-luna`, `dc07`) — Gradle didn't run (`ANDROID_HOME` unset) and line 156 had `import org.junit.AssertFalse` typo. Queued `:core-vision` `VisionPipelineUnitTest` (`fce6`) -> `vivek-pc/codex-terra`.
- **Review Round 10 (19:40):** Merged `t261211-1918-2b69` (`utkarsh-pc/claude`: `LazarusStateController` + `LazarusViewModel` + `LazarusViewModelTest`, **31/31 `:app:testDebugUnitTest` PASS** — audited mutual exclusion, Centre Re-Arm `resetDwell()`, zero accidental speech, Speak chip guard, exact Undo, NotSure 1.4s safety, 0 binaries). Queued `CalibrationProfileStore + GazeTelemetryLogger` (`8ad5`) -> `utkarsh-pc/claude`.
- **Review Round 11 (19:46):** Rejected timed-out `t261211-1855-60bc` (45m on `utkarsh-pc/codex-sol`, already superseded by `08d7` on `vivek-pc/codex-sol`). Merged `t261211-1936-355f` (`run_finish_line_3x.py`, 4/4 PASS), `t261211-1936-8c3d` (`sentence_lm_eval.py`, 5/5 PASS), and `t261211-1938-fce6` (`VisionPipelineUnitTest.kt`, `:core-vision:test` PASS). Queued `EmergencyMenuScreen` gaze-bar + `LazarusTopBar` diagnostics gear (`ab8e`) -> `vivek-pc/codex-terra`, `VocabRepositoryTest` (`bb92`) -> `utkarsh-pc/utkarsh-neon`.
- **Review Round 12 (19:51):** Merged ALL 3 remaining core blocks: `t261211-1936-08d7` (`vivek-pc/codex-sol`: `HeroWordModeWidgets` + `GazeCalibrationOverlay`, 12/12 PASS), `t261211-1938-dc07` (`vivek-pc/codex-luna`: `WordVsrEngineImpl`, `:core-vsr:test` PASS), and `t261211-1939-8ad5` (`utkarsh-pc/claude`: `CalibrationProfileStore` + `GazeTelemetryLogger`, 14/14 PASS). Queued final pre-MainActivity polish: `WordModeScreen` Hero wiring -> `vivek-pc/codex-sol`, 40-word `VsrEndToEndStressTest` -> `vivek-pc/codex-luna`, and `LazarusViewModel` calib persistence + `LAZARUS_GAZE` logging -> `utkarsh-pc/claude`. **NEXT CRITICAL ACTION:** As soon as `ab8e` + `WordModeScreen` + `LazarusViewModel` merge (~5 min), wire `MainActivity.kt` (full Steps 4–7 + `--ez run_onnx_bench true`), build APK, and run real ONNX latency benchmark + E2E smoke test on `RMX5108` & `RMX3392`!
- **Open Problems:**
  1. `utkarsh-pc` has JDK 26 installed while `android/gradle/gradle-daemon-jvm.properties` pins JDK 25 -> Gradle hangs on `utkarsh-pc`. Routing Kotlin/Gradle tasks to `vivek-pc` Codex workers (JDK 25, quota resets 20:17!) and Python/ADB/analysis tools to `utkarsh-pc` Codex workers; will verify `utkarsh-pc/claude` (`core-gaze`) & `utkarsh-pc/codex-sol` (`WordModeWidgets`) locally on `vivek-pc` JDK 25 during review!
  2. `utkarsh-pc/neon` is not registered in `swarm/config/machines/utkarsh-pc.json` yet — routed UI widgets to `utkarsh-pc/codex-sol`.
  3. Offline arbitrary Kannada sentences in Word Mode still need `kn-IN` Google Speech offline pack on `RMX3392` (Emergency Kannada works 100% offline via bundled MMS WAVs).
  4. Ready for Vivek's recording session in the live Recorder tab on `RMX3392` whenever ready (40 Core words × 5 Train + 2 Test + OOV).

<!-- SWARM_AUTO_SNAPSHOT -->
## Live Swarm Snapshot (auto-updated on boss switch)
- **Epoch:** 19
- **Current boss:** `utkarsh-pc/utkarsh-neon` (switched from `vivek-pc/neon` at 2026-12-11 23:31:08)
- **Reason:** boss PC vivek-pc down (2m ago)
- **Backup order:** vivek-pc/neon, utkarsh-pc/utkarsh-neon, utkarsh-pc/claude

### Waiting for Review (7)
- `t261211-2243-d685` (utkarsh-pc/codex-luna): UI Mockups (Static Phone-Sized HTML): 3 Self-Contained `390×844` Options in `docs/ui-mockups/` (No Kotlin!)
- `t261211-2249-d2f9` (utkarsh-pc/codex-luna): Audit: Deep End-to-End Finish-Line Safety & Reliability Audit (Read-Only Code Audit -> Report Doc)
- `t261211-2253-9f79` (utkarsh-pc/codex-luna): ML-Python: Align `vocab_and_oov_advisor.py` `PRIORITY_25` With Canonical `CORE_25_WORD_IDS` (`sleep`/`head`)
- `t261211-2318-0229` (utkarsh-pc/claude): Deep Audit: Kotlin vs Python VSR & LM Mathematical Parity Audit (`docs/VSR_PARITY_AUDIT.md`)
- `t261211-2318-8244` (utkarsh-pc/utkarsh-neon): Pitch Deck Visuals (Nano Banana — Docs Only, No Kotlin!): System Architecture & Centre Re-Arm Diagrams
- `t261211-2318-930d` (utkarsh-pc/codex-sol): App Tests: `LaunchOptions` Intent Parsing & Hero Widget Helper Edge-Case Tests (JVM)
- `t261211-2323-7977` (utkarsh-pc/codex-terra): Pitch Prep: Fact-Checked Judge Q&A Rebuttal Guide (docs/JUDGE_QA_BRIEF.md)

### Queued / Running (5)
- `t261211-2241-8891` (vivek-pc/codex-luna): ML-Python: Sync Per-Clip Brightness Norm + 80/20 Hybrid in `eval_suite.py` & `check_android_parity.py`, Re-Score Real 81 Vivek Clips
- `t261211-2241-e45a` (vivek-pc/codex-terra): ML-Python + Docs: Magnet-Word Analysis & 3-Way Comparison Harness (`magnet_word_eval.py`)
- `t261211-2256-65c1` (utkarsh-pc/codex-luna): UI Mockups (Static Phone-Sized HTML): Gaze Calibration & OOV "Not Sure" States Preview (`docs/ui-mockups/states_preview.html`, No Kotlin!)
- `t261211-2256-b374` (utkarsh-pc/codex-luna): App Tests: `CalibrationProfileStore` Recovery & `GazeTelemetryLogger` Contract Parity Tests (JVM)
- `t261211-2323-abba` (vivek-pc/codex-sol): Core-Vision: Harden GazeRawExtractor/OneEuroFilter/LoadGovernor Against NaN & Degenerate Frames + JVM Edge Tests
