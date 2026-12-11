# Review Report: `task/t261211-1951-ccf7` (`WordModeScreen.kt` Hero Wiring)

- **Reviewed branch / commit:** `origin/task/t261211-1951-ccf7` (`3d1124d`), merge-base `3cc5a9f`
- **Merge check against `origin/main`:** `git merge-tree --write-tree origin/main origin/task/t261211-1951-ccf7` exited `0` (clean merge, 0 conflicts).

## 1. Diff Scope & Ownership Check
`git diff --name-status origin/main...origin/task/t261211-1951-ccf7`:
- `M android/app/src/main/kotlin/com/lazarus/app/ui/WordModeScreen.kt` (+151 / -237)
- `A swarm/reports/t261211-1951-ccf7.md` (+5 / -0)

Only the task-owned file (`WordModeScreen.kt`) and its own swarm report were touched. Zero edits to `android/core-contracts/`, root Gradle settings, dependency versions, shared assets, or other modules.

## 2. Binaries & Secrets Check
- `git diff --numstat`: text diffs only; **0 binaries** (`.task`, `.onnx`, recordings).
- Pattern scan across the diff: **0 secrets**.

## 3. Build & Unit Test Verification
Executed in a clean detached worktree at `3d1124d` with:
- `ANDROID_HOME=C:\Users\UTKARSH KESHRI\AppData\Local\Android\Sdk`
- `JAVA_HOME=C:\Program Files\Eclipse Adoptium\jdk-25.0.5.10002-hotspot` (JDK 25)
- Command: `.\gradlew.bat :app:compileDebugKotlin :app:testDebugUnitTest --console=plain` (from `android/`)
- Result: **`BUILD SUCCESSFUL in 3m 1s`** (`:app:compileDebugKotlin` and `:app:testDebugUnitTest` executed fresh, not from cache). Zero compiler warnings in `WordModeScreen.kt` (only the pre-existing `FrontCameraView.kt:52:26` `LocalLifecycleOwner` deprecation warning).
- Exact JUnit XML test counts (`android/app/build/test-results/testDebugUnitTest/*.xml`):
  - `AppSkeletonTest`: 1/1
  - `ClipRecordingStoreTest`: 1/1
  - `DemoDiagnosticsStateTest`: 3/3
  - `EmergencyGazeHelperTest`: 8/8
  - `GazePersistenceAndLoggerTest`: 14/14
  - `HeroWordModeWidgetsTest`: 12/12
  - `LazarusViewModelTest`: 27/27
  - `RecordedClipEnrollerTest`: 3/3
  - `VocabRepositoryTest`: 2/2
  - **Total: 71 passed, 0 failed, 0 errors, 0 skipped.**
- Note: No phone/Compose instrumentation tests were run (JVM compile + unit tests only).

## 4. Locked Decisions & Wiring Audit
- **Word Mode never auto-speaks:** Confirmed. `WordModeScreen` triggers speech solely via `HeroSentenceBar`'s explicit `onSpeakTap` (Speak button / Look ↑ to speak chip) and renders `speakChipGazeProgress` without any auto-speak side effects.
- **Emergency SOS bar:** Confirmed. Full-width `"SOS · Call nurse"` bar remains fixed outside the scrollable Hero widgets column and invokes `onOpenSosMenu`. `EmergencyMenuScreen` is untouched.
- **Top-1 Centre / Top-2 Left / Top-3 Right & Look Up = Retry:** Confirmed via `HeroTop3CandidateRow` (`HeroCandidateSlots = [1->LEFT, 0->CENTER, 2->RIGHT]`, plus `"Look ↑ to retry"` with `GazeZone.UP_RETRY` dwell ring).
- **Centre Re-Arm Rule intact:** Confirmed. `uiState.gazeState` and `isGazeConfirming` are passed directly into `HeroTop3CandidateRow` (which shows `"Hold or glance to arm"` while `!gazeState.centerArmed`); `GazeSelectorImpl` is untouched.
- **Hold Mouth mutual-exclusion lockout:** Confirmed. During `GAZE_CONFIRMING`, `Hold Mouth` is dimmed (`0.45f`), marked `disabled()` in semantics, ignores touch input, and uses `try { tryAwaitRelease() } finally { onManualHoldEnd() }` so cancelled holds clean up safely.
- **No fake recognition/metrics & legacy compatibility:** Confirmed. Removed old hardcoded fallback words (`"pain"/"water"/"nurse"`) and hardcoded synthetic upward sparkline. Kept the legacy Step-2 `WordModeScreen` overload so current `MainActivity.kt` compiles cleanly, explicitly marked with KDoc as Step-2 compatibility only, snapshots `sentenceWords.toList()`, suppresses raw shell strings (`top3Candidates = emptyList()`), and uses `enrolledWordsCount = -1` (unknown rather than falsely claiming 0).
- **Hero + Calibration wiring:** Confirmed `GazeCalibrationOverlay`, `NotSureRejectionBanner`, `HeroTop3CandidateRow`, `HeroSentenceBar`, `LearningLipsMeterCard`, and zero-enrolled helper prompt are all wired cleanly.

## 5. Non-Blocking Follow-Up Notes (for Phone Verification / Integration)
- When `!cameraGranted && uiState.fsmState == LazarusFsmState.CALIBRATING`, `GazeCalibrationOverlay` sits over the `"Allow Camera"` prompt inside the camera `Box` until `"Skip (use default)"` is tapped; consider guarding calibration overlay on `cameraGranted` and verifying vertical fit when `!faceDetected` on `RMX5108`.
- `Hold Mouth` lockout checks `isGazeConfirming`; tightening to `!uiState.fsmState.isLipVadEnabled` during integration would also dim it during `CALIBRATING`/`INFERRING`/`SPEAKING` (already safe in `LazarusStateController`).

VERDICT: APPROVE
