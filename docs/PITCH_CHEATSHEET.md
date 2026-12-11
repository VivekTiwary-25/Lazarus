# Lazarus — HACK-Z 2026 Pitch Cheat-Sheet

> **Event:** HACK-Z 2026 (Dec 12, 2026) · **Speaker:** Vivek · **Demo phone:** Realme 9 Pro+ `RMX3392` (Android 14, Dimensity 920), Airplane Mode
> **Disclosure:** Research prototype tested on healthy volunteers — **NOT a cleared medical device**, not validated on patients.
> **Numbers:** every figure matches the verified `release/v1-demo` brightness-only evaluation (**240 Train / 81 Test / 40 OOV**, Vivek's face on `RMX3392`) and `BUILD_LOG.md`. Lip-reading figures are offline evaluations of recorded clips, not live-demo results.
> **Related:** timed stage script → `DEMO_SCRIPT_3MIN.md`; setup, fallbacks, Judge Q&A → `DEMO_RUNBOOK.md`.

---

## 1. 30-Second Opening Hook

> "Imagine waking up in an ICU with a breathing tube. You are awake, aware, and too weak to type. You can still move your lips and your eyes.
> **Lazarus** turns an ordinary Android phone into an **offline, hands-free voice bridge**: **lips suggest → eyes confirm → the phone learns → the phone speaks.**
> One front camera, Airplane Mode: silent lip-reading, Top-3 gaze confirmation with **Centre Re-Arm safety** (plus a verified **tap-to-pick fallback**), on-device learning with **atomic Undo**, and **24 offline English, Hindi, and Kannada** emergency clips. It is a prototype tested on healthy volunteers, not a medical device."

---

## 2. Locked Demo Sequence & Beats (3:00 — full script in `DEMO_SCRIPT_3MIN.md`)

**Locked high-reliability order:** `"i feel pain"` → `"i want blanket"` → `"call nurse please"` → **Emergency menu (EN/HI/KN)**.

| Time | Beat | Key line |
|---|---|---|
| `0:00–0:20` | ICU hook + Airplane Mode check | "Ordinary phone, Airplane Mode ON, everything runs on device." |
| `0:20–0:35` | 5 s gaze calibration | Centre → Left → Right; live gaze threshold tuning at venue; **tap-to-pick fallback verified**. |
| `0:35–1:10` | **Sentence 1:** `"i feel pain"` | Top-1 Centre, Top-2 Left, Top-3 Right, Look Up = Retry. **Centre Re-Arm (`900 ms`)** prevents accidental repeat picks. Explicit **Speak chip** only. |
| `1:10–1:35` | **Sentence 2:** `"i want blanket"` | ICU 3-gram LM (`alpha=0.20`) lifts bedside completions (`87.7%` Word Top-3, `80.0%` Word Top-1). Point to **"Learning your lips"** meter (`42.0% → 75.3%` 1→5 takes; `76.5%` Engine A on 240 Train). |
| `1:35–2:05` | **Sentence 3:** `"call nurse please"` + Atomic Undo | All 3 demo sentences pass **8/8 (100%)** offline with LM. Tap **Undo** to remove `"please"` and roll back the stored exemplar and LM count atomically. |
| `2:05–2:25` | OOV `"Not sure, try again"` | **47.5% full-gate** OOV rejection (40 OOV clips). Disclose misses; never stage. |
| `2:25–3:00` | **Emergency menu (EN / HI / KN)** + disclaimer | Red SOS bar opens menu; cards speak immediately from **24 offline EN/HI/KN WAV clips**. Close with healthy-volunteer prototype disclaimer. |

**Vocabulary:** **Core-40** (all 40 core words kept) is the default. `Core-25` is a Diagnostics toggle only.

---

## 3. Real Measured Numbers (`release/v1-demo` brightness-only — Vivek's face on `RMX3392`, Android 14)

**Dataset:** **361 real clips** pulled from `RMX3392` (stored outside git): **240 Train** (40 core words), **81 Test** (held-out clips across 40 core words), **40 OOV** (36 unseen words + 4 still/blink controls). Per-clip brightness normalization (`clip_meanshift`) with INT8 vs FP32 parity `cosine = 0.997776`, `norm = 1.000000`, and `+20`-gray-level lighting invariance (PASS).

### A. Held-out lip-reading evaluation (offline, 240 Train / 81 Test / 40 OOV)

| Configuration | Vocab | Held-out sample | Top-1 | Top-3 | Notes / OOV / Sentence pass |
|---|---|---|---:|---:|---|
| **Hybrid A+B + ICU 3-gram LM (`alpha=0.20`)** | **40 words (`Core-40`)** | **264** 3-word seed combos | **80.0%** | **87.7%** | **66.7% 3-word sentence pass (176/264)**; `"i feel pain"`, `"i want blanket"`, `"call nurse please"` all pass **8/8 (100%)** |
| **Hybrid A+B (80/20, no LM) — app classifier** | **40 words (`Core-40`)** | **81 Test** | **56.8%** | **79.0%** | **OOV rejection: 47.5% full-gate** (40 OOV clips) |
| Engine A (`vsr_encoder_int8.onnx`, 768-D, no LM) | 40 words | 81 Test | — | **76.5%** | Per-clip brightness normalization (`clip_meanshift`) |
| Engine B (Sakoe-Chiba DTW, 128-D, no LM) | 40 words | 81 Test | — | **39.5%** | Rules-safe articulatory fallback (zero pretrained weights) |

*Scope note:* The ICU 3-gram LM row applies to canonical 3-word ICU seed sentences (264 offline combinations), not unrestricted free speech. Standalone numbers use the 81 held-out Test clips with no LM.

### B. 1→5 shot personalization curve (Engine A, brightness-only `clip_meanshift`, 81 Test clips, 40 words)

| Enrolled takes / word (200-Train subset) | 1 | 2 | 3 | 4 | **5** | **240 Train (current)** |
|---|---:|---:|---:|---:|---:|---:|
| Engine A Top-3 | 42.0% | 53.1% | 56.8% | 70.4% | **75.3%** (`+33.3 pts`) | **76.5%** |
| Engine A Top-1 | 28.4% | 33.3% | 35.8% | 35.8% | **42.0%** | *(Hybrid: 56.8%)* |
| Mean correct rank | 10.58 | 7.04 | 5.41 | 4.85 | **4.59** | — |

Recorded-take enrollment on held-out Test clips, not live stage confirmations.

### C. On-device performance (`RMX3392`, Android 14) and venue / pending gates

| Metric | Value / status | Condition |
|---|---|---|
| MediaPipe FaceLandmarker GPU | **`24.9–27.6 fps`** (**`22–29 ms`** median) | Live front cam on `RMX3392` |
| ONNX INT8 encoder, **CPU EP 4T (default)** | **Median `317.3 ms`**, mean `321.5 ms`, **p90 `395 ms`** (`394.6 ms` exact, min `213.1 ms`) | `run_onnx_bench_adb.py`, **20 runs** on `RMX3392`; above the `<250 ms` target |
| ONNX INT8 encoder, XNNPACK EP 4T (**rejected**) | Median `413.2 ms`, mean `426.6 ms`, p90 `513.0 ms` (`+95.9 ms` slower vs CPU EP) | **20 runs** on `RMX3392`; default kept `useXnnpack=false` |
| Cold launch `WaitTime` | `2,509 ms` (`TotalTime 2,494 ms`) | `adb shell am start -W --ez skip_calib true` on `RMX3392` |
| Offline Emergency audio | **24 offline EN/HI/KN WAV clips** (0 errors on EN/HI/KN `P02`) | Bundled Piper/MMS WAVs via `AudioTrack` |
| Offline Android TTS (`"I need water"`) | `145 ms` to `onStart`, 0 errors | `en-IN` offline on `RMX3392` |
| **Tap-to-pick fallback** | **Verified** | Confirmed backup across Word Mode candidates and Emergency cards |
| **Live gaze threshold tuning & live gaze benchmark** | **Tuned at venue / PENDING** | Live 30-pick accuracy and 2-min Midas Touch check not yet logged on `RMX3392` — **quote zero live gaze numbers** |
| **Finish Line 3× consecutive Airplane Mode run** | **PENDING** | Gates 1–8 on `RMX3392`, 0 crashes |

*Known limitation:* arbitrary Kannada sentences in Word Mode need the `kn-IN` offline speech pack (unverified on `RMX3392`). Kannada Emergency phrases work offline via the 24 bundled WAV clips.

---

## 4. Architecture At-a-Glance

```text
Front Cam (CameraX) ─► [:core-vision] MediaPipe FaceLandmarker GPU (24.9–27.6 fps, 22–29 ms median)
                        ├─► mouth ROI (0.78 scale, brightness norm) + 128-D articulatory + visual VAD
                        └─► raw gaze signal (OneEuroFilter + LoadGovernor)
                                   │
   ┌───────────────────────────────┴─────────────────────────────┐
   ▼ LISTENING_LIPS / CAPTURING_WORD (disjoint from gaze)        ▼ GAZE_CONFIRMING
[:core-vsr] Hybrid 80/20                                  [:core-gaze] GazeSelectorImpl
  • A: 768-D INT8 ONNX encoder (T=29), CPU EP 4T            • 5 s calibration + blink gate
  • B: 128-D Sakoe-Chiba DTW (full-vocab scoring)           • L/C/R/Up dwell, Speak chip
  • OOV full-gate (47.5% on 40 OOV clips)                   • Centre Re-Arm (900 ms)
  • Room DB + FIFO-serialized atomic Undo                   • Tap-to-pick fallback verified
   │                                                            │
   ▼                                                            ▼
[:core-lm] IcuNgramLm (Add-k 1/2/3-gram, alpha=0.20, 40 ICU seeds, online inc + exact Undo dec)
   └─► [:app] Jetpack Compose · 24 bundled offline EN/HI/KN WAVs + offline Android TTS · 100% on device
```

---

## 5. Pitch Rules & Guardrails

- **No hype words.** Never claim primacy or invention (no "world's #1", no "brand-new invention", no "game-changing leap"). If asked about prior work: *"The pieces exist in labs or on expensive hardware; we put them in one offline Android workflow."*
- **Disclaimer, every time:** prototype tested on healthy volunteers — not a cleared medical device, not validated on patients, not for clinical use.
- **Quote numbers only with their sample count and condition:** `240` Train, `81` Test, `40` OOV, `264` 3-word LM seed combos (`alpha=0.20`), `20` ONNX runs on `RMX3392`. Never cite JVM unit tests or `RMX5108` rehearsals as live phone accuracy. Never fabricate live gaze numbers — state that live gaze thresholds are tuned at the venue and tap-to-pick fallback is verified.
- **Be honest about limits:** standalone Top-1 without LM is `56.8%` on 40 words, so the UX centres on Top-3 confirmation (`79.0%` standalone, `87.7%` with ICU 3-gram LM). OOV full-gate rejection is `47.5%`, so explicit confirmation + explicit Speak remain mandatory. CPU EP latency (`317.3 ms` median, `395 ms` p90) is above the `<250 ms` target; XNNPACK (`413.2 ms` median) was tested and rejected.
- **Safety layers:** disjoint FSM (`LISTENING_LIPS` vs `GAZE_CONFIRMING`), Centre Re-Arm (`900 ms`), blink gate, no auto-speak in Word Mode (explicit Speak tap / chip only; Emergency cards speak immediately by design), FIFO-serialized atomic Undo.
