# Judge demo runbook

This is a prototype tested on healthy volunteers, **not a cleared medical device**. Numbers in this runbook match the verified `release/v1-demo` brightness-only evaluation (**240 Train / 81 Test / 40 OOV**, Vivek's face on `RMX3392`) and `BUILD_LOG.md` (Dec 12, 2026). Anything not listed under **Real Measured Numbers** is **PENDING** and must not be presented as measured. Timed stage script: `DEMO_SCRIPT_3MIN.md`; full number tables: `PITCH_CHEATSHEET.md` §3.

**Locked live sequence:** `"i feel pain"` → `"i want blanket"` → `"call nurse please"` → **Emergency menu (EN/HI/KN)**.

**Vocabulary:** **Core-40** (all 40 core words kept) is the default. `Core-25` is a Diagnostics toggle only; do not switch to it on stage.

## Device roles

- **RMX3392** (Realme 9 Pro+, Android 14, serial `EILZRCFQLZIZ6H6P`): Vivek's authorized demo and accuracy phone. Run the integrated `release/v1-demo` build, preflight, benchmarks, venue gaze tuning, and the live demo here.
- **RMX5108** (serial `VCU4AAP7KVN7FQGQ`): Utkarsh's development, UI, and gaze rehearsal phone. Use it for UI smoke, gaze rehearsal, and ONNX development checks only.
- **Metric rule:** every lip-reading metric comes strictly from Vivek's face on `RMX3392`. Never infer a lip-reading or live-gaze number from `RMX5108`, a UI smoke run, a unit test, a JVM simulation, or another person's face.

## Real Measured Numbers

All figures below reflect the current brightness-only `release/v1-demo` build on Vivek's recorded clips pulled from `RMX3392`, not live audience-facing runs. Dataset: **361 real clips** = **240 Train** (40 core words), **81 Test** (held-out clips across 40 core words), **40 OOV** (36 unseen words + 4 still/blink controls). Clips stay outside the repository.

### Real held-out VSR (Vivek's face, `RMX3392` recordings, brightness-only `release/v1-demo`)

| Configuration | Vocab | Held-out sample | Top-1 | Top-3 | OOV / Sentence pass |
|---|---|---|---:|---:|---|
| **Hybrid A+B + ICU 3-gram LM (`alpha=0.20`)** | **40 words (`Core-40`, default)** | **264** 3-word seed combos | **80.0%** | **87.7%** | **66.7% 3-word sentence pass (176/264)**; `"i feel pain"`, `"i want blanket"`, `"call nurse please"` all pass **8/8 (100%)** |
| **Hybrid A+B (80/20, no LM) — app classifier** | **40 words (`Core-40`, default)** | **81 Test** | **56.8%** | **79.0%** | **47.5% full-gate OOV rejection** (40 OOV clips) |
| Engine A (`vsr_encoder_int8.onnx`, 768-D, no LM) | 40 words | 81 Test | — | **76.5%** | Brightness-only `clip_meanshift` |
| Engine B (Sakoe-Chiba DTW, 128-D, no LM) | 40 words | 81 Test | — | **39.5%** | Articulatory fallback (zero pretrained weights) |

- **OOV rejection `47.5% full-gate`** means 47.5% of the 40 out-of-vocabulary clips are caught by the full rejection gate.
- Standalone isolated-word Top-1 (no LM) is **56.8%** on 40 words (`79.0%` Top-3). The product relies on Top-3 candidates the user confirms (via gaze or verified tap-to-pick fallback) plus the ICU 3-gram LM (`alpha=0.20`), rather than on Top-1 alone.

### Personalization learning curve (Engine A, brightness-only `clip_meanshift`, 81 held-out Test clips, 40 words)

| Enrolled takes per word | Top-3 |
|---|---:|
| 1 take (200-Train subset) | 42.0% |
| 5 takes (200-Train subset) | 75.3% (`+33.3 pts`, mean rank `10.58 → 4.59`) |
| 240 Train (current `release/v1-demo`) | **76.5%** (Hybrid 80/20: **79.0%**) |

Recorded-take enrollment, not live confirmations. Full 1–5 curve: `PITCH_CHEATSHEET.md` §3B.

### Real on-device performance (`RMX3392`, Android 14)

| Metric | Measured value | Condition |
|---|---|---|
| MediaPipe FaceLandmarker GPU live throughput | **24.9–27.6 fps** (**22–29 ms** median) | Live front camera, `RMX3392` |
| ONNX INT8 encoder (`vsr_encoder_int8.onnx`), CPU EP (default) | **317.3 ms** median, 321.5 ms mean, **395 ms** p90 (`394.6 ms` exact; `dim=768`, `norm=1.000000`) | CPU EP, 4 threads, `run_onnx_bench_adb.py`, 20 runs on `RMX3392` |
| ONNX INT8 encoder (`vsr_encoder_int8.onnx`), XNNPACK EP (tested and rejected) | 413.2 ms median, 426.6 ms mean, 513.0 ms p90 (+95.9 ms slower median than CPU EP on QLinear/ConvInteger INT8 ops) | XNNPACK EP, 4 threads, `run_onnx_bench_adb.py`, 20 runs on `RMX3392`; default reverted to CPU EP (`useXnnpack=false`) |
| Offline Emergency WAVs (EN/HI/KN) | **24 offline EN/HI/KN WAV clips**, 0 playback errors | Bundled WAVs via `AudioTrack` across EN/HI/KN |
| Offline Android TTS (`"I need water"`) | 145 ms to `onStart`, 0 errors | `en-IN`, offline, `RMX3392` |
| Tap-to-pick fallback | **Verified** | Confirmed touch fallback across Word Mode and Emergency cards |

The ONNX CPU median of **317.3 ms** (**395 ms** p90) is above the `<250 ms` target. Say so if asked. XNNPACK was measured on `RMX3392` and was slower (413.2 ms median), so the demo build uses the CPU EP.

### PENDING / Venue-tuned: not yet phone-verified

- **Live gaze threshold tuning & benchmark on `RMX3392`:** live gaze thresholds are tuned at the venue for stage lighting and stand angle. Live Gaze 30-pick accuracy and 2-minute 0-false-positive Midas check remain PENDING — **never fabricate or quote a live gaze accuracy number.** Gaze selector logic is unit-tested on JVM (`:core-gaze:test`), not yet logged as a live phone accuracy benchmark.
- **Finish Line 3× consecutive Airplane Mode run (Gates 1–8) on `RMX3392`:** PENDING until recorded in `BUILD_LOG.md`.
- **Live (audience-facing) VSR accuracy:** PENDING. The numbers above are from recorded clips. Do not quote them as results of the live demo.

## Prepare before the audience

- Confirm with Vivek that `RMX3392` and the current `release/v1-demo` build are ready. Keep the phone in **Airplane Mode** throughout the offline demonstration. Charge it, raise media volume, grant camera permission, position the front camera with good lighting, and **tune live gaze thresholds at the venue**. Confirm the 24 bundled offline EN/HI/KN emergency clips are audible and verify **tap-to-pick fallback** works cleanly.
- Stage `face_landmarker.task` and `vsr_encoder_int8.onnx` locally in `android/app/src/main/assets/models/` before building. These are gitignored: never commit model binaries or raw face recordings. Arbitrary Kannada Word Mode speech may need the offline `kn-IN` speech pack (unverified offline on `RMX3392`); the 24 bundled EN/HI/KN Emergency WAV clips are the verified offline multilingual closer.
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

Resolve FAILs and review WARNs before proceeding. Preflight checks device, battery, media volume, Airplane Mode, installation, camera permission, assets, and recording folders; a folder count alone does not establish enrollment or recognition readiness. To enroll Vivek's **240 recorded Train clips**, use Settings → Enroll Recorded Train Clips (idempotent).

## Rehearsal and benchmark commands

Run from the repository root, with private output outside the repository.

`RMX5108` (development and UI rehearsal):

```powershell
python android/scripts/run_onnx_bench_adb.py --serial VCU4AAP7KVN7FQGQ
python android/scripts/run_finish_line_3x.py --serial VCU4AAP7KVN7FQGQ --runs 3 --out-dir C:/Temp/lazarus-rmx5108-e2e
```

`RMX3392` (authorized demo phone; only with Vivek's go-ahead):

```powershell
python android/scripts/run_onnx_bench_adb.py --serial EILZRCFQLZIZ6H6P
python android/scripts/gaze_accuracy_test.py --serial EILZRCFQLZIZ6H6P --mode both
```

The benchmark measures encoder timing, not lip-reading accuracy. The finish-line wrapper runs preflight and consecutive UI smoke cycles, captures logcat, and writes reports. It checks playback logs, not audible speaker output, and does not measure live face recognition. Its centre re-arm check can report not applicable when no gaze events are present; that is not proof of live gaze behavior. Inspect the report and failures, listen to the device, and test live gaze separately.

## Live sequence and spoken guide

Timed 3:00 version with exact spoken lines: `DEMO_SCRIPT_3MIN.md` (`0:00–0:20` hook + Airplane Mode, `0:20–0:35` calibration, `0:35–1:10` `"i feel pain"`, `1:10–1:35` `"i want blanket"` + learning meter, `1:35–2:05` `"call nurse please"` + Undo, `2:05–2:25` OOV, `2:25–3:00` Emergency menu EN/HI/KN + disclaimer). Fallbacks per beat:

1. **Airplane Mode & 5 s gaze calibration:** Show Airplane Mode ON in the status bar. Open gaze calibration (tuned at the venue) and follow Centre → Left → Right. Say: “We calibrate to the person and lighting; returning to centre re-arms the next selection.” Live gaze accuracy is PENDING (no fabricated live gaze numbers). If calibration or live gaze misbehaves under stage lights, switch immediately to the **verified tap-to-pick fallback** and disclose it plainly.
2. **Sentence 1 — `"i feel pain"`:** With Vivek on `RMX3392`, mouth `"i"`, `"feel"`, `"pain"`, confirming each word from Top-3 (Top-1 Centre, Top-2 Left, Top-3 Right; Look Up = Retry). Show Centre Re-Arm (`900 ms`) holding steady after a Centre pick. Show Word Mode never auto-speaks, then explicitly activate the **Speak chip** so `"i feel pain"` plays. If a word misses Top-3, retry once via Look Up; if still absent, never call it recognized — explain the miss and continue.
3. **Sentence 2 — `"i want blanket"` + Learning meter:** Mouth `"i"`, `"want"`, `"blanket"` and explicitly activate **Speak**. Explain the ICU 3-gram LM (`alpha=0.20`, `87.7%` Word Top-3 / `80.0%` Word Top-1; `66.7%` 3-word sentence pass `176/264`; all 3 demo sentences `8/8`). Point to the **"Learning your lips"** meter as on-screen progress (measured evidence is the recorded curve: Engine A `42.0% → 75.3%` over 1→5 takes and `76.5%` on 240 Train; the meter itself is not a measured accuracy).
4. **Sentence 3 — `"call nurse please"` + Atomic Undo:** Mouth `"call"`, `"nurse"`, `"please"` and explicitly activate **Speak**. Then tap **Undo** and show `"please"` disappearing from the sentence while rolling back the stored exemplar and LM count atomically. If Undo does not take, say so plainly and do not claim a correction.
5. **Out-of-vocabulary ("Not sure, try again"):** Mouth a word outside the 40-word vocabulary and look for `"Not sure, try again"`. Measured OOV rejection is **47.5% full-gate** across 40 OOV clips, so rejection is not guaranteed. If it shows candidates instead, disclose it plainly and note that explicit confirmation + explicit Speak still block unintended speech; never force or stage the indicator.
6. **Emergency menu (EN / HI / KN) closer + disclaimer:** Tap the red **SOS** bar to open the Emergency menu. Tap/dwell an English phrase, then switch to **Hindi** and **Kannada** and tap a phrase in each language to play from the **24 bundled offline EN/HI/KN WAV clips**. If a clip is silent, check media volume once; if unresolved, say playback is unverified and show the card text. Close with the explicit disclaimer: research prototype tested on healthy volunteers, **not a cleared medical device**.

## Judge Q&A (5 tough questions)

**1. Does anything leave the phone? How do we know?**
The app is built to run fully on device: MediaPipe face landmarks (`24.9–27.6 fps` GPU), the INT8 ONNX encoder (`317.3 ms` median CPU EP), the ICU 3-gram LM (`alpha=0.20`), offline TTS, and all 24 bundled EN/HI/KN Emergency WAV clips run locally, with personalization in a local Room database. We demonstrate this in Airplane Mode. We have not published a network-traffic audit, so we point to the Airplane Mode demo rather than claim a measured count of cloud calls.

**2. What stops accidental speech?**
Four layers. The lip-capture and gaze-confirmation FSM states are strictly disjoint. The **Centre Re-Arm Rule (`900 ms` settle grace / glance-away arming)** prevents a resting gaze on Centre from auto-confirming immediately. A blink gate filters blinks. Word Mode never auto-speaks: speaking requires an explicit Speak tap or gaze Speak chip (only Emergency cards speak immediately, by design). Live gaze thresholds are tuned at the venue and **tap-to-pick fallback is verified**; live gaze accuracy benchmarks on `RMX3392` remain PENDING.

**3. How does it adapt to one person, and can mistakes be undone?**
The user enrolls recorded takes per word (currently **240 Train** clips across 40 core words), and confirmed words are added as online exemplars. On 81 held-out Test clips (brightness-only `clip_meanshift`), Engine A rises from `42.0%` Top-3 with 1 take to `75.3%` with 5 takes (`+33.3 pts`), reaching `76.5%` on the 240-Train set (`79.0%` Hybrid 80/20). **Undo** is FIFO-serialized and atomic: it removes the last confirmed word from the sentence and reverses its online exemplar and LM count together.

**4. Are the accuracy numbers honest? What are the limits?**
Yes, and we state every condition. All lip-reading numbers come from Vivek's face on `RMX3392` (**240 Train / 81 Test / 40 OOV**, brightness-only `release/v1-demo`), evaluated offline on held-out clips — not a multi-patient population study. Standalone without LM: **79.0% Top-3 / 56.8% Top-1** for Hybrid 80/20 (Engine A `76.5%` Top-3, Engine B `39.5%` Top-3), and **47.5% full-gate** OOV rejection across 40 OOV clips. With the ICU 3-gram LM (`alpha=0.20`), canonical 3-word seed sentences reach **87.7% Word Top-3 / 80.0% Word Top-1** and **66.7% 3-word sentence pass (176/264)**, with all 3 demo sentences (`"i feel pain"`, `"i want blanket"`, `"call nurse please"`) passing **8/8 (100%)** — applicable to those canonical ICU patterns, not free speech. ONNX CPU EP latency (`317.3 ms` median, `395 ms` p90) is above the `<250 ms` target; XNNPACK (`413.2 ms` median) was tested and rejected. Live gaze accuracy and the 3× Airplane Mode Finish Line run remain PENDING.

**5. Is this a medical device?**
No. It is a research prototype tested on healthy volunteers. It is not a cleared medical device, has not been validated with patients, and must not be relied on for clinical communication or emergencies. The 24 bundled Emergency WAV clips demonstrate an offline fallback, not a clinical safety guarantee.

## Measurement disclosure

Quote only the numbers in **Real Measured Numbers**, with their sample counts and conditions. Do not quote accuracy or latency from a rehearsal on `RMX5108`, a unit test, a JVM simulation, an alternate face, or a proposed target as a measured demo result. Never fabricate live gaze numbers. Record any future result only from authorized actual tests, with device and conditions, and update `BUILD_LOG.md` through the orchestrator.
