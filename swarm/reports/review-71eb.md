# Review Report: `origin/task/t261211-1952-71eb` (`f0107fe`)

**Task Reviewed:** `t261211-1952-71eb` — Wire `CalibrationProfileStore`, `GazeTelemetryLogger`, `lastPredictionLatencyMs`, `isGazeCalibrated`, and `dismissNotSure()` into `LazarusViewModel.kt` (`:app`).

## 1. Diff Scope & File Ownership
- Checked `git diff --name-status origin/main...origin/task/t261211-1952-71eb`:
  - `M android/app/src/main/kotlin/com/lazarus/app/LazarusViewModel.kt` (+127 / -10)
  - `M android/app/src/test/kotlin/com/lazarus/app/LazarusViewModelTest.kt` (+176 / -5)
  - `A swarm/reports/t261211-1952-71eb.md` (+9)
- **Pass:** Only the task's owned files plus its own swarm report were modified. Zero edits to `android/core-contracts/`, root Gradle settings, dependency versions, or shared assets.
- Clean merge check against latest `origin/main` via `git merge-tree --write-tree origin/main origin/task/t261211-1952-71eb`: `EXIT=0` (no conflicts).

## 2. Binaries & Secrets Check
- **Pass:** No `.task`, `.onnx`, raw face recordings, keystores, or secrets were added in the diff or branch. (The only `.wav` files in the tree are the pre-existing 24 bundled EN/HI/KN emergency TTS assets already on `main`.)

## 3. Build & Unit Test Verification
- Checked out `origin/task/t261211-1952-71eb` in a temporary detached worktree (removed after testing; current task branch remained untouched).
- Exact command run:
  ```powershell
  $env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
  $env:JAVA_HOME = "C:\Program Files\Eclipse Adoptium\jdk-25.0.5.10002-hotspot"
  $env:Path = "$env:JAVA_HOME\bin;$env:Path"
  Set-Location "$env:TEMP\lazarus-review-71eb\android"
  .\gradlew.bat :app:testDebugUnitTest --rerun-tasks --console=plain
  ```
- Result: **`BUILD SUCCESSFUL in 2m 57s`** (`104 actionable tasks: 104 executed`). Host-JVM tests only (no phone used).
- Real JUnit XML counts across `:app:testDebugUnitTest`: **80/80 passed, 0 failures, 0 errors, 0 skipped**:
  - `com.lazarus.app.LazarusViewModelTest`: **36/36 passed** (all 27 original tests intact — 0 deleted, 0 weakened — plus 9 new tests covering calibration persistence on completion/restart/`CalibrationCompleted`, skip-calibration behavior, `LAZARUS_GAZE` log format and state scoping, real vs `ENGINE_ERROR` latency handling, and `dismissNotSure()`).
  - `com.lazarus.app.GazePersistenceAndLoggerTest`: 14/14 passed
  - `com.lazarus.app.HeroWordModeWidgetsTest`: 12/12 passed
  - `com.lazarus.app.EmergencyGazeHelperTest`: 8/8 passed
  - `com.lazarus.app.DemoDiagnosticsStateTest`: 3/3 passed
  - `com.lazarus.app.RecordedClipEnrollerTest`: 3/3 passed
  - `com.lazarus.app.VocabRepositoryTest`: 2/2 passed
  - `com.lazarus.app.AppSkeletonTest`: 1/1 passed
  - `com.lazarus.app.ClipRecordingStoreTest`: 1/1 passed

## 4. Vivek's Locked Decisions & Implementation Audit
- **Word Mode never auto-speaks:** Intact. `confirmCard` never invokes `onSpeak`; speech triggers only via explicit `LazarusEvent.SpeakRequested` (tap or hands-free Look-Up Speak chip in `LISTENING_LIPS` when sentence is non-empty).
- **Emergency single tap/dwell speaks immediately:** Intact (`LazarusEvent.EmergencyPhraseSelected` invokes `speakEmergency` immediately with `phraseId`).
- **Card mapping & Retry:** Intact (`GazeZone.CENTER -> 0`, `LEFT -> 1`, `RIGHT -> 2`, `UP_RETRY -> RetryRequested` without learning).
- **Centre Re-Arm Rule:** Intact. `gazeSelector.resetDwell()` is called on every `GAZE_CONFIRMING` entry, calibration finish, confirmation, and candidate drop; `centreReArmRuleBlocksImmediateTop1WhenEyesRestOnCentre` remains unmodified and passes.
- **No fake recognition/metrics; mocks marked:** Intact. `lastPredictionLatencyMs` starts `null`, records only real engine-reported `latencyMs`, and explicitly skips recording latency (`recordLatency = false`) on `ENGINE_ERROR` exceptions. `FakeEngine` in `LazarusViewModelTest.kt` is explicitly documented as `(MOCK engine: no real recognition happens here.)`.
- **Backwards compatibility:** New parameters (`calibrationStore`, `gazeLogger`) are appended with defaults on `LazarusStateController`, `LazarusViewModel`, and `LazarusViewModel.factory`.
- **Telemetry & Contract Note:** `LAZARUS_GAZE confirm zone=<ZONE> elapsedMs=<N> centerArmed=<true|false>` matches `gaze_accuracy_test.py` and `metrics_report_harness.py`. Because `GazeSelectorImpl.processFrame` (in locked `:core-gaze`) clears `centerArmed = false` before constructing the confirming `GazeUiState`, `loggedGazeState` faithfully reports the selector's pre-clear `centerArmed` state (never fabricating `true` if unarmed on the preceding frame), and the author properly raised a contract request for the orchestrator to fix `GazeSelectorImpl` directly.
- **Minor non-blocking notes:** `LazarusEvent.CalibrationCompleted` applies `gazeSelector.setCalibration(event.profile)` before `CalibrationProfileStore.isValid(event.profile)` gates persistence, and gazing on an absent slot (e.g. RIGHT with only 2 candidates) logs a `LAZARUS_GAZE` confirm before `confirmByGaze` ignores the empty slot. Neither affects locked safety invariants or blocks merge.

VERDICT: APPROVE
