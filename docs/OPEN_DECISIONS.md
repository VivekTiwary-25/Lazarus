# Open decisions — initial integration review

> **ACTIVE STATUS (Dec 11, 2026 — Team Lead Vivek):** Full Core implementation is **AUTHORIZED** on `main` across all 7 Android modules and `ml-python/`. Both Engine A (pretrained ONNX) and Engine B (zero-pretrained-VSR articulatory DTW) are built behind `VsrEngineMode` so the app is policy-immune. Safety & UX decisions below are locked in `BUILD_LOG.md` and `android/core-contracts/`. Workers MUST proceed with implementation and tests.

These are starter-repository review notes, not changes to Neon's original plan.

- **Event gate:** obtain written clarification of pre-work scope and whether pretrained VSR and MediaPipe weights are permitted. Do not assume a 40% split is approved.
- **Shared build:** lead to initialize a compatible Gradle/AGP/Kotlin configuration, seven modules, dependency versions, and the three provided contract files. Blueprint names `StateContracts.kt` but provides no definition. Agree on state types, asset ownership and integration hooks before implementation.
- **Visual encoder:** validate actual weights, architecture, embedding dimension, ONNX export and phone latency; real silently mouthed held-out clips required. Synthetic timings do not validate recognition.
- **Gaze:** test all zones including center during natural reading; define arming/rearming, one-shot confirmation and no-face reset. Validate coordinate mirroring.
- **Unknown words:** calibrate visual rejection using held-out in-vocabulary and out-of-vocabulary samples; synthetic random embeddings do not demonstrate discrimination.
- **Safety:** resolve explicit confirmation and speech trigger semantics (including emergency and advanced modes), with no accidental speech. Test undo and learning persistence.
- **Data:** verify vocabulary IDs, seed corpus and translations; separate training and test sessions; consent and local storage.
- **Assets:** designate a single owner for shared Android model assets and vocabulary copies; do not commit binaries unless explicitly reviewed for licensing and size.
- **Advanced mode:** validate the cited ONNX artifact and complete CTC decoder; stretch only after offline core gate.
