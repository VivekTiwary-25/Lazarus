# Agent operating rules

## Team Lead Authorization (ACTIVE — Dec 11, 2026)
- **FULL CORE IMPLEMENTATION IS AUTHORIZED by Team Lead (Vivek).** Proceed directly with implementing your assigned task and running Gradle/Python tests. The old pre-work planning gate is CLEARED for all Core Android modules (`:core-vision`, `:core-gaze`, `:core-vsr`, `:core-lm`, `:app`) and `ml-python/` evaluation tools.
- The 7-module Android Gradle project is live and verified on `main`, and the contracts in `android/core-contracts/` (`VisionContracts.kt`, `GazeContracts.kt`, `VsrContracts.kt`, `StateContracts.kt` — updated to 768-D visual embeddings and Centre Re-Arm Rule) are **approved and locked**.

## Operating Rules
- Read `BUILD_LOG.md`, `android/core-contracts/`, and your assigned task brief before editing. Original archive paths in briefs are relative to `docs/engineering/` or `docs/product/` as applicable. `android/app/src/main/assets/icu_vocab_v1.json` is the canonical vocabulary.
- Treat the product spec as product intent; engineering plan as proposed architecture, not proven feasibility. Escalate contradictions to the orchestrator (`vivek-pc/neon`) rather than silently deciding.
- Work strictly on your own branch/worktree and ONLY modify the files listed in your task brief. `android/core-contracts/`, root Gradle settings, dependency versions, shared assets, and integration are orchestrator-owned.
- Report exact build/test commands, actual results, known gaps, and any contract requests in `swarm/reports/<id>.md`. Never claim phone tests ran without a phone. Keep mocks explicitly marked; no fake recognition or metrics.
- No secrets, raw face recordings, or model binaries (`.task`, `.onnx`) in git. Do not run `git commit` or `git push` inside swarm worker tasks (swarm commits for you). Never touch `swarm/` except your report.
- Pitch rules: never "first", "world's first", "novel", or "breakthrough". Prototype tested on healthy volunteers, not a medical device.
