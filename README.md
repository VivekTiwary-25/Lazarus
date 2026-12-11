# Lazarus — Speak Without a Sound

Offline Android silent-speech communication prototype for HACK-Z 2026 (12 December 2026).

**Status (Dec 11, 2026):** Active Core build on `main` (authorized by Team Lead Vivek). 7-module Android project + Steps 1–3 live and verified on `RMX3392`. See `BUILD_LOG.md` and `AGENTS.md`.

## Start here

1. [Locked product specification](docs/product/04_Final_Product_Spec.md): the product intent and UX.
2. [Engineering overview](docs/engineering/README.md): Neon's proposed technical approach.
3. [Shared interfaces and repo blueprint](docs/engineering/05_Interface_Contracts_and_Repo_Blueprint.md): integration reference.
4. [Execution schedule](docs/engineering/06_Parallel_Execution_and_Hackathon_Plan.md) and [validation](docs/engineering/07_Testing_Validation_and_Risk_Register.md).
5. [Agent instructions](AGENTS.md) and [open decisions](docs/OPEN_DECISIONS.md).

Both source archives are preserved in full under `docs/`. The supplied synthetic benchmark and its reported results remain under `docs/engineering/scripts/`. These are not evidence of live recognition accuracy.

## Ownership

| Track | Directories | Brief |
| --- | --- | --- |
| A | `android/core-vision`, `android/core-gaze` | [Vision and gaze](docs/engineering/agents/AGENT_A_Android_Camera_MediaPipe_Gaze.md) |
| B | `ml-python`, `laptop-server` | [ML and laptop server](docs/engineering/agents/AGENT_B_ML_Python_Export_and_AutoAVSR.md) |
| C | `android/core-vsr`, `android/core-lm` | [On-device intelligence](docs/engineering/agents/AGENT_C_OnDevice_VSR_Learning_and_LM.md) |
| D | `android/app`, `android/core-usb` | [UI, TTS and USB](docs/engineering/agents/AGENT_D_UI_Compose_TTS_Phrases_and_USB.md) |
| Lead | `android/core-contracts`, shared Gradle configuration, integration | [Blueprint](docs/engineering/05_Interface_Contracts_and_Repo_Blueprint.md) |

The directories are placeholders, not a working Android project. The shared contract snippets are copied verbatim into `docs/engineering/contract-drafts/` for review. The lead must approve and bootstrap the build before production integration. Use the original vocabulary at `docs/engineering/scripts/icu_vocab_v1.json` as the sole source until the lead establishes a synchronized runtime asset strategy.

## Event and privacy

Team Lead (Vivek) has authorized full Core implementation on `main` (both Engine A and rules-safe Engine B are implemented behind `VsrEngineMode`). Keep the repository private: archives contain internal notes and submitted assets. Never commit raw face recordings, personal datasets, credentials or large model binaries (`.task`, `.onnx`). Use consenting healthy volunteers and report actual measured results only.
