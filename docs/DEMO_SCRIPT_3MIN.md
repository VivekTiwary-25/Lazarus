# Lazarus — 3:00 Live Demo Script: "i feel pain" → "i want blanket" → "call nurse please" → Emergency (EN/HI/KN)

> **For:** Vivek, HACK-Z 2026 (Dec 12, 2026) · **Phone:** Realme 9 Pro+ `RMX3392` (Android 14), **Airplane Mode ON** · **Total:** 3:00 flat
> **Disclosure (say it, don't bury it):** research prototype tested on healthy volunteers — **not a cleared medical device**.
> **Numbers rule:** every figure below matches the verified `release/v1-demo` brightness-only evaluation (**240 Train / 81 Test / 40 OOV**, Vivek's face on `RMX3392`) and `BUILD_LOG.md`. Lip-reading numbers are **offline evaluations of recorded clips**, never live-demo results. Live gaze threshold tuning happens at the venue — **never quote a live gaze accuracy number.**

**Locked live sequence:** `"i feel pain"` → `"i want blanket"` → `"call nurse please"` → **Emergency menu (EN/HI/KN)**.

**Setup:** Core-40 is the default vocabulary — **all 40 core words are kept**. `Core-25` is only a Diagnostics toggle; do not switch to it on stage. Vivek's **240 Train clips** enrolled (Settings → Enroll Recorded Train Clips). Media volume up, front camera well lit, phone on a stand, live gaze thresholds tuned at the venue, **tap-to-pick fallback verified**.

**Gestures (locked):** Top-1 = **Centre**, Top-2 = **Left**, Top-3 = **Right**, **Look Up = Retry**. Word Mode **never** auto-speaks; only an explicit **Speak** tap or gaze **Speak chip** speaks. Emergency cards speak immediately on tap / full dwell (the red **SOS** bar only opens the menu).

---

## 0:00–0:20 · ICU hook + Airplane Mode check

**Do:** Hold up the phone. Swipe down the status bar so **Airplane Mode ON** is visible to the room. Close it.

**Say:**
> "Picture waking up in an ICU with a breathing tube. You're awake. You understand everything. You can't talk, and you're too weak to type. You can still move your lips and your eyes.
> This is an ordinary Android phone, in Airplane Mode. No Wi-Fi, no cellular. Everything you're about to see runs on this phone."

**If it goes wrong:** Airplane Mode not showing → toggle it from the status bar while talking; say *"Let me show you that it's off the network."* Do not continue the offline claim until it is visible.

---

## 0:20–0:35 · 5-second gaze calibration (with verified tap-to-pick fallback)

**Do:** Open gaze calibration (tuned at the venue). Follow the targets for 5 s: **Centre → Left → Right**.

**Say:**
> "Five seconds, and it learns where this person's eyes sit — centre, left, right — for this face, stand angle, and room lighting."

**If it goes wrong:** Calibration stalls or stage lighting shifts → one retry at most. Then switch immediately to the **verified tap-to-pick fallback**: *"Live gaze thresholds are tuned to the venue lighting, so I'll confirm with our verified tap-to-pick backup — same Top-3 cards, same safety."* **Say no live gaze accuracy number.**

---

## 0:35–1:10 · Sentence 1: `"i feel pain"` (Top-3 + Centre Re-Arm + Explicit Speak)

**Do (repeat for `"i"`, `"feel"`, `"pain"`):**
1. Mouth the word silently. Three candidates appear: **Top-1 highlighted in the Centre**, Top-2 Left, Top-3 Right.
2. Confirm with gaze (Centre / Left / Right), or use the verified tap-to-pick fallback.
3. After a Centre pick, keep your eyes resting on the Centre and show that nothing fires again (**Centre Re-Arm `900 ms`**).
4. After all three words, the sentence reads **"i feel pain"**. Pause to show it has **not** spoken yet, then tap (or gaze-hold) the **Speak chip**. It speaks only now.

**Say:**
> "Let's build Sentence 1: 'i feel pain.'
> I mouth 'i'. Three guesses appear — the best guess sits in the centre so the eyes do the least work. I confirm it.
> Watch my eyes stay on the centre: nothing else fires. After a pick, the phone waits — about nine-tenths of a second, or until I glance away — before arming again. That's the Centre Re-Arm rule, so a tired patient can't fire a word by accident.
> 'Feel.' Picked. 'Pain.' Picked.
> Notice it hasn't spoken yet. Word Mode never auto-speaks until I explicitly choose Speak." *(Tap Speak → `"i feel pain"` plays.)*

**If it goes wrong:**
- Word lands at **Top-2** → look **Left** (or tap it). **Top-3** → look **Right** (or tap it). *"That's why there are three choices — standalone Top-1 without context is 56.8%, while Top-3 reaches 79.0% across 81 held-out test clips."*
- Word is in none of the three → **Look Up = Retry**, mouth it once more. Still absent → *"Not this time."* Move cleanly to the next beat; never call a missing word "recognized".
- Re-arm glitch: if a second pick fires while eyes rest in centre, state it plainly (*"That's a bug I'd want to fix"*) and tap **Undo**.

---

## 1:10–1:35 · Sentence 2: `"i want blanket"` (ICU 3-gram LM + "Learning your lips")

**Do:** Clear / start fresh and build `"i"` → `"want"` → `"blanket"`, confirming each word via gaze or tap-to-pick. Explicitly tap **Speak** so `"i want blanket"` plays. Point to the **"Learning your lips"** meter.

**Say:**
> "Now Sentence 2: 'i want blanket.'
> After 'i want', our on-device ICU 3-gram language model (`alpha = 0.20`) expects bedside words like 'blanket' and lifts them into the Top-3.
> Across 81 held-out test clips and 40 words from my recordings, standalone accuracy is 79.0% Top-3 and 56.8% Top-1. With the ICU 3-gram model, word accuracy rises to 87.7% Top-3 and 80.0% Top-1, with 66.7% full 3-word sentence pass (176 of 264 combinations) — and all three demo sentences pass 8 of 8, 100%, in offline replay.
> Every confirmed word also adapts to the user's lips. On recorded clips, Engine A jumps from 42.0% Top-3 with 1 take to 75.3% with 5 takes, and 76.5% with our 240-clip training set."

**If it goes wrong:** Meter unchanged → *"The meter shows on-screen progress; the evidence is the recorded held-out curve I just quoted."* The meter itself is **not** a measured accuracy.

---

## 1:35–2:05 · Sentence 3: `"call nurse please"` + Atomic Undo

**Do:** Build `"call"` → `"nurse"` → `"please"`, explicitly tap **Speak** so `"call nurse please"` plays. Immediately tap **Undo** → `"please"` disappears from the sentence.

**Say:**
> "Sentence 3: 'call nurse please.'" *(Confirm all three words, tap Speak → plays.)*
> "All three sentences — 'i feel pain', 'i want blanket', and 'call nurse please' — ran offline on this phone.
> Made a mistake? Tap **Undo**. It removes 'please' from the sentence and atomically rolls back both the stored lip exemplar and the language-model count in one step."

**If it goes wrong:**
- Speak is silent → show the sentence text; *"I won't claim that played."*
- Word stays after Undo → *"Undo didn't take — I won't claim a correction."* Move on.

---

## 2:05–2:25 · OOV safety gate — "Not sure, try again"

**Do:** Mouth a word that is **not** in the 40-word vocabulary. Look for **"Not sure, try again"**.

**Say:**
> "If I mouth something outside its 40-word vocabulary, it should say 'Not sure, try again' rather than guess blindly. It isn't perfect: on 40 out-of-vocabulary clips, the full rejection gate catches 47.5% — which is why nothing ever speaks until I confirm."

**If it goes wrong:** It shows normal candidates instead → *"That's one it let through — and why confirmation plus explicit Speak are mandatory."* Do not retry until it rejects, and never stage it.

---

## 2:25–3:00 · Emergency menu (EN / HI / KN) closer + honest disclaimer

**Do:** Tap the red **SOS** bar → Emergency menu opens.
1. Tap (or gaze-dwell) an **English** card (e.g., *"I am in pain."* / *"I need water."*) → speaks immediately.
2. Switch language to **Hindi** → tap a card → speaks immediately.
3. Switch language to **Kannada** → tap a card → speaks immediately.

**Say:**
> "And when a patient is too exhausted for lip-reading, or the nurse speaks another language, one tap on the red SOS bar opens the **Emergency menu**.
> English — one tap or dwell, and it speaks right away. Hindi. Kannada. All 24 emergency phrases across English, Hindi, and Kannada are bundled offline WAV audio on this phone — still in Airplane Mode.
> MediaPipe tracks my face on GPU at 24.9 to 27.6 frames per second, and our quantized INT8 encoder runs on CPU in 317 milliseconds median.
> To be completely clear: this is a research prototype tested on healthy volunteers. It is not a cleared medical device. Thank you."

**If it goes wrong:**
- Silent → raise media volume once and tap again; if still silent, *"I won't claim that played,"* show the on-screen phrase card and move on.
- Don't promise arbitrary Kannada sentences in Word Mode — those require an offline `kn-IN` speech pack still unverified on `RMX3392`; only the 24 bundled EN/HI/KN Emergency WAV clips are claimed offline.

---

## Stage-safe numbers (`release/v1-demo`, brightness-only, `RMX3392`)

| Claim | Value | Sample / condition |
|---|---|---|
| Dataset | **240 Train / 81 Test / 40 OOV** | 361 real clips, 40 core words, Vivek's face on `RMX3392` (stored outside git) |
| With ICU 3-gram LM (`alpha=0.20`) | **87.7% Word Top-3** (**80.0% Word Top-1**) | Canonical 3-word ICU seed sentences, **264** combos, offline replay |
| 3-word sentence pass (with LM) | **66.7% (176/264)**; all 3 demo sentences **8/8 (100%)** | `"i feel pain"`, `"i want blanket"`, `"call nurse please"` all **8/8** |
| Standalone Hybrid 80/20 (no LM) | **79.0% Top-3** (**56.8% Top-1**) | **81** held-out Test clips, 40 core words |
| Standalone Engine A / Engine B (no LM) | Engine A **76.5% Top-3**; Engine B **39.5% Top-3** | Same **81** held-out Test clips, 40 core words |
| OOV rejection | **47.5% full-gate** | **40** OOV clips (36 unseen words + 4 still/blink controls) |
| 1 → 5 takes learning curve (Engine A) | **42.0% → 75.3% Top-3** (`+33.3 pts`, rank `10.58 → 4.59`) | Brightness-only `clip_meanshift`, **81** Test clips (200-Train 5-take subset; 240 Train reaches **76.5%**) |
| MediaPipe FaceLandmarker GPU | **24.9–27.6 fps** (**22–29 ms** median) | Live front camera on `RMX3392` |
| ONNX INT8 encoder (CPU EP 4T) | **317.3 ms** median (**395 ms** p90) | **20** runs, `RMX3392`; XNNPACK **413.2 ms** tested and rejected |
| Offline Emergency audio | **24 offline EN/HI/KN WAV clips** | Bundled via `AudioTrack`, 0 playback errors |
| Interaction fallback & gaze | **Tap-to-pick fallback verified**; live gaze threshold tuning at venue | **Quote zero live gaze accuracy numbers** |

**Say nothing numeric about:** live Gaze 30-pick accuracy, 2-minute Midas Touch check, or 3× consecutive Airplane Mode Finish Line run until logged on `RMX3392` in `BUILD_LOG.md`. Never quote JVM tests (`:core-gaze:test`) or `RMX5108` runs as live phone accuracy.
