# Judge demo runbook — DRAFT

**Unverified:** The integrated live flow and finish-line readiness still need phone verification. This is a prototype tested on healthy volunteers, not a medical device. Do not present proposed behavior as a completed measurement.

**Device boundary:** RMX5108 (`VCU4AAP7KVN7FQGQ`) is for UI, gaze and ONNX development checks. RMX3392 (`EILZRCFQLZIZ6H6P`) is reserved for Vivek's own authorized demo, recording and accuracy work; do not install, run preflight or diagnostics on it, or otherwise target it while he is using it. Wait until Vivek explicitly says it is reconnected and authorizes the work. Every lip-reading metric must come from evaluation using Vivek's face on RMX3392; do not infer it from UI smoke or another person's face.

## Prepare before the audience

- Obtain Vivek's authorization and confirm the demo device and current integrated build are ready. Keep the phone in Airplane Mode throughout the offline demonstration. Charge it, raise media volume, grant camera permission, and position the front camera with good lighting. Confirm the intended emergency phrases are audible in each language. Camera and TTS behavior must be checked on the actual demo device.
- Stage `face_landmarker.task` and `vsr_encoder_int8.onnx` locally in `android/app/src/main/assets/models/` before building. These are gitignored: never commit model binaries or raw face recordings. Verify bundled offline emergency audio is in the APK. Arbitrary Kannada Word Mode speech may need the offline `kn-IN` speech pack; bundled Kannada emergency audio is the safer offline closer.
- From the repository root in PowerShell, build and inspect the APK:

```powershell
Push-Location android
.\gradlew.bat :core-vision:test :core-gaze:test :core-lm:test :core-vsr:test :app:testDebugUnitTest :app:assembleDebug
Pop-Location
python android/scripts/demo_preflight.py --repo-only --apk android/app/build/outputs/apk/debug/app-debug.apk
```

- For development checks only, with RMX5108 connected, install and run phone preflight:

```powershell
adb -s VCU4AAP7KVN7FQGQ install -r android/app/build/outputs/apk/debug/app-debug.apk
python android/scripts/demo_preflight.py --serial VCU4AAP7KVN7FQGQ --apk android/app/build/outputs/apk/debug/app-debug.apk
```

Resolve FAILs and review WARNs before proceeding. Preflight checks device, battery, media volume, Airplane Mode, installation, camera permission, assets and recording folders; a folder count alone does not establish enrollment or recognition readiness. Vivek should separately prepare and verify his authorized demo phone; the development commands above are not authorization to target it.

## Rehearsal diagnostics — RMX5108 only

Run from the repository root, with private output outside the repository:

```powershell
python android/scripts/run_onnx_bench_adb.py --serial VCU4AAP7KVN7FQGQ
python android/scripts/run_finish_line_3x.py --serial VCU4AAP7KVN7FQGQ --runs 3 --out-dir C:/Temp/lazarus-rmx5108-e2e
```

The benchmark measures encoder timing on the development phone, not lip-reading accuracy. The wrapper runs preflight and consecutive UI smoke cycles, captures logcat and writes reports. Its smoke flow taps `i → need → water`, undoes `water`, then explicitly speaks `i → need`; it is not the live `blanket` demo. It checks playback logs, not audible speaker output, and does not measure live face recognition. Its centre re-arm check can report not applicable when no gaze events are present; that is not proof of live gaze behavior. Inspect the report and failures, listen to the device, and separately test live gaze. A wrapper PASS does not establish that all finish-line gates passed.

Finish-line status: **PENDING: not yet measured on phone**. The build log requires all finish-line gates on RMX3392 in Airplane Mode, consecutive runs without crashes, a build-log update and the core-demo tag before stretch work, followed by Vivek's explicit OK. The available build log does not enumerate each gate; do not invent missing criteria or claim completion from the smoke report.

## Live sequence and spoken guide

1. **Offline emergency:** Show Airplane Mode. Open Emergency, tap a phrase in English, then select Hindi and Kannada and tap the corresponding phrase. Listen for each bundled clip. Say: “These emergency phrases play locally without a network.” If a clip is silent, check media volume and the selected language; if unresolved, say playback is unverified and continue without claiming it worked.
2. **Gaze calibration:** Open gaze calibration and follow the displayed targets. Say: “We calibrate to the person using the device; returning to centre re-arms the next selection.” If calibration or gaze selection fails, use touch for the remaining controls and disclose that gaze is not verified in this demonstration.
3. **Word Mode:** With Vivek and his authorized prepared device, mouth “I”, select the intended candidate from the displayed Top-3, then repeat for “need” and “blanket”. Show the sentence, explicitly activate the Speak chip, and listen. Say: “The candidate choices let the user confirm each word before speaking the sentence.” This intended path is unverified; if a word is absent or incorrect, do not call it recognized. Use a visible candidate by touch only if available, or explain the failure and move to the emergency menu. If sentence speech fails, show the text without claiming audible output.
4. **Learning meter:** Point to the meter and describe it as the app's displayed learning progress, not proof of measured accuracy. If it is absent or unchanged, say so and skip the claim.
5. **Out-of-vocabulary:** Attempt a word outside the configured vocabulary and look for “Not sure”. Say: “When the system is uncertain, it can ask rather than assert a word.” This is a planned behavior, not a guaranteed rejection. If it does not appear, disclose the result; never force or stage the indicator.
6. **Undo:** Use Undo and show the last confirmed word disappearing from the sentence. If it does not, state that Undo did not work and avoid claiming a correction.
7. **Closer:** Return to Emergency and tap the Hindi and Kannada phrases. Say: “The offline emergency phrases remain available as a fallback.” If playback fails, disclose it and show the on-screen phrase instead.

## Measurement disclosure

Live VSR Top-1 and Top-3 accuracy on Vivek's face: **PENDING: not yet measured on phone**. Real ONNX phone latency: **PENDING: not yet measured on phone**. Live gaze accuracy and false-positive phone testing: **PENDING: not yet measured on phone**. Do not quote accuracy or latency from a rehearsal, a unit test, an alternate face, or a proposed target as a measured demo result. Record future results only from authorized actual tests, with device and conditions.
