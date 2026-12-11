# Judge demo runbook

This is a prototype tested on healthy volunteers, **not a cleared medical device**. Numbers in this runbook come only from `BUILD_LOG.md` (Dec 11, 2026). Anything not listed under **Real Measured Numbers** is **PENDING** and must not be presented as measured. Timed stage script: `DEMO_SCRIPT_3MIN.md`; full number tables: `PITCH_CHEATSHEET.md` §3.

**Vocabulary:** **Core-40** (all 40 core words kept) is the default. `Core-25` is a Diagnostics toggle only; do not switch to it on stage.

## Device roles

- **RMX3392** (Realme 9 Pro+, Android 14, serial `EILZRCFQLZIZ6H6P`): Vivek's authorized demo and accuracy phone. It is connected and authorized. Run the integrated build, preflight, benchmarks and the live demo here.
- **RMX5108** (serial `VCU4AAP7KVN7FQGQ`): Utkarsh's development, UI and gaze rehearsal phone. Use it for UI smoke, gaze rehearsal and ONNX development checks only.
- **Metric rule:** every lip-reading metric comes strictly from Vivek's face on RMX3392. Never infer a lip-reading number from RMX5108, a UI smoke run, a unit test, a JVM simulation, or another person's face.

## Real Measured Numbers

All figures below are copied from `BUILD_LOG.md` section 2. Lip-reading numbers are offline evaluations of Vivek's recorded clips pulled from RMX3392, not live audience-facing runs. Dataset: **321 real clips** = 200 Train (5 takes × 40 words), 81 Test (2–3 takes × 40 words), 40 OOV (36 unseen words + 4 still/blink controls). Audit: 40/40 words healthy, 0 corrupt/dark/flat clips. Clips stay outside the repository.

### Real held-out VSR (Vivek's face, RMX3392 recordings)

| Configuration | Vocab | Held-out clips | Top-1 | Top-3 | OOV rejection |
|---|---|---:|---:|---:|---|
| Hybrid A+B (80/20, calibrated, no LM) | 40 words (`Core-40`, default) | 81 Test | 39.5% | 74.1% | 45.0% @ 9.9% FR (40 OOV clips) |
| Hybrid A+B (80/20, calibrated, no LM) | 25 words (`Core-25`, Diagnostics) | 50 Test | 54.0% | 80.0% | 42.5% @ 8.0% FR |
| Hybrid A+B + ICU N-gram LM (canonical ICU seed sentences, offline) | 40 words | 264 combos | 76.6% | 87.2% word Top-3 | Full-sentence Top-3: 17.4% → 65.2%; `"i need blanket"` 0/8 → 8/8 |

- OOV rejection `45.0% @ 9.9% FR` means 45.0% of the 40 out-of-vocabulary clips were rejected at a 9.9% false-rejection rate on in-vocabulary clips.
- Isolated-word accuracy (no LM) is modest: Top-1 39.5% on 40 words. The product relies on Top-3 candidates the user confirms, plus gaze and the LM, rather than on Top-1 alone.

### 1→5 shot learning curve (Engine A, 81 held-out Test clips, 40 words)

| Enrolled takes per word | Top-3 |
|---:|---:|
| 1 | 43.2% |
| 5 | 69.1% (+25.9 pts) |

Recorded-take enrollment, not live confirmations. Full 1–5 curve: `PITCH_CHEATSHEET.md` §3B.

### Real on-device performance (RMX3392, Android 14)

| Metric | Measured value | Condition |
|---|---|---|
| MediaPipe FaceLandmarker GPU live throughput | 24.9–27 fps (22–27 ms median, 34–35 ms p90) | Live front camera, `480×640` upright |
| ONNX INT8 encoder (`vsr_encoder_int8.onnx`), CPU EP (default) | 317.3 ms median, 321.5 ms mean, 394.6 ms p90 (`dim=768`, `norm=1.000000`) | CPU EP, 4 threads, `run_onnx_bench_adb.py`, 20 runs on RMX3392 |
| ONNX INT8 encoder (`vsr_encoder_int8.onnx`), XNNPACK EP (tested and rejected) | 413.2 ms median, 426.6 ms mean, 513.0 ms p90 (+95.9 ms slower median than CPU EP on QLinear/ConvInteger INT8 ops) | XNNPACK EP, 4 threads, `run_onnx_bench_adb.py`, 20 runs on RMX3392; default reverted to CPU EP (`useXnnpack=false`) |
| Offline Android TTS (`"I need water"`) | 145 ms to `onStart`, 0 errors | `en-IN`, offline, RMX3392 |
| Bundled EN/HI/KN offline Emergency WAVs | 0 errors | 24 bundled WAVs via `AudioTrack`; `BUILD_LOG.md` records playback across EN/HI/KN `P02` |

The ONNX CPU median of 317.3 ms is above the `<250 ms` target. Say so if asked. XNNPACK was measured on RMX3392 and was slower (413.2 ms median), so the demo build uses the CPU EP.

### PENDING: not yet phone-verified

- **Live Gaze 30-pick accuracy and 2-minute 0-false-positive Midas check on RMX3392:** PENDING until Vivek's 02:30 session. Gaze selector results so far are JVM unit tests only (`:core-gaze:test`), not a phone measurement.
- **Finish Line 3× consecutive Airplane Mode run (Gates 1–8) on RMX3392:** PENDING until Vivek's 02:30 session. Do not claim finish-line completion or the `v1.0-core-demo` tag until `BUILD_LOG.md` records it.
- **Live (audience-facing) VSR accuracy:** PENDING. The numbers above are from recorded clips. Do not quote them as results of the live demo.

## Prepare before the audience

- Confirm with Vivek that RMX3392 and the current integrated build are ready. Keep the phone in Airplane Mode throughout the offline demonstration. Charge it, raise media volume, grant camera permission, and position the front camera with good lighting. Confirm the emergency phrases are audible in each language.
- Stage `face_landmarker.task` and `vsr_encoder_int8.onnx` locally in `android/app/src/main/assets/models/` before building. These are gitignored: never commit model binaries or raw face recordings. Verify bundled offline emergency audio is in the APK. Arbitrary Kannada Word Mode speech may need the offline `kn-IN` speech pack (unverified offline on RMX3392); bundled Kannada emergency audio is the safer offline closer.
- From the repository root in PowerShell, build and inspect the APK:

```powershell
Push-Location android
.\gradlew.bat :core-vision:test :core-gaze:test :core-lm:test :core-vsr:test :app:testDebugUnitTest :app:assembleDebug
Pop-Location
python android/scripts/demo_preflight.py --repo-only --apk android/app/build/outputs/apk/debug/app-debug.apk
```

- Install on the demo phone and run phone preflight:

```powershell
adb -s EILZRCFQLZIZ6H6P install -r android/app/build/outputs/apk/debug/app-debug.apk
python android/scripts/demo_preflight.py --serial EILZRCFQLZIZ6H6P --apk android/app/build/outputs/apk/debug/app-debug.apk
```

Resolve FAILs and review WARNs before proceeding. Preflight checks device, battery, media volume, Airplane Mode, installation, camera permission, assets and recording folders; a folder count alone does not establish enrollment or recognition readiness. To enroll Vivek's recorded Train clips, use Settings → Enroll Recorded Train Clips (idempotent).

## Rehearsal and benchmark commands

Run from the repository root, with private output outside the repository.

RMX5108 (development and UI rehearsal):

```powershell
python android/scripts/run_onnx_bench_adb.py --serial VCU4AAP7KVN7FQGQ
python android/scripts/run_finish_line_3x.py --serial VCU4AAP7KVN7FQGQ --runs 3 --out-dir C:/Temp/lazarus-rmx5108-e2e
```

RMX3392 (authorized demo phone; only with Vivek's go-ahead):

```powershell
python android/scripts/run_onnx_bench_adb.py --serial EILZRCFQLZIZ6H6P
python android/scripts/gaze_accuracy_test.py --serial EILZRCFQLZIZ6H6P --mode both
```

The benchmark measures encoder timing, not lip-reading accuracy. The finish-line wrapper runs preflight and consecutive UI smoke cycles, captures logcat and writes reports. Its smoke flow taps `i → need → water`, undoes `water`, then explicitly speaks `i → need`; it is not the live `blanket` demo. It checks playback logs, not audible speaker output, and does not measure live face recognition. Its centre re-arm check can report not applicable when no gaze events are present; that is not proof of live gaze behavior. Inspect the report and failures, listen to the device, and test live gaze separately. A wrapper PASS does not establish that all finish-line gates passed.

Finish-line status: **PENDING: not yet measured on phone**. `BUILD_LOG.md` requires all finish-line gates on RMX3392 in Airplane Mode, 3 consecutive runs with 0 crashes, a build-log update and the `v1.0-core-demo` tag before stretch work, followed by Vivek's explicit OK. Do not invent missing criteria or claim completion from the smoke report.

## Live sequence and spoken guide

Timed 3:00 version with exact spoken lines: `DEMO_SCRIPT_3MIN.md` (`0:00–0:25` hook + Airplane Mode, `0:25–0:50` Emergency EN, `0:50–1:10` calibration, `1:10–1:55` Word Mode, `1:55–2:15` learning meter, `2:15–2:32` OOV, `2:32–2:45` Undo, `2:45–3:00` Hindi/Kannada closer). Fallbacks per beat:

1. **Offline emergency:** Show Airplane Mode. Open Emergency, tap a phrase in English, then select Hindi and Kannada and tap the corresponding phrase. Listen for each bundled clip. Say: “These emergency phrases play locally without a network.” If a clip is silent, check media volume and the selected language; if unresolved, say playback is unverified and continue without claiming it worked.
2. **Gaze calibration:** Open gaze calibration and follow the displayed targets. Say: “We calibrate to the person using the device; returning to centre re-arms the next selection.” Live gaze accuracy is PENDING. If calibration or gaze selection fails, use touch for the remaining controls and disclose that gaze is not verified in this demonstration.
3. **Word Mode:** With Vivek on RMX3392, mouth “I”, select the intended candidate from the displayed Top-3, then repeat for “need” and “blanket”. Show the sentence, explicitly activate the Speak chip, and listen. Say: “The candidate choices let the user confirm each word before speaking the sentence.” Isolated Top-1 is 39.5% on held-out clips, so expect to pick from Top-3. If a word is absent or incorrect, do not call it recognized; use a visible candidate by touch only if available, or explain the failure and move to the emergency menu. If sentence speech fails, show the text without claiming audible output.
4. **Learning meter:** Point to the meter and describe it as the app's displayed learning progress. The measured learning evidence is the 1→5 shot curve (Top-3 `43.2%` → `69.1%`); the meter itself is not a measured accuracy. If it is absent or unchanged, say so and skip the claim.
5. **Out-of-vocabulary:** Attempt a word outside the configured vocabulary and look for “Not sure”. Say: “When the system is uncertain, it can ask rather than assert a word.” Measured OOV rejection is 45.0% at 9.9% FR, so rejection is not guaranteed. If it does not appear, disclose the result; never force or stage the indicator.
6. **Undo:** Use Undo and show the last confirmed word disappearing from the sentence. If it does not, state that Undo did not work and avoid claiming a correction.
7. **Closer:** Return to Emergency and tap the Hindi and Kannada phrases. Say: “The offline emergency phrases remain available as a fallback.” If playback fails, disclose it and show the on-screen phrase instead.

## Judge Q&A (5 tough questions)

**1. Does anything leave the phone? How do we know?**
The app is built to run fully on device: MediaPipe face landmarks, the ONNX encoder, the N-gram LM, offline TTS and bundled Emergency audio all run locally, and personalization lives in a local Room database. We demonstrate this in Airplane Mode. We have not published a network-traffic audit, so we point to the Airplane Mode demo rather than claim a measured count of cloud calls.

**2. What stops accidental speech?**
Three layers. The Centre Re-Arm Rule (`900 ms` settle grace / glance-away arming) means a selection must return to centre before the next one can fire. A blink gate in the gaze selector filters blinks. Word Mode never auto-speaks: speaking needs an explicit Speak tap or the gaze Speak chip. Only Emergency cards speak immediately, by design. These behaviors pass JVM unit tests (`:core-gaze:test` 34/34); the live phone gaze check is PENDING.

**3. How does it adapt to one person, and can mistakes be undone?**
The user enrolls with 5 takes per word (a recorded 5-shot enrollment), and confirmed words are added as online exemplars. The measured effect on held-out clips is Top-3 `43.2%` with 1 take rising to `69.1%` with 5. Undo is atomic: it removes the last confirmed word from the sentence and reverses its online exemplar and LM count together.

**4. Are the accuracy numbers honest? Top-1 looks low.**
Yes, Top-1 is modest and we say so: 39.5% on 81 held-out Test clips (40 words), 54.0% on 50 clips for the 25-word `Core-25` set. These are Vivek's clips only, from one healthy volunteer on RMX3392, evaluated offline on held-out takes, not a population result. We design around that: the user sees Top-3 (74.1% on 40 words, 80.0% on `Core-25`) and confirms by gaze; the ICU N-gram LM raises word Top-3 to 87.2% and full-sentence Top-3 from 17.4% to 65.2% on canonical ICU seed sentences. The LM figure applies to those seed sentences, not free speech. Live gaze accuracy and the 3× Airplane Mode run are PENDING. If asked about XNNPACK: we measured it on RMX3392 (413.2 ms median vs 317.3 ms for the CPU EP) and kept the CPU EP.

**5. Is this a medical device?**
No. It is a prototype tested on healthy volunteers. It is not a cleared medical device, has not been validated with patients, and must not be relied on for clinical communication or emergencies. The bundled Emergency phrases are a demonstration of offline fallback, not a safety guarantee.

## Measurement disclosure

Quote only the numbers in **Real Measured Numbers**, with their sample counts and conditions. Do not quote accuracy or latency from a rehearsal on RMX5108, a unit test, a JVM simulation, an alternate face, or a proposed target as a measured demo result. Record any future result only from authorized actual tests, with device and conditions, and update `BUILD_LOG.md` through the orchestrator.
