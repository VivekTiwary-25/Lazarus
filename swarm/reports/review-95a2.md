# Review: `origin/task/t261211-1953-95a2` (`EmergencyGazeDriver`)

## 1. Diff Scope & Ownership
- Reviewed `git diff origin/main...origin/task/t261211-1953-95a2` (commit `ae5f807`, 3 files, 178 insertions):
  - `android/app/src/main/kotlin/com/lazarus/app/ui/EmergencyGazeDriver.kt` (+76)
  - `android/app/src/test/kotlin/com/lazarus/app/EmergencyGazeDriverTest.kt` (+101)
  - `swarm/reports/t261211-1953-95a2.md` (+1)
- Confirmed zero edits to `android/core-contracts/`, root Gradle settings, dependency versions, shared assets, or any other module.
- Checked `origin/main` divergence (`f617cbd..d90d63f`): no conflicting files.

## 2. Binaries & Secrets Check
- Verified via `git diff --numstat` and `git ls-tree`: all 3 added files are plain text; no `.task`, `.onnx`, recordings, or secrets present.

## 3. Build & Unit Test Verification
- Checked out `origin/task/t261211-1953-95a2` in a temporary detached worktree (removed after testing; task branch untouched).
- Command run from `android/` with `ANDROID_HOME=C:\Users\UTKARSH KESHRI\AppData\Local\Android\Sdk` and `JAVA_HOME=C:\Program Files\Eclipse Adoptium\jdk-25.0.5.10002-hotspot` (JDK 25):
  ```powershell
  .\gradlew.bat :app:compileDebugKotlin :app:testDebugUnitTest --no-daemon
  ```
- Result: **BUILD SUCCESSFUL** in `2m 31s` (`:app:compileDebugKotlin`, `:app:compileDebugUnitTestKotlin`, and `:app:testDebugUnitTest` executed fresh).
- JUnit XML totals (`:app:testDebugUnitTest`): **75/75 passed, 0 failures, 0 errors, 0 skipped**, including **4/4 passed** in `com.lazarus.app.EmergencyGazeDriverTest`:
  - `centreAtActivationWaitsForRearmAndFullDwell`
  - `leftUpLeftSpeaksCorrectPagesAndLogsConfirmations`
  - `inactiveAndInterruptedDwellCannotSpeak`
  - `manualPagingAndCalibrationClearDwell`
- Note: Host-JVM unit tests only; no phone test was run in this review.

## 4. Locked Product & Safety Checks
- **Emergency single dwell speaks immediately (single event):** Confirmed. When `GazeSelectorImpl.processFrame(raw, selectionActive = true)` completes dwell, it emits `confirmedZone` for a single tick and enters `CONFIRM_COOLDOWN_MS` (600 ms); `EmergencyGazePager.handleConfirmedZone` maps `LEFT`/`CENTER`/`RIGHT` to a single `EmergencyPhrase`, and `EmergencyGazeDriver.onTelemetry` invokes `onPhraseConfirmed(phrase)` once immediately after releasing its internal lock. `UP_RETRY` advances the page and returns `null` (never speaks).
- **Centre Re-Arm Rule intact:** Confirmed. `GazeSelectorImpl` enforces centre re-arm/settle grace (`900 ms`); `setActive`, face-loss, `nextPage`, and `applyCalibration` reset dwell/selector state, and `centreAtActivationWaitsForRearmAndFullDwell` verifies `centerArmed == false` and zero speech before settle + full dwell.
- **Word Mode & card mapping invariants:** Word Mode (`LazarusViewModel.kt`, Top-1 Centre / Top-2 Left / Top-3 Right / Look Up = Retry, never auto-speaks) is untouched. Emergency Menu slot ordering (`LEFT`=0, `CENTER`=1, `RIGHT`=2, `UP_RETRY`=nextPage) matches `EmergencyGazeHelper.kt` and `EmergencyMenuScreen.kt`, and `EmergencyGazeSnapshot` exposes the exact properties expected for `MainActivity.kt` wiring.
- **Honesty / no fake recognition or metrics:** Production code is real wiring over `GazeSelectorImpl`, `EmergencyGazePager`, and `GazeTelemetryLogger`; tests use synthetic `FrameTelemetry` frames and the author report explicitly notes no phone test was run.

VERDICT: APPROVE
