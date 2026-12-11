# Lazarus Build Log & Swarm Boss Handover (Epoch 3 — Dec 11, 2026 19:57 IST)

> **BOSS HANDOVER NOTE (READ FIRST — 5-MINUTE TAKEOVER):**
> - **Current Swarm Boss:** `utkarsh-pc/claude` (epoch 3 — auto-failed over at 19:56 when `vivek-pc/neon` hit 7% Gemini 5h quota, which resets at 20:49 IST).
> - **Boss Backup Order:** `vivek-pc/neon → utkarsh-pc/utkarsh-neon → utkarsh-pc/claude → vivek-pc/claude (LAST RESORT BOSS FAILOVER ONLY — NEVER use vivek-pc/claude as a worker!)`.
>   - Note: `utkarsh-pc/utkarsh-neon` (`agy/gemini-4-neon-high`, 100% fresh!) is registered in `swarm/config/machines/utkarsh-pc.json` and is in `routing.json` backup order, but is NOT yet listed under `boss_capable` in `utkarsh-pc.json` (`["codex-sol", "claude"]`). To make `utkarsh-pc/utkarsh-neon` boss-capable on `utkarsh-pc`, add `"utkarsh-neon"` to `boss_capable` via `swarm setup` on `utkarsh-pc`.
> - **Operating Rules from Vivek (19:55 IST):**
>   1. **Use `utkarsh-pc/utkarsh-neon` (0% used) & `utkarsh-pc/claude` heavily** for UI, integration, and code reviews.
>   2. **Never touch Vivek's Realme `RMX3392` (`EILZRCFQLZIZ6H6P`)** until Vivek explicitly says it is plugged back in — he is doing the recording/test work himself right now. Use Utkarsh's phone **`RMX5108` (`VCU4AAP7KVN7FQGQ`)** (`adb -s VCU4AAP7KVN7FQGQ` on `utkarsh-pc`, or `adb -H 100.68.32.39 -P 5037 -s VCU4AAP7KVN7FQGQ` from `vivek-pc`) for UI, gaze, and ONNX latency checks!
>   3. **NEVER commit `.task`, `.onnx`, or raw face recordings** to git. NEVER use Astra models. NEVER claim phone tests ran without a phone. NEVER fabricate numbers.
>   4. **Pitch rules:** Never use `"first"`, `"world's first"`, `"novel"`, or `"breakthrough"`. Prototype tested on healthy volunteers, not a medical device.
>   5. **Mandatory Gaze Gate:** Centre Re-Arm Rule is locked (already implemented & 34/34 tested in `GazeSelectorImpl.kt`). Keep it intact during integration!
>   6. **Finish Line Tagging:** Do NOT start stretch work (`feat/advanced-mode`) until all 8 Finish Line gates pass on `RMX3392` in Airplane Mode, `main` is tagged `v1.0-core-demo`, and Vivek gives explicit OK.

---

## 1. IMMEDIATE NEXT ACTIONS FOR NEW BOSS (`utkarsh-pc/claude`)

### Step A — Review & Merge the 5 In-Flight / Waiting Tasks (Next 3–5 Minutes)
Check `swarm tasks` immediately! All 5 tasks are either WAITING REVIEW right now or finishing in <3 minutes:
1. **`t261211-1946-bb92` (`utkarsh-pc/utkarsh-neon`) — WAITING REVIEW RIGHT NOW:** `android/app/src/test/kotlin/com/lazarus/app/VocabRepositoryTest.kt` (owned path only; verify `:app:testDebugUnitTest` passed, 0 binaries -> `swarm merge`).
2. **`t261211-1951-ccf7` (`vivek-pc/codex-sol`) — RUNNING (~5m):** `android/app/src/main/kotlin/com/lazarus/app/ui/WordModeScreen.kt` (wires `HeroWordModeWidgets` + `GazeCalibrationOverlay` + `LazarusUiState` overload; verify `:app:compileDebugKotlin :app:testDebugUnitTest` passed -> `swarm merge`).
3. **`t261211-1951-dc7d` (`vivek-pc/codex-luna`) — RUNNING (~5m):** `android/core-vsr/src/test/kotlin/com/lazarus/vsr/VsrEndToEndStressTest.kt` (40-word E2E + hard-word recovery + multi-step undo stress tests; verify `:core-vsr:test` passed -> `swarm merge`).
4. **`t261211-1952-71eb` (`utkarsh-pc/claude`) — RUNNING (~4m):** `android/app/src/main/kotlin/com/lazarus/app/LazarusViewModel.kt` + `LazarusViewModelTest.kt` (wires `CalibrationProfileStore`, `GazeTelemetryLogger`, `lastPredictionLatencyMs`, `isGazeCalibrated`, `dismissNotSure()` -> `swarm merge`).
5. **`t261211-1953-95a2` (`vivek-pc/codex-terra`) — RUNNING (~3m):** `android/app/src/main/kotlin/com/lazarus/app/ui/EmergencyGazeDriver.kt` + `EmergencyGazeDriverTest.kt` (wires `GazeSelectorImpl` + `EmergencyGazePager` + `GazeTelemetryLogger` -> `swarm merge`).

### Step B — FINAL CORE INTEGRATION (`MainActivity.kt`) — Do Immediately Once `ccf7` + `71eb` + `95a2` Merge!
Queue (to `utkarsh-pc/utkarsh-neon` or `vivek-pc/codex-sol`, or build directly!) the final `android/app/src/main/kotlin/com/lazarus/app/MainActivity.kt` wiring:
- Instantiate `WordVsrEngineImpl.createAndroid(context, "vivek")`, `CalibrationProfileStore(File(context.filesDir, "calibration"))`, `GazeTelemetryLogger()`, `LazarusStateController(...)`, and `EmergencyGazeDriver(vocabData.emergencyPhrases)`.
- On startup (`LaunchedEffect(Unit)` on `Dispatchers.IO`): initialize `vsrEngine` (`HYBRID_PRETRAINED_PLUS_ARTICULATORY` if `isPretrainedAvailable()` else `RULES_SAFE_ARTICULATORY_ONLY`) with active vocab (`Core 40` or `Core 25`), call `vsrEngine.loadSeedSentences(vocabData.ngramSeedSentences)`, load initial enrolled counts & `LearningMeterStats`. Close `vsrEngine` in `DisposableEffect`.
- Keep front camera active in `WORD_MODE`, `EMERGENCY_MENU`, and `RECORDER_MODE`:
  - `WORD_MODE`: feed `controller.onTelemetry(frame)`; feed `visualVad` ONLY when `controller.uiState.value.fsmState.isLipVadEnabled`; dispatch `VadSpeechStarted` and `onClipCaptured(clip)` to `controller`.
  - `EMERGENCY_MENU`: feed `emergencyGazeDriver.onTelemetry(frame)` -> `controller.onEvent(LazarusEvent.EmergencyPhraseSelected(phrase.id, phrase.textFor(locale)))` (immediate single-dwell speech, locked by Vivek!).
  - `RECORDER_MODE`: keep existing Step 3 `recorderBuffer` logic 100% intact!
  - Sync `emergencyGazeDriver.applyCalibration(gazeSelector.getCalibrationProfile())` whenever calibration completes.
- Speech callback: `onSpeak = { text, locale, phraseId -> ttsManager.speakConfirmed(text, locale, phraseId) }`; notify `controller.onEvent(LazarusEvent.SpeechFinished)` when `ttsStatus.isSpeaking` flips `true -> false`.
- Wire UI:
  - `LazarusTopBar(usbConnected = uiState.usbConnected, onOpenDiagnostics = { showDiagnostics = true })`
  - `WordModeScreen(uiState = uiState, speakChipGazeProgress = speakChipProgress, ...)`
  - `EmergencyMenuScreen(..., gazeState = emergencySnap.gazeState, gazeSlotPhrases = emergencySnap.visiblePhrases, gazePageIndex = emergencySnap.currentPage, gazeTotalPages = emergencySnap.totalPages, onNextGazePage = { emergencyGazeDriver.nextPage() })`
  - `DemoDiagnosticsSheet`: Engine mode toggle (`Hybrid` / `Engine B` / `Engine A`), Vocab preset toggle (`Core 40` / `Core 25`), **"Enroll Recorded Train Clips"** button (`RecordedClipEnroller.enrollFromDisk(...)` -> `vsrEngine.enrollSeedClip(...)` on `Dispatchers.IO`), **"Run ONNX Benchmark (20×)"** (`runAssetBenchmark(context, "models/vsr_encoder_int8.onnx")`), **"Recalibrate Gaze (5s)"**, **"Clear Sentence"**.
- Launch extras:
  - Keep `--es start_mode word|emergency|recorder` and `--ez dump_crops true`.
  - Add `--ez skip_calib true` -> calls `controller.skipCalibration()` on startup (for automated UI smoke tests!).
  - Add `--ez run_onnx_bench true` -> launches `Dispatchers.IO` `runAssetBenchmark(context, "models/vsr_encoder_int8.onnx")` on startup (emits `LAZARUS_BENCH` logcat line for `android/scripts/run_onnx_bench_adb.py`!).

### Step C — Build APK & Run Real Phone Verification on `RMX5108` (DO NOT TOUCH `RMX3392`!)
*(Note: Ensure `face_landmarker.task` and `vsr_encoder_int8.onnx` are staged locally in `android/app/src/main/assets/models/` — gitignored! On `vivek-pc`, both are already staged in `D:\projects\Lazarus-app\android\app\src\main\assets\models\`. On `utkarsh-pc`, copy/download via `android/scripts/download_models.ps1` + model zip.)*
1. `cd android; .\gradlew.bat :core-vision:test :core-gaze:test :core-lm:test :core-vsr:test :app:testDebugUnitTest :app:assembleDebug`
2. Verify APK hygiene: `python android/scripts/demo_preflight.py --repo-only --apk android/app/build/outputs/apk/debug/app-debug.apk`
3. Install on `RMX5108` (`VCU4AAP7KVN7FQGQ`):
   - `adb -s VCU4AAP7KVN7FQGQ install -r android/app/build/outputs/apk/debug/app-debug.apk`
4. Run REAL ONNX benchmark on `RMX5108` and log measured ms in Section 5 below:
   - `python android/scripts/run_onnx_bench_adb.py --serial VCU4AAP7KVN7FQGQ`
5. Run 3x E2E smoke test on `RMX5108`:
   - `python android/scripts/run_finish_line_3x.py --serial VCU4AAP7KVN7FQGQ --runs 3 --out-dir C:/Temp/lazarus-rmx5108-e2e`
6. Run live gaze check on `RMX5108` with Utkarsh (`python android/scripts/gaze_accuracy_test.py --serial VCU4AAP7KVN7FQGQ --mode both`).
7. When Vivek signals `RMX3392` is plugged back in with his recordings:
   - Pull clips OUTSIDE repo: `powershell -File android/scripts/pull_and_eval.ps1 -Serial EILZRCFQLZIZ6H6P -User vivek -OnnxPath <local_int8_onnx>`
   - Run `recording_audit.py`, `check_android_parity.py`, `vocab_and_oov_advisor.py`, `learning_curve_eval.py`, `sentence_lm_eval.py`
   - Decide **40 vs 25 words WITH VIVEK** based on real held-out Top-3 accuracy, calibrate `OovThresholds`, verify all 8 Finish Line criteria on `RMX3392` in Airplane Mode (3 consecutive runs, 0 crashes), update `BUILD_LOG.md`, tag `v1.0-core-demo`, and STOP for Vivek's OK!

---

## 1b. Live Dispatch (20:26, boss utkarsh-pc/claude)
- Merged: bb92, ccf7, 95a2 (+ review reports 46ad, 372d). In review: 71eb (neon), dc7d (neon), 17df (utkarsh-pc/claude), 14c0 (utkarsh-pc/codex-luna).
- MainActivity split into 4 NEW-file pieces (no shared files): p1 `LazarusRuntime.kt` (vivek-pc/codex-sol `a24f`), p2 `ui/DiagnosticsHost.kt` (vivek-pc/codex-terra `f749`), p3 `ModeFrameRouter.kt` (vivek-pc/codex-luna `b01a`), p4 `LaunchOptions.kt` (utkarsh-pc/codex-sol `dcd5`). **Final assembly of `MainActivity.kt` only after p1-p4 + 71eb merge** -> `utkarsh-pc/utkarsh-neon`.
- After assembly: `smoke_e2e_core.py` update (utkarsh-pc/codex-luna), APK build + RMX5108 ONNX bench / 3x smoke / gaze check, then `docs/DEMO_RUNBOOK.md` (after phone test passes).

## 2. Ready Backlog (For Idle Workers — Keep All Workers Busy!)
*NOTE: Remember `vivek-pc` Codex quota resets at **20:17 IST** (use them heavily for Kotlin/Gradle tasks!). Use `utkarsh-pc/utkarsh-neon` for UI/integration/code review and `utkarsh-pc/codex-*` for Python/ADB tooling!*
1. **MainActivity.kt full integration** (after `ccf7` + `71eb` + `95a2` merge) → `utkarsh-pc/utkarsh-neon` or `vivek-pc/codex-sol` (spec in Section 1 Step B above).
2. **Smoke test update (`android/scripts/smoke_e2e_core.py`)** (after `MainActivity.kt` integrates `--ez skip_calib true` and Hero Word Mode UI) → `utkarsh-pc/codex-luna`: ensure `smoke_e2e_core.py` passes `--ez skip_calib true` on launch and verifies the Diagnostics gear button + Emergency gaze bar + Word Mode UI cleanly on `RMX5108`!
3. **ONNX INT8 vs FP32 phone benchmark comparison script enhancement** → `utkarsh-pc/codex-terra`: if `vsr_encoder_int8.onnx` latency on `RMX5108` > 200 ms, test `vsr_encoder_fp32.onnx` too and compare real ms & cosine parity.
4. **Offline Kannada/Hindi built-sentence template expansion (`VocabRepository.kt`)** → `vivek-pc/codex-luna` (after `dc7d`): ensure all 40 canonical `ngram_seed_sentences` translate cleanly to natural Hindi & Kannada for Word Mode preview & speech.
5. **Final Judge Demo Runbook (`docs/DEMO_RUNBOOK.md`)** → `utkarsh-pc/codex-terra` (only AFTER `RMX5108` test passes; obeys strict pitch rules: never "first", "world's first", "novel", "breakthrough"; clearly notes healthy-volunteer prototype, not medical device).

---

## 3. Complete Inventory — What Is Done & Verified on `main`

| Module / Area | Files Merged on `main` | Verification Status |
|---|---|---|
| **`:core-contracts`** *(locked)* | `VisionContracts.kt`, `GazeContracts.kt` (Centre Re-Arm `900ms`), `VsrContracts.kt` (`768-D`, `T=29`), `StateContracts.kt` | Verified & locked |
| **`:core-vision`** | `FrontCameraView`, `FaceLandmarkerEngine`, `OneEuroFilter`, `LoadGovernor`, `MouthRoiExtractor` (`0.78` scale), `ArticulatoryExtractor` (128-D), `VisualVad` (5f pre-roll), `GazeRawExtractor`, `VisionPipelineUnitTest` | **VERIFIED ON `RMX3392`** (`24.9 fps` GPU, `22-27 ms` median) + `:core-vision:test` PASS |
| **`:core-gaze`** | `GazeSelectorImpl.kt`, `GazeSelectorImplTest.kt` (5s calib, blink gate, L/C/R/Up dwell, **Centre Re-Arm Rule**, Speak chip, double-blink, 10×2-min Midas sim 0 FP) | **34/34 `:core-gaze:test` PASS** (JVM; phone test pending) |
| **`:core-lm`** | `IcuNgramLm.kt`, `IcuNgramLmTest.kt` (Add-k trigram/bigram/unigram, canonical ICU seeds, online inc + exact Undo dec) | **`:core-lm:test` PASS** (JVM) |
| **`:core-vsr`** | `ArticulatoryDtwMatcher.kt`, `PersonalClassifier.kt`, `OovRejectionGate.kt`, `OnnxVisualEncoder.kt`, `OnnxBenchmarkRunner.kt`, `LazarusDao.kt`, `LazarusDatabase.kt`, `PersonalizationRepository.kt` (Room + InMemory + atomic Undo), `WordVsrEngineImpl.kt` + unit tests | **All `:core-vsr:test` PASS** (JVM; ONNX phone latency test pending) |
| **`:app` (Steps 1–3 + Batch 2)** | `VocabRepository`, `OfflineTtsManager` (24 bundled EN/HI/KN Piper/MMS WAVs + Android TTS), `ClipRecordingStore`, `RecorderScreen`, `RecordedClipEnroller`, `CalibrationProfileStore`, `GazeTelemetryLogger`, `LazarusViewModel` (`LazarusStateController`, 31/31 tests), `HeroWordModeWidgets` + `GazeCalibrationOverlay` (12/12 tests), `DemoDiagnosticsSheet`, `EmergencyGazeHelper` (8/8 tests), `EmergencyMenuScreen` (gaze bar), `LazarusHeader` (diagnostics gear) | **Steps 1–3 VERIFIED ON `RMX3392`**; all new `:app` JVM unit tests PASS; `MainActivity.kt` wiring next |
| **`ml-python/` & `android/scripts/`** | `eval_suite.py` (5/5), `check_android_parity.py` (8/8), `vocab_and_oov_advisor.py` (4/4), `learning_curve_eval.py` (7/7), `recording_audit.py` (3/3), `sentence_lm_eval.py` (5/5), `pull_and_eval.ps1`, `metrics_report_harness.py` (3/3), `run_onnx_bench_adb.py` (5/5), `gaze_accuracy_test.py` (4/4), `demo_preflight.py` (10/10), `smoke_e2e_core.py`, `run_finish_line_3x.py` (4/4) | **ALL Python unit tests PASS** |

---

## 4. Stack & Versions (Phone-Proven on `RMX3392`)
Gradle `9.6.0` (JDK 25) · AGP `9.4.0` · Kotlin `2.2.10` · `compileSdk 37 (37.0)` · `minSdk 28` · Compose BOM `2026.02.01` · CameraX `1.6.2` · MediaPipe `tasks-vision:1.2.0` (`noCompress += "task"`) · ONNX Runtime Android `1.32.0` (`arm64-v8a`, `noCompress += "onnx"`) · Room `2.8.5` + KSP `2.3.15` · OkHttp `4.12.0` · Kotlinx Serialization `1.8.1`.
*(Note: `utkarsh-pc` workers running Gradle need `ANDROID_HOME` set to local Android SDK; Gradle auto-provisions JDK 25.)*

---

## 5. Real Measured Numbers (`RMX3392`, Android 14)

| Metric | Measured Value | Scope / Condition |
|---|---|---|
| Cold launch `WaitTime` (Step 1 / Step 2 / Step 3) | `1,609 ms` / `1,496 ms` / `1,827 ms` | `adb shell am start -W`, `RMX3392` |
| Built-sentence Android TTS (`"I need water"`) | `145 ms` to `onStart`, 0 errors | `en-IN` offline on `RMX3392` |
| Offline Emergency WAV playback (EN/HI/KN) | `0` errors across EN/HI/KN `P02` | 24 bundled Piper/MMS WAVs via `AudioTrack` |
| MediaPipe FaceLandmarker GPU throughput | **`24.9 fps`** (out of `24.9` cam fps) | `RMX3392` live front cam, `480×640` upright |
| MediaPipe FaceLandmarker GPU latency | **median `22–27 ms`, p90 `34–35 ms`** | `RMX3392` across 5×5s windows |
| V-VAD silent capture & crop check | 5 auto-clips + 11 crops upright, un-mirrored | Widened scale ratio `0.55 -> 0.78`, visually confirmed in Step 3 |
| Real ONNX phone latency (`vsr_encoder_int8.onnx`) | *Untested yet* | Next: run `run_onnx_bench_adb.py` on `RMX5108`, then `RMX3392` |
| Real VSR Top-1/Top-3 accuracy on Vivek's face | *Untested yet* | Pending Vivek's recording session on `RMX3392` |
| Real Gaze 30-pick & 2-min 0-FP phone test | *Untested yet* | Next: run `gaze_accuracy_test.py` on `RMX5108`, then `RMX3392` |

---

## 6. Review Log (Epoch 2: `vivek-pc/neon`) & Open Problems
- **Rounds 1–12 (18:59–19:53 IST):** Merged **22 verified tasks** across both PCs (all core modules + 13 Python/ADB verification tools), rejected 6 (3 stale pre-work gate, 1 unverified LM with bigram test bug, 1 unverified `WordVsrEngineImpl` with `AssertFalse` typo, 1 timed-out 45m `60bc` replaced cleanly by `08d7` on `vivek-pc`).
- **Epoch 3 Failover (19:56 IST):** `vivek-pc/neon` hit `7%` Gemini 5h quota (resets `20:49 IST`); swarm watchdog auto-switched boss to `utkarsh-pc/claude` (epoch 3). Backup order updated to `vivek-pc/neon, utkarsh-pc/utkarsh-neon, utkarsh-pc/claude`.
- **Open Problems:**
  1. `utkarsh-pc/utkarsh-neon` needs `"utkarsh-neon"` added to `boss_capable` in `utkarsh-pc.json` (via `swarm setup` on `utkarsh-pc`) so it can also accept boss failovers.
  2. Offline arbitrary Kannada sentences in Word Mode still need `kn-IN` Google Speech offline pack on `RMX3392` (Emergency Kannada works 100% offline via bundled MMS WAVs).
  3. `RMX3392` is currently unplugged while Vivek records/tests; do NOT target it until Vivek says it is reconnected.
