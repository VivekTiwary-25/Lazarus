# Lazarus — HACK-Z 2026 Pitch Script & Judge Cheat-Sheet

> **Event:** HACK-Z 2026 (Dec 12, 2026) · **Demo Device:** Realme 9 Pro+ `RMX3392` (Android 14, Dimensity 920, Airplane Mode) · **Speaker:** Vivek  
> **Disclosure:** Research prototype tested on healthy volunteers — **NOT a cleared medical device**. Zero fabricated numbers; every figure below is copied directly from `BUILD_LOG.md`.

---

## 1. 30-Second Opening Hook (~75 words)

> "Imagine waking up in an ICU with a breathing tube or tracheostomy. You are completely awake, completely aware, and too weak to type — you can move your lips, but no sound comes out.  
> **Lazarus** turns any standard Android phone into an **offline, hands-free voice bridge**: **lips suggest → eyes confirm → the phone learns → the phone speaks.**  
> Using one front camera in Airplane Mode, it combines silent lip-reading, Top-3 gaze confirmation with **Centre Re-Arm safety**, on-device personal learning with **atomic Undo**, and offline **English, Hindi, and Kannada** emergency speech. It is a prototype tested on healthy volunteers, not a medical device."

---

## 2. 2-Minute Live Demo Beat Sheet (Locked 7-Step Finish Line)

| Time | Beat | On-Screen Action (`RMX3392`) | Spoken Cue / Safety Fallback |
|---|---|---|---|
| `0:00–0:10` | **0. Airplane Mode** | Pull down status bar showing **Airplane Mode ON** (zero Wi-Fi / cellular). | *"Everything runs locally on this phone — no cloud, no headset, no data leaving the bedside."* |
| `0:10–0:25` | **1. Emergency EN (Tap / Dwell)** | Tap red **SOS** bar → Emergency menu opens → tap or full-dwell an English card (e.g., *"I need water"*). | *"Emergency cards speak immediately on tap or full dwell via bundled offline audio — instant safety net."* *(SOS bar opens menu only; cards speak.)* |
| `0:25–0:40` | **2. 5s Gaze Calibration** | Run 5-second calibration: **Centre → Left → Right**. | *"Five seconds calibrates eye thresholds to this user's face and stand angle."* *(If live gaze hiccups, disclose live gaze is still PENDING phone sign-off and use touch backup.)* |
| `0:40–1:15` | **3. Hero Word Mode (`"I" → "need" → "blanket"`)** | Mouth **`"I"`**, **`"need"`**, **`"blanket"`**. Pick from **Top-3** (Top-1 Centre, Top-2 Left, Top-3 Right; Look Up = Retry). Note **Centre Re-Arm** (`900 ms` settle grace / glance-away arming). Trigger explicit **Speak chip**. | *"Word Mode never auto-speaks. Top-1 sits in the Centre, and Centre Re-Arm prevents accidental picks while your eyes rest there. The ICU language model leans toward 'need' and 'blanket', and it speaks only when I hit the Speak chip."* |
| `1:15–1:30` | **4. `"Learning your lips"` Meter** | Point to the on-screen **"Learning your lips"** meter after confirmed picks. | *"Every confirmed word updates the user's local Room profile and N-gram counts. On held-out clips, 1→5 takes lifts Top-3 from **43.2% to 69.1%**, pulling words like `worse`, `family`, and `medicine` from ranks 25–38 straight to rank 1."* |
| `1:30–1:42` | **5. OOV Safety (`"Not sure, try again"`)** | Mouth an out-of-vocabulary word → expect **`"Not sure, try again"`**. | *"When confidence or margin is low, Lazarus asks you to retry rather than guessing. Measured OOV rejection is **45.0% at 9.9% false rejection** on 40 words."* *(Never stage or force if it misses; disclose honestly.)* |
| `1:42–1:50` | **6. Atomic Undo** | Trigger **Undo** → last word disappears from sentence. | *"Undo is atomic: it removes the word from the sentence and rolls back both the stored exemplar and the language-model count."* |
| `1:50–2:00` | **7. Hindi & Kannada Offline Closer** | Open Emergency menu → switch to **Hindi** and **Kannada** → play bundled offline phrases. | *"For a nurse who speaks a different language, bundled offline Hindi and Kannada emergency phrases play locally with zero network."* |

---

## 3. Exact Real Measured Numbers (`BUILD_LOG.md` — Vivek's Face on `RMX3392`, Android 14)

**Dataset & Parity:** **321 real clips** pulled from `RMX3392` (stored outside git): **200 Train** (5 takes × 40 words), **81 Test** (2–3 takes × 40 words), **40 OOV** (36 unseen words + 4 still/blink controls). Audit: **40/40 words healthy, 0 corrupt/dark/flat clips**. ONNX INT8 vs FP32 real-clip parity (`check_android_parity.py`): `cosine = 0.997415`, `max_abs_diff = 0.011314`, `norm = 1.000000` (**PASS**).

### A. Real Held-Out Lip-Reading Evaluation (Offline Eval of `RMX3392` Clips)

| Model / Configuration | Vocab | Held-Out Clips | Top-1 | Top-3 | OOV Rejection (at FR) |
|---|---|---:|---:|---:|---|
| Engine A (`vsr_encoder_int8.onnx`, 768-D, no LM) | 40 words | 81 | **40.7%** | **69.1%** | 37.5% @ 9.9% FR (`tau=0.844`) |
| Engine B (Sakoe-Chiba DTW, 128-D, no LM) | 40 words | 81 | **18.5%** | **34.6%** | 22.5% @ 8.6% FR (`tau=0.993`) |
| Hybrid A+B (65/35, no LM) | 40 words | 81 | **42.0%** | **71.6%** | — |
| **Hybrid A+B (80/20, calibrated, no LM)** | **40 words** | **81** | **39.5%** | **74.1%** | **45.0% @ 9.9% FR** (`tau=0.868`) / **62.5% @ 13.6% FR** (`tau=0.890`) |
| **Hybrid A+B (80/20, calibrated, no LM)** | **25 words (`Core-25`)** | **50** | **54.0%** | **80.0%** | **42.5% @ 8.0% FR** / **50.0% @ 14.0% FR** |
| **Hybrid A+B + ICU N-gram LM** *(canonical seed sentences)* | 40 words | 264 combos | **76.6%** *(+39.4 pts)* | **87.2%** *(+31.5 pts)* | Full-sentence Top-3: `17.4% → 65.2%` (`"i need blanket"`: `0/8 → 8/8`) |

### B. Real 1-to-5-Shot Learning Curve (Engine A, 81 Held-Out Test Clips, 40 Words)

| Enrolled Takes / Word | 1 take | 2 takes | 3 takes | 4 takes | **5 takes** |
|---|---:|---:|---:|---:|---:|
| **Top-1 / Top-3** | 27.2% / 43.2% | 32.1% / 51.9% | 33.3% / 60.5% | 37.0% / 66.7% | **40.7% / 69.1%** *(+25.9 pts Top-3)* |
| **Mean Correct Rank** | 10.54 | 7.07 | 5.30 | 4.88 | **4.63** |

*Real recovery ranks (1→5 takes): `worse` (`25→5→1→1→1`, `29→8→2→1→1`), `family` (`37→2→1→2→1`), `medicine` (`38→5→2→2→1`).*

### C. Real On-Device Performance (`RMX3392`, Android 14) & Pending Gates

| Metric | Measured Value / Status | Condition |
|---|---|---|
| Cold launch `WaitTime` (Steps 4–7 APK) | **`2,509 ms`** (`TotalTime 2,494 ms`) | `adb shell am start -W --ez skip_calib true`, `RMX3392` |
| MediaPipe FaceLandmarker GPU throughput | **`24.9–27 fps`** (`22–27 ms` med, `34–35 ms` p90) | Live front cam, `480×640` upright, `RMX3392` |
| Built-sentence offline Android TTS (`"I need water"`) | **`145 ms`** to `onStart`, `0` errors | `en-IN` offline on `RMX3392` |
| Bundled EN/HI/KN offline Emergency WAVs | **`0` errors** across EN/HI/KN `P02` | 24 bundled Piper/MMS WAVs via `AudioTrack` |
| **ONNX INT8 Encoder (`vsr_encoder_int8.onnx`, CPU EP 4T — default)** | **Median `317.3 ms`**, Mean `321.5 ms`, P90 `394.6 ms` | `min 213.1 ms`, `max 456.0 ms`, `dim=768`, `norm=1.000000` (`run_onnx_bench_adb.py`, 20 runs on `RMX3392`; above `<250 ms` target) |
| ONNX INT8 Encoder (`vsr_encoder_int8.onnx`, XNNPACK EP 4T — tested & rejected) | Median `413.2 ms`, Mean `426.6 ms`, P90 `513.0 ms` (`+95.9 ms` slower on QLinear/ConvInteger INT8 ops) | `run_onnx_bench_adb.py`, 20 runs on `RMX3392` — reverted default to CPU EP (`useXnnpack=false`) |
| **Live Gaze 30-pick & 2-min 0-FP Midas check** | **PENDING** | Awaiting Vivek live run on `RMX3392` (`:core-gaze:test` = 34/34 JVM PASS only) |
| **Finish Line 3× Consecutive Airplane Mode Run** | **PENDING** | Gates 1–8 on `RMX3392` before tagging `v1.0-core-demo` |

*Known limitation:* Offline arbitrary Kannada sentences in Word Mode still need the `kn-IN` Google Speech offline pack on `RMX3392`; **Emergency Kannada** works 100% offline via bundled MMS WAVs (`clips/kn/P01..P08.wav`).

---

## 4. Architecture At-a-Glance (7-Module Offline Android Kotlin Stack)

```text
Front Cam (CameraX 480x640) ─► [:core-vision] MediaPipe FaceLandmarker GPU (24.9–27 fps)
                                ├─► 96x96 mouth ROI (0.78 scale) + 128-D articulatory + V-VAD (5f pre-roll)
                                └─► Iris/blendshape raw gaze signal (OneEuroFilter + LoadGovernor)
                                           │
          ┌────────────────────────────────┴────────────────────────────────┐
          ▼ (LISTENING_LIPS / CAPTURING_WORD — strictly disjoint)           ▼ (GAZE_CONFIRMING)
[:core-vsr] Hybrid 80/20 Classifier                               [:core-gaze] GazeSelectorImpl
  • Engine A: 768-D INT8 ONNX visual encoder (T=29, 88x88,          • 5s calib + blink gate
    317.3 ms median CPU EP 4T; XNNPACK tested & rejected)           • L/C/R/Up dwell (750 ms)
  • Engine B: 128-D Sakoe-Chiba articulatory DTW (T=30)             • Centre Re-Arm (900 ms settle /
  • OovRejectionGate (calibrated on 321 real clips)                   glance-away arming) + Speak chip
  • Room local DB (LazarusDatabase + atomic Undo)                   └──────────────┬───────────────┘
          │                                                                        │
          ▼                                                                        ▼
[:core-lm] IcuNgramLm (Add-k 1/2/3-gram, 40 ICU seeds, online inc + Undo dec) ─► [:app] Jetpack Compose
  • 24 bundled offline Piper/MMS WAVs (EN/HI/KN) + offline Android TTS             • :core-contracts (locked FSM)
  • :core-usb (scaffold reserved for future USB laptop Advanced Mode)              • 100% on-device, zero cloud
```

---

## 5. Strict Pitch Rules & Judge Q&A Guardrails

- [ ] **Zero banned hype words:** Never make primacy claims (*"world's #1"*), *"brand-new invention"* claims, or *"game-changing leap"* claims. If asked about prior work: *"Yes, the pieces exist in labs or expensive hardware; we integrated them into one offline Android workflow."*
- [ ] **Explicit medical disclaimer:** Always state clearly: **prototype tested on healthy volunteers — NOT a cleared medical device**, not validated on patients, and not for clinical use.
- [ ] **Zero fabricated numbers:** Quote only `BUILD_LOG.md` numbers with exact sample counts (`81` Test / `50` Core-25 / `264` seed combos / `20` ONNX runs). Explicitly call out **PENDING** live `RMX3392` gates (Live Gaze 30-pick + 2-min Midas, 3× Airplane Mode Finish Line) and never cite JVM unit tests or `RMX5108` rehearsals as live phone accuracy.
- [ ] **Honest on limits:** Top-1 isolated accuracy is modest (`39.5%` on 40 words, `54.0%` on `Core-25`) — that is why the workflow centers on **Top-3 gaze confirmation + ICU N-gram LM (`87.2%` word Top-3 on canonical ICU seeds)**. CPU ONNX latency (`317.3 ms` median, `321.5 ms` mean, `394.6 ms` p90 on 4T default) is above our `<250 ms` target; XNNPACK EP (4T) was tested on `RMX3392` and rejected (`413.2 ms` median, `426.6 ms` mean, `513.0 ms` p90; `+95.9 ms` slower on QLinear/ConvInteger INT8 ops), so default remains CPU EP (`useXnnpack=false`).
- [ ] **Safety layers:** Disjoint FSM (`LISTENING_LIPS` vs `GAZE_CONFIRMING`), **Centre Re-Arm (`900 ms`)**, blink gate, and **no auto-speak in Word Mode** (explicit Speak tap/chip only; Emergency cards speak immediately by design).
