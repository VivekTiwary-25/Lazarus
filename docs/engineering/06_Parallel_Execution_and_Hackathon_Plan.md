# 06 — Parallel Execution Strategy, Policy Split & HACK-Z 2026 Schedule

**Real-World Timeline:** Tonight is **Thursday, Dec 10, 2026 (22:00 IST)**. HACK-Z 2026 is **Saturday, Dec 12, 2026 (12 hours, 2:30 PM prototype evaluation)**. We have **1 full preparation day (Friday, Dec 11)** plus **12 hours on event day (Saturday, Dec 12)**.

---

## 1. Handling the Unresolved HACK-Z Policy (40% Pre-Work & Pretrained Models)

Because coordinators have not yet clarified (a) whether external pretrained VSR weights are allowed and (b) what counts as the 40% pre-work limit, this plan cleanly partitions **Permitted Pre-Work (Dec 11)** vs. **On-Site Hackathon Work (Dec 12)** and supports **both** pretrained-model rulings with zero rework:

### Policy Matrix

| Scenario | Engine Configuration | What Changes? |
|---|---|---|
| **Policy Case 1: Pretrained VSR Weights ALLOWED** | `HYBRID_PRETRAINED_PLUS_ARTICULATORY` (Engine A `snv1x_dsmstcn3x` INT8 ONNX + Engine B `128-D` Articulatory DTW) + Advanced Mode `auto-avsr-int8-onnx` | Default high-accuracy path. |
| **Policy Case 2: Pretrained VSR Weights BANNED** | `RULES_SAFE_ARTICULATORY_ONLY` (Engine B `128-D` Articulatory DTW + optional scratch-trained `1D-DS-TCN` trained solely on team recordings) | **1-line config flag flip.** MediaPipe Face Landmarker is a standard Android CV SDK (like OpenCV). Advanced Mode switches to continuous word-segmented Engine B or is omitted cleanly. |

### 40% Pre-Work (Friday, Dec 11) vs. 60% Event-Day Build (Saturday, Dec 12)

| Phase | Scope | Why This Respects the 40% / 60% Split |
|---|---|---|
| **Permitted Pre-Work (Dec 11, ≤40%)** | 1. Monorepo scaffold + `:core-contracts` interfaces.<br>2. CameraX + MediaPipe Face Landmarker pipeline & 96×96 mouth cropper.<br>3. Data Recorder screen + **Day-1 Silent Recording Session** (40 Core words × 5 reps + fresh test set).<br>4. Python ONNX export & parity verification + Day-1 Go/No-Go benchmark.<br>5. Offline `en-IN`/`hi-IN`/`kn-IN` TTS voice pack verification on demo phone. | Establishes dataset, validated technical ground truth, and foundational camera/model plumbing—zero "pre-built finished app". |
| **Event-Day Core Build (Dec 12, Hours 0–7, 60%)** | 1. Full on-device VSR integration (Engine A + B), Personal Prototype/kNN online learning, Undo, and OOV Rejection Gate.<br>2. 5 s Gaze Calibration + Left/Centre/Right Dwell State Machine + Blink Gate.<br>3. N-gram Next-Word Predictor + Emergency Phrase Menu + Multilingual Offline TTS.<br>4. Polished Jetpack Compose UI matching `Lazarus_Hero.jpg` ("FACE LOCKED" + 9 neutral dots, dwell rings, "Learning Your Lips" sparkline, SOS button).<br>5. End-to-end Android hardware validation & judge-demo rehearsal. | All core product intelligence, UX, learning loop, and integration are built and committed live during the 12-hour hackathon (clean git commit history proves live build!). |
| **Event-Day Stretch (Dec 12, Hours 7–10)** | 1. Expand word box from 40 → 100 words (if Core Top-3 ≥ 85%).<br>2. Wire `adb reverse` WebSocket + Laptop Auto-AVSR INT8 ONNX + Prefix-Trie CTC decoder + `ADV_REVIEW` gaze-fix loop.<br>3. Optional cancellable double-blink Speak/SOS gesture. | Strictly gated behind Core Freeze at Hour 7 so stretch work can **never** destabilize the core demo. |

---

## 2. Four-Track Parallel Workstream Architecture

| Track | Owner Role | Owned Modules | Primary Responsibilities |
|---|---|---|---|
| **Track A** | Android Vision & Gaze Lead | `:core-vision`, `:core-gaze` | CameraX 640×480@30fps, MediaPipe FaceLandmarker (GPU, 478 pts + 52 blendshapes), exact 96×96 mouth affine warp, 128-D articulatory extractor, V-VAD, 5 s L/C/R gaze calibration + dwell/blink state machine. |
| **Track B** | ML & Laptop Server Lead | `ml-python/`, `laptop-server/` | Acquire & export `snv1x_dsmstcn3x` (and/or `LipLearner`) embedding encoder to INT8 ONNX, run Python-vs-Android parity test, run Day-1 Go/No-Go evaluation, train optional scratch 1D-TCN (Tier B2), build `adb reverse` FastAPI Auto-AVSR INT8 + Prefix-Trie CTC server. |
| **Track C** | On-Device ML & Data Lead | `:core-vsr`, `:core-lm` | ONNX Runtime Android session (`1.26.0`), Coarse-to-Fine Sakoe-Chiba DTW in Kotlin, Personal Prototype + Exemplar kNN classifier, OOV Rejection Gate, Room DB + Undo stack, Trigram LM with ICU seed corpus & online updates. |
| **Track D** | Compose UI, FSM & TTS Lead | `:app`, `:core-usb` | `LazarusViewModel` FSM, Jetpack Compose screens matching `Lazarus_Hero.jpg` (camera + 9 neutral dots, Top-3 cards w/ dwell ring, sentence bar, learning sparkline, Emergency SOS menu, Data Recorder screen), offline EN/HI/KN TTS, OkHttp WebSocket client for Advanced Mode. |

---

## 3. Hour-by-Hour Execution Schedule (Dec 11 Prep → Dec 12 Event)

### Friday, Dec 11 (Pre-Work & Go/No-Go Validation)

| Window | Track A | Track B | Track C | Track D |
|---|---|---|---|---|
| **09:00–11:00** | Init repo + `:core-contracts` (Team sync, 30m). Build CameraX + MediaPipe GPU stream. | Message coordinators (policy). Download `snv1x_dsmstcn3x` & `auto-avsr-int8-onnx`. | Init `:core-vsr` (Room DB schema) & `:core-lm` (load `icu_vocab_v1.json`). | Init `:app` Compose shell + Data Recorder UI + verify offline EN/HI/KN TTS on phone. |
| **11:00–14:00** | Implement exact 96×96 mouth affine warp + 128-D articulatory extractor + V-VAD. | Export `vsr_encoder_int8.onnx` (strip 500-class head). Write `verify_parity.py`. | Implement Kotlin Sakoe-Chiba DTW + Prototype/kNN scorer + unit tests. | Wire Data Recorder screen to Track A crops/landmarks; export clip JSON/bin to storage. |
| **14:00–16:30** | **ALL HANDS:** Record 40 Core words × 5 train + 2 fresh-test + 50 OOV clips (2–3 teammates) using the phone app! | Run `verify_parity.py` (Python vs Android <0.02 diff) + `eval_suite.py` on recorded data. | Benchmark ONNX Runtime Android latency on real demo phone (`vsr_encoder_int8.onnx`). | Build Emergency Phrase Menu UI + EN/HI/KN phrase player. |
| **16:30–18:00** | **DECISION GATE 1 (Day-1 Go/No-Go):** Review measured Top-3 accuracy (Engine A, B, A+B), OOV rejection, and phone latency. Lock Core vocab size (40 vs 25) and default engine mode. | | | |

### Saturday, Dec 12 — HACK-Z 2026 (12-Hour Hackathon)

| Event Hour | Milestone & Parallel Actions |
|---|---|
| **Hr 0–2** | **Vertical Slice 1 (Core Word Loop):** Track A completes 5 s Gaze Calibration + Dwell/Blink state machine. Track C integrates ONNX Engine A + DTW Engine B + Room persistence + Undo. Track D builds main Word Mode Compose UI (`Lazarus_Hero.jpg` layout). Track B calibrates OOV thresholds ($\tau_{\text{sim}}, \tau_{\text{top3}}$) and builds `ctc_trie_decoder.py`. |
| **Hr 2–4** | **Integration Checkpoint 1 (Mouth → Top-3 → Gaze → Speak):** Merge Tracks A + C + D on the demo phone! Test full hands-free loop: mouth `"water"` → Top-3 cards appear (Top-1 in Centre) → glance/hold → word added → online prototype updates → TTS speaks `"I need water"`. Track B finishes `laptop-server/server.py` and tests `adb reverse`. |
| **Hr 4–6** | **Hardening & Learning Moment:** Tune V-VAD start/end thresholds and gaze dwell (750 ms) in the actual hackathon hall lighting! Run the **2-minute Gaze False-Positive Test** and **30-pick Gaze Accuracy Test**. Wire the **"Learning Your Lips" sparkline** and verify that a purposely tricky word moves from rank #2/#3 to #1 after 2 confirmed picks. Verify **"Not sure, try again"** on OOV words. |
| **Hr 6–7** | **CORE FREEZE (Git Tag `v1.0-core-demo`, ~2:30 PM Evaluation Ready!):** Complete 100% offline core demo works reliably in Airplane Mode (Emergency Menu + Word Mode + Gaze + Online Learning + Undo + "Not sure" + EN/HI/KN offline TTS). **Zero risky edits to `v1.0-core-demo` after this point—all stretch work happens on a separate git branch `feat/advanced-mode`!** |
| **Hr 7–9.5** | **Stretch Sprint (Branch `feat/advanced-mode`):** (1) Track B + D wire USB `adb reverse` WebSocket + Auto-AVSR INT8 sentence mode + `ADV_REVIEW` uncertain-word gaze stepping. (2) Track C + A expand word box toward 100 words *only if* 40-word accuracy held ≥85%. (3) Optional cancellable double-blink Speak trigger. |
| **Hr 9.5–11** | **Full Dress Rehearsal & Telemetry Verification:** Run the 7-step demo script 3 times end-to-end on the actual demo phone stand. Measure and write down **real, honest numbers** (Top-3 recall, latency ms, gaze accuracy, OOV rejection) for the pitch slide/talking points. |
| **Hr 11–12** | **Pitch Polish & Buffer:** Charge demo phone to 100%, lock Airplane Mode for Core demo, verify USB cable & `adb reverse` script (`start_advanced_mode.bat`) for Stretch encore, keep `v1.0-core-demo` APK installed as instant fallback. |

---

## 4. Locked 7-Step Live Demo Choreography (Matches `04_Final_Product_Spec.md`)

1. **Setup (20 s):** Phone on stand at 65 cm, Airplane Mode ON ("100% offline, nothing leaves the phone"). Run 5 s eye calibration (Centre → Left → Right). Show "FACE LOCKED" teal corner box + 9 neutral dots.
2. **Emergency First (15 s):** Mouth `"water"` → Centre card dwell ring fills → phone speaks *"I need water"* instantly.
3. **Hero Word Mode (45 s):** Build *"I need blanket"* word by word. Point out how after `"I"`, N-gram next-word prediction boosts `"need"`, and after `"need"`, `"blanket"` rises into Top-3. Confirm each word hands-free with a glance → phone speaks *"I need blanket"*.
4. **Live Learning Moment (45 s):** Mouth a tricky/viseme-adjacent word (e.g., `"throat"` or `"suction"`), confirm it from rank #2/#3, watch the **"Learning Your Lips" sparkline** climb (`+1 word learned`), mouth it again → it jumps to **Rank #1 (Centre)** live in front of judges! Demo **Undo** once.
5. **Safety Moment (20 s):** Ask a judge for a random out-of-box word (e.g., `"elephant"` or `"bangalore"`). Mouth it → Lazarus displays **"Not sure, try again"** and speaks nothing. (*"Lazarus never puts words in a patient's mouth."*)
6. **Showpiece Encore (45 s, if Stretch passes Gate 3):** Plug in USB cable, run `start_advanced_mode.bat`, mouth a full sentence at natural speed (*"I need water now"*), watch laptop Auto-AVSR INT8 highlight any uncertain word, fix it with a glance, speak it.
7. **Multilingual Closer (15 s):** Switch language chip to **ಕನ್ನಡ (Kannada)** or **हिंदी (Hindi)** and speak the phrase offline for a local nurse.

**Pitch Rules Reminder:** Never say *"first"*, *"world's first"*, *"novel"*, or *"breakthrough"*. State clearly: *"Tested on healthy volunteers; prototype, not a medical device."* Quote only real measured numbers from `eval_suite.py`.
