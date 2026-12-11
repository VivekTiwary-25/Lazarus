# Lazarus — HACK-Z 2026 Pitch Cheat-Sheet

> **Event:** HACK-Z 2026 (Dec 12, 2026) · **Speaker:** Vivek · **Demo phone:** Realme 9 Pro+ `RMX3392` (Android 14, Dimensity 920), Airplane Mode
> **Disclosure:** Research prototype tested on healthy volunteers — **NOT a cleared medical device**, not validated on patients.
> **Numbers:** every figure is copied from `BUILD_LOG.md` §2 (Vivek's face, `RMX3392`). Lip-reading figures are offline evaluations of recorded clips, not live-demo results.
> **Related:** timed stage script → `DEMO_SCRIPT_3MIN.md`; setup, fallbacks, Judge Q&A → `DEMO_RUNBOOK.md`.

---

## 1. 30-Second Opening Hook

> "Imagine waking up in an ICU with a breathing tube. You are awake, aware, and too weak to type. You can still move your lips and your eyes.
> **Lazarus** turns an ordinary Android phone into an **offline, hands-free voice bridge**: **lips suggest → eyes confirm → the phone learns → the phone speaks.**
> One front camera, Airplane Mode: silent lip-reading, Top-3 gaze confirmation with **Centre Re-Arm safety**, on-device learning with **atomic Undo**, and offline **English, Hindi and Kannada** emergency speech. It is a prototype tested on healthy volunteers, not a medical device."

---

## 2. Demo Beats (3:00 — full script in `DEMO_SCRIPT_3MIN.md`)

| Time | Beat | Key line |
|---|---|---|
| `0:00–0:25` | ICU hook + Airplane Mode check | "Ordinary phone, no network, everything runs here." |
| `0:25–0:50` | Emergency EN (tap / dwell) | Cards speak immediately from bundled offline audio. SOS bar only opens the menu. |
| `0:50–1:10` | 5 s gaze calibration | Centre → Left → Right. Touch backup if gaze misbehaves. |
| `1:10–1:55` | Hero Word Mode: "I" → "need" → "blanket" | Top-1 Centre, Top-2 Left, Top-3 Right, Look Up = Retry. Centre Re-Arm (`900 ms` settle grace / glance-away arming). ICU N-gram LM. Explicit Speak chip only. |
| `1:55–2:15` | "Learning your lips" + 1→5 shot recovery | Top-3 `43.2%` → `69.1%` (81 Test clips). |
| `2:15–2:32` | OOV "Not sure, try again" | `45.0%` rejection @ `9.9%` FR (40 OOV clips). Disclose misses; never stage. |
| `2:32–2:45` | Atomic Undo | Removes the word and rolls back the stored exemplar and LM count. |
| `2:45–3:00` | Hindi & Kannada Emergency closer + disclaimer | Bundled offline audio; prototype, healthy volunteers, not a medical device. |

**Vocabulary:** **Core-40** (all 40 core words kept) is the default. `Core-25` is a Diagnostics toggle only.

---

## 3. Real Measured Numbers (`BUILD_LOG.md` — Vivek's face on `RMX3392`, Android 14)

**Dataset:** **321 real clips** pulled from `RMX3392` (stored outside git): **200 Train** (5 takes × 40 words), **81 Test** (2–3 takes × 40 words), **40 OOV** (36 unseen words + 4 still/blink controls). Audit: 40/40 words healthy, 0 corrupt/dark/flat clips. ONNX INT8 vs FP32 real-clip parity (`check_android_parity.py`): `cosine = 0.997415`, `max_abs_diff = 0.011314`, `norm = 1.000000` (PASS).

### A. Held-out lip-reading evaluation (offline, recorded clips)

| Configuration | Vocab | Held-out clips | Top-1 | Top-3 | OOV rejection (at FR) |
|---|---|---:|---:|---:|---|
| Engine A (`vsr_encoder_int8.onnx`, 768-D, no LM) | 40 words | 81 Test | 40.7% | 69.1% | 37.5% @ 9.9% FR (`tau=0.844`) |
| Engine B (Sakoe-Chiba DTW, 128-D, no LM) | 40 words | 81 Test | 18.5% | 34.6% | 22.5% @ 8.6% FR (`tau=0.993`) |
| Hybrid A+B (65/35, no LM) | 40 words | 81 Test | 42.0% | 71.6% | — |
| **Hybrid A+B (80/20, calibrated, no LM) — app classifier** | **40 words (`Core-40`)** | 81 Test | **39.5%** | **74.1%** | **45.0% @ 9.9% FR** (`tau=0.868`) / 62.5% @ 13.6% FR (`tau=0.890`) |
| Hybrid A+B (80/20, calibrated, no LM) | 25 words (`Core-25`, Diagnostics) | 50 Test | 54.0% | 80.0% | 42.5% @ 8.0% FR / 50.0% @ 14.0% FR |
| Hybrid A+B + ICU N-gram LM (canonical ICU seed sentences, offline) | 40 words | 264 combos | 76.6% (+39.4 pts) | 87.2% (+31.5 pts) | Full-sentence Top-3 `17.4% → 65.2%`; `"i need blanket"` `0/8 → 8/8` |

OOV rows use the 40 OOV clips; FR = false rejection of in-vocabulary clips. The LM row applies to canonical seed sentences, not free speech.

### B. 1→5 shot learning curve (Engine A, 81 Test clips, 40 words)

| Enrolled takes / word | 1 | 2 | 3 | 4 | **5** |
|---|---:|---:|---:|---:|---:|
| Top-1 / Top-3 | 27.2% / 43.2% | 32.1% / 51.9% | 33.3% / 60.5% | 37.0% / 66.7% | **40.7% / 69.1%** (+25.9 pts Top-3) |
| Mean correct rank | 10.54 | 7.07 | 5.30 | 4.88 | **4.63** |

Recovery ranks (1→5 takes): `worse` `25→5→1→1→1` and `29→8→2→1→1`; `family` `37→2→1→2→1`; `medicine` `38→5→2→2→1`. These are recorded-take enrollments, not live confirmations.

### C. On-device performance (`RMX3392`, Android 14) and pending gates

| Metric | Value / status | Condition |
|---|---|---|
| Cold launch `WaitTime` | `2,509 ms` (`TotalTime 2,494 ms`) | `adb shell am start -W --ez skip_calib true` |
| MediaPipe FaceLandmarker GPU | `24.9–27 fps` (`22–27 ms` median, `34–35 ms` p90) | Live front cam, `480×640` upright |
| Offline Android TTS (`"I need water"`) | `145 ms` to `onStart`, 0 errors | `en-IN` offline |
| Bundled EN/HI/KN Emergency WAVs | 0 errors (EN/HI/KN `P02`) | 24 bundled WAVs via `AudioTrack` |
| ONNX INT8 encoder, **CPU EP 4T (default)** | **Median `317.3 ms`**, mean `321.5 ms`, p90 `394.6 ms` (min `213.1`, max `456.0`) | `run_onnx_bench_adb.py`, **20 runs** on `RMX3392`; above the `<250 ms` target |
| ONNX INT8 encoder, XNNPACK EP 4T (**rejected**) | Median `413.2 ms`, mean `426.6 ms`, p90 `513.0 ms` (`+95.9 ms` vs CPU EP) | **20 runs** on `RMX3392`; default kept `useXnnpack=false` |
| **Live Gaze 30-pick + 2-min 0-FP Midas check** | **PENDING** (Vivek's 02:30 session) | `gaze_accuracy_test.py --serial EILZRCFQLZIZ6H6P --mode both`; only JVM `:core-gaze:test` 34/34 so far |
| **Finish Line 3× consecutive Airplane Mode run (Gates 1–8)** | **PENDING** (Vivek's 02:30 session) | `RMX3392`, 0 crashes, before tag `v1.0-core-demo` |

*Known limitation:* arbitrary Kannada sentences in Word Mode need the `kn-IN` offline speech pack (unverified on `RMX3392`). Emergency Kannada works offline via bundled WAVs.

---

## 4. Architecture At-a-Glance

```text
Front Cam (CameraX) ─► [:core-vision] MediaPipe FaceLandmarker GPU (24.9–27 fps)
                        ├─► mouth ROI (0.78 scale) + 128-D articulatory + visual VAD (5f pre-roll)
                        └─► raw gaze signal (OneEuroFilter + LoadGovernor)
                                   │
   ┌───────────────────────────────┴─────────────────────────────┐
   ▼ LISTENING_LIPS / CAPTURING_WORD (disjoint from gaze)        ▼ GAZE_CONFIRMING
[:core-vsr] Hybrid 80/20                                  [:core-gaze] GazeSelectorImpl
  • A: 768-D INT8 ONNX encoder (T=29), CPU EP 4T            • 5 s calibration + blink gate
  • B: 128-D Sakoe-Chiba DTW                                • L/C/R/Up dwell, Speak chip
  • OOV gate calibrated on 321 real clips                   • Centre Re-Arm (900 ms)
  • Room DB + atomic Undo
   │                                                            │
   ▼                                                            ▼
[:core-lm] IcuNgramLm (Add-k 1/2/3-gram, 40 ICU seeds, online inc + exact Undo dec) ─► [:app] Jetpack Compose
  24 bundled offline EN/HI/KN WAVs + offline Android TTS · 100% on device, no cloud
```

---

## 5. Pitch Rules & Guardrails

- **No hype words.** Never claim primacy or invention (no "world's #1", no "brand-new invention", no "game-changing leap"). If asked about prior work: *"The pieces exist in labs or on expensive hardware; we put them in one offline Android workflow."*
- **Disclaimer, every time:** prototype tested on healthy volunteers — not a cleared medical device, not validated on patients, not for clinical use.
- **Quote numbers only with their sample count and condition:** `81` Test, `50` Test (`Core-25`), `264` seed combos, `40` OOV, `200` Train, `20` ONNX runs on `RMX3392`. Never cite JVM unit tests or `RMX5108` rehearsals as live phone accuracy. Say PENDING for the Live Gaze 30-pick / Midas check and the 3× Airplane Mode run until `BUILD_LOG.md` records them.
- **Be honest about limits:** isolated Top-1 is modest (`39.5%` on 40 words, `54.0%` on `Core-25`), so the workflow centres on Top-3 confirmation plus the ICU LM. CPU EP latency (`317.3 ms` median) is above the `<250 ms` target; XNNPACK (`413.2 ms` median) was tested and rejected.
- **Safety layers:** disjoint FSM (`LISTENING_LIPS` vs `GAZE_CONFIRMING`), Centre Re-Arm (`900 ms`), blink gate, no auto-speak in Word Mode (explicit Speak tap / chip only; Emergency cards speak immediately by design).
