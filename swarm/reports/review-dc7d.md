# Review: `origin/task/t261211-1951-dc7d` (`VsrEndToEndStressTest`)

## 1. Diff Scope & Ownership
- Reviewed `git diff origin/main...origin/task/t261211-1951-dc7d` (commit `7aa9c92`, 2 files, 167 insertions):
  - `android/core-vsr/src/test/kotlin/com/lazarus/vsr/VsrEndToEndStressTest.kt` (+166)
  - `swarm/reports/t261211-1951-dc7d.md` (+1)
- Confirmed zero edits to `android/core-contracts/`, root Gradle settings, dependency versions, shared assets, or any production source files.
- Verified clean mergeability against `origin/main` via `git merge-tree` (no conflicting files).

## 2. Binaries & Secrets Check
- Verified via `git diff --numstat`: both added files are plain text; zero `.task`, `.onnx`, recordings, or secrets present.

## 3. Build & Unit Test Verification
- Checked out `origin/task/t261211-1951-dc7d` (`7aa9c92`) in a temporary detached worktree (`C:\Temp\lazarus-review-dc7d`, removed after testing; task branch untouched).
- Command run from `android/` with `ANDROID_HOME=C:\Users\UTKARSH KESHRI\AppData\Local\Android\Sdk` and `JAVA_HOME=C:\Program Files\Eclipse Adoptium\jdk-25.0.5.10002-hotspot` (JDK 25):
  ```powershell
  .\gradlew.bat :core-vsr:test --no-daemon --console=plain
  ```
- Result: **BUILD FAILED** in `2m 50s` (Gradle exit code `1`).
- Test totals (`:core-vsr:testDebugUnitTest`): **40 tests completed, 39 passed, 1 failed** (0 skipped).
- Failing test:
  - `VsrEndToEndStressTest > confirmationsPersonalizeShiftedBlanketStyleToTopOne FAILED` (`org.junit.ComparisonFailure` at `VsrEndToEndStressTest.kt:38`, assertion at line 53: `assertEquals("blanket", recovered.top3.first().wordId)`).
- Passing tests in `VsrEndToEndStressTest` (4/5):
  - `enrollsFiveClipsForAllCanonicalWordsAndPredictsSeededSentence`
  - `threeUndosRestoreExactScoresAndLearningMeterAtEachStep`
  - `rejectsOovShortAndLowMotionClips`
  - `persistedLearningReloadsAcrossEveryEngineMode`
- Note: The author report honestly stated Gradle had failed before compilation due to missing `ANDROID_HOME` and that no device tests ran. This review ran host-JVM unit tests only; no phone test was run.

## 4. Root Cause of Failure & Test Quality Assessment
- **Why `confirmationsPersonalizeShiftedBlanketStyleToTopOne` fails:**
  - The test initializes a **2-word** vocabulary (`listOf("blanket", "water")`), enrolls 5 seeds for `"blanket"` at orthogonal embedding `e_1` and 5 seeds for `"water"` at `e_40`, then queries `clip(40, style = 1)` (visual embedding `e_40` = exact `1.0` match to `"water"`, articulatory `style = 1` = exact `1.0` match to `"blanket"`).
  - After 3 confirmations of `query` as `"blanket"`, `"blanket"` has 5 seeds at `e_1` and 3 confirmed exemplars at `e_40`, raising its Engine A score from `0.0` to `0.60 * (3 / sqrt(34)) + 0.40 * 1.0 ≈ 0.7087`, which is still `< 1.0` (`"water"`'s Engine A score).
  - Because `PersonalClassifier.score()` z-normalizes `scoresA`, `scoresB`, and `rawLm` across the active vocabulary, a 2-word vocabulary collapses any `a < b` pair to `-1.0` and `+1.0` regardless of margin. Thus `visualRanking["blanket"]` stays `0.65 * (-1) + 0.35 * (+1) = -0.30` vs `"water"` `+0.30`, and even with LM favoring `"blanket"` (`lmAlpha = 0.20`), the fused score is `0.80 * (-0.30) + 0.20 * (+1.0) = -0.04` for `"blanket"` vs `+0.04` for `"water"` — so `"water"` remains Top-1.
- **Required fix:**
  - Use a multi-word vocabulary (e.g., `CORE_WORDS` or `>= 3` words) and/or a realistic shifted-style query for `"blanket"` (for example, a novel/blended visual embedding not pinned to an exact `1.0` match on another word's 5 seeds, or enough confirmations/blending that `"blanket"`'s visual + LM fused score genuinely surpasses the initial Top-1 competitor).
  - Re-run `:core-vsr:test` with `ANDROID_HOME` configured and verify all tests pass.
- **Assessment of the other 4 tests:**
  - Non-tautological and test real `WordVsrEngineImpl` + `PersonalClassifier` + `IcuNgramLm` + `OovRejectionGate` + `InMemoryPersonalizationRepository` behaviour: canonical 40-word / 40-seed-sentence list matches `icu_vocab_v1.json`, 3-step Undo checks exact `(score, lmLogProb)` and `LearningMeterStats` restoration at every step, OOV checks `LOW_SIMILARITY`/`TOO_SHORT`/`LOW_MOTION`, and reload verifies persistence across all 3 `VsrEngineMode` values.
  - No fabricated accuracy metrics; `Deterministic768Extractor` is clearly marked as a deterministic test double.

## 5. Locked Product & Safety Checks
- Test-only change in `:core-vsr`; does not affect Word Mode speech gating (never auto-speaks), Emergency single-tap/dwell speech, Top-1 Centre / Top-2 Left / Top-3 Right mapping, Look Up = Retry, or Centre Re-Arm Rule.

VERDICT: REJECT - `:core-vsr:test` fails (39/40 passed, 1 failed): `VsrEndToEndStressTest.confirmationsPersonalizeShiftedBlanketStyleToTopOne` fails because a 2-word vocabulary collapses `PersonalClassifier` z-scores to `±1` and `"water"` stays at exact `1.0` Engine A similarity (final score `+0.04` vs `"blanket"` `-0.04` after 3 confirmations). Use a multi-word vocab (e.g. `CORE_WORDS` or >=3 words) and/or a shifted query embedding where 1-3 confirmations genuinely lift `"blanket"` to Top-1, then verify `:core-vsr:test` passes cleanly.
