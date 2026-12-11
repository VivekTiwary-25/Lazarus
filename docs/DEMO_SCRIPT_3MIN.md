# Lazarus — 3:00 Live Demo Script: "I need blanket"

> **For:** Vivek, HACK-Z 2026 (Dec 12, 2026) · **Phone:** Realme 9 Pro+ `RMX3392` (Android 14), **Airplane Mode ON** · **Total:** 3:00 flat
> **Disclosure (say it, don't bury it):** research prototype tested on healthy volunteers — **not a cleared medical device**.
> **Numbers rule:** every figure below is copied from `BUILD_LOG.md` §2 (Vivek's face, `RMX3392`). Lip-reading numbers are **offline evaluations of recorded clips**, never live-demo results. `[PENDING 02:30]` = not measured yet; do not say a number for it on stage.

**Setup:** Core-40 is the default vocabulary — **all 40 core words are kept**. `Core-25` is only a Diagnostics toggle; do not switch to it on stage. Vivek's 200 Train clips enrolled (Settings → Enroll Recorded Train Clips). Media volume up, front camera well lit, phone on a stand.

**Gestures (locked):** Top-1 = **Centre**, Top-2 = **Left**, Top-3 = **Right**, **Look Up = Retry**. Word Mode **never** auto-speaks; only an explicit **Speak** tap or gaze **Speak chip** speaks. Emergency cards speak immediately on tap / full dwell (the SOS bar only opens the menu).

---

## 0:00–0:25 · ICU hook + Airplane Mode check

**Do:** Hold up the phone. Swipe down the status bar so **Airplane Mode ON** is visible to the room. Close it.

**Say:**
> "Picture waking up in an ICU with a breathing tube. You're awake. You understand everything. You can't talk, and you're too weak to type. You can still move your lips and your eyes.
> This is an ordinary Android phone, in Airplane Mode. No Wi-Fi, no cellular. Everything you're about to see runs on this phone."

**If it goes wrong:** Airplane Mode not showing → toggle it from the status bar while talking; say *"Let me show you that it's off the network."* Do not continue the offline claim until it is visible.

---

## 0:25–0:50 · Emergency EN — tap / dwell safety net

**Do:** Tap the red **SOS** bar → Emergency menu opens → tap the English card **"I need water"** (it speaks). Then point at another English card and hold your gaze on it for a full dwell → it speaks.

**Say:**
> "A patient needs a way to call for help. One tap, or one long look, and the phone says it out loud. These phrases are recorded audio stored on the phone, so they work with no network."

**If it goes wrong:**
- Silent → *"Volume's down on this stage."* Raise media volume, tap once more. Still silent → *"I won't claim that played."* Show the on-screen card text and move on.
- Gaze dwell doesn't fire (live gaze is `[PENDING 02:30]`) → *"Eye-dwell is still being verified on this phone, so I'll use touch."* Tap the card.

---

## 0:50–1:10 · 5-second gaze calibration

**Do:** Open gaze calibration. Follow the targets for 5 s: **Centre → Left → Right**.

**Say:**
> "Five seconds, and it learns where this person's eyes sit — left, centre, right — for this face and this stand angle."

**If it goes wrong:** Calibration stalls or restarts → one retry at most. Then: *"Eye control is still being verified live — I'll confirm by touch."* Use touch for every later confirmation and keep the script moving. Live Gaze 30-pick accuracy and 2-minute 0-false-positive Midas check: `[PENDING 02:30]` — **say no gaze accuracy number.**

---

## 1:10–1:55 · Hero Word Mode: "I" → "need" → "blanket"

**Do (repeat for each word):**
1. Mouth the word silently. Three candidates appear: **Top-1 highlighted in the Centre**, Top-2 Left, Top-3 Right.
2. Confirm with gaze (Centre / Left / Right), or tap the candidate.
3. After a pick, keep your eyes resting on the Centre and show that nothing fires again.
4. After all three words, the sentence reads **"I need blanket"**. Tap (or gaze-hold) the **Speak chip**. It speaks only now.

**Say (word by word):**
> "I mouth 'I'. It shows three guesses. The best guess sits in the centre. I look at it, it's picked.
> Now watch my eyes stay in the centre. Nothing else fires. After a pick the phone waits — about nine-tenths of a second, or until I glance away — before it will accept another one. That's the Centre Re-Arm rule, so a tired patient can't send a word by accident.
> 'Need.' Picked.
> 'Blanket.' The phone has a small ICU sentence model, so after 'I need' it expects words like 'blanket' and ranks them higher.
> Notice it hasn't spoken. Nothing speaks until I choose Speak." *(Tap Speak → "I need blanket" plays.)*
> "On held-out recordings of my lips, the right word is in the top three 74.1% of the time, across 81 test clips and 40 words. With the ICU sentence model, 'I need blanket' went from 0 of 8 to 8 of 8 in top-three on our canonical ICU test sentences."

**If it goes wrong:**
- Word lands at **Top-2** → look **Left** (or tap it). Top-3 → look **Right**. *"That's why there are three choices. Top-1 alone is 39.5% on those same 81 clips, so I expect to choose."*
- Word is in none of the three → **Look Up = Retry**, mouth it again once. Still absent → *"Not this time."* Say so and move to the next beat. Never call a missing word "recognized".
- Gaze won't confirm → tap candidates and say *"Touch backup, same safety."*
- Re-arm demo: if a second pick fires while eyes rest in centre, say so plainly: *"That's a bug I'd want to fix"* and tap Undo. Do not hide it.
- Speak is silent → show the sentence text; *"I won't claim that played."*

Numbers used: 74.1% Top-3 / 39.5% Top-1 = Hybrid A+B (80/20, calibrated, no LM), 81 Test clips, 40 words. `0/8 → 8/8` = Hybrid A+B + ICU N-gram LM, canonical ICU seed sentences (264 combos, offline), not free speech.

---

## 1:55–2:15 · "Learning your lips" meter + 1→5 shot recovery

**Do:** Point to the **"Learning your lips"** meter after the confirmed picks.

**Say:**
> "Every word I confirm teaches the phone my lips. From recordings, with one example per word, the right word was in the top three 43.2% of the time. With five examples, 69.1% — same 81 held-out test clips.
> Some words jump a lot. 'Worse' was ranked twenty-fifth with one example. With five, it's number one."

**If it goes wrong:** Meter missing or unchanged → *"The meter is just progress on screen. The evidence is the recorded curve I just quoted."* The meter itself is **not** a measured accuracy.
`[PENDING 02:30]` extra-takes re-score: if Vivek's 02:30 session adds a verified re-score, update this beat from `BUILD_LOG.md`; until then say only the 43.2% → 69.1% line.

Numbers used: Engine A, 81 held-out Test clips, 40 words: 1 take Top-3 43.2% → 5 takes Top-3 69.1% (+25.9 pts). `worse` rank `25→5→1→1→1` (and `29→8→2→1→1`).

---

## 2:15–2:32 · OOV safety gate — "Not sure, try again"

**Do:** Mouth a word that is **not** in the vocabulary. Look for **"Not sure, try again"**.

**Say:**
> "If I mouth something it doesn't know, it should say so instead of guessing. 'Not sure, try again.' It's not perfect: on 40 out-of-vocabulary clips it caught 45.0% while wrongly rejecting 9.9% of real words."

**If it goes wrong:** It shows a normal candidate instead → *"That's one it missed — it's why nothing speaks until I confirm."* Do not retry until it rejects, and never stage it.

Numbers used: Hybrid A+B (80/20, calibrated), `tau=0.868`: 45.0% OOV rejection at 9.9% false rejection; 40 OOV clips (36 unseen words + 4 still/blink controls); false rejection is measured on in-vocabulary clips.

---

## 2:32–2:45 · Atomic Undo rollback

**Do:** Tap **Undo** → "blanket" disappears from the sentence.

**Say:**
> "Mistake? Undo. It removes the word and also rolls back what the phone learned from it, in one step."

**If it goes wrong:** Word stays → *"Undo didn't take — I won't claim a correction."* Move on.

---

## 2:45–3:00 · Hindi & Kannada offline Emergency closer + honest disclaimer

**Do:** Tap SOS → Emergency menu → switch to **Hindi**, tap a card (speaks) → switch to **Kannada**, tap a card (speaks).

**Say:**
> "And the nurse might not speak English. Hindi and Kannada phrases, also stored on the phone, still no network.
> To be straight with you: this is a prototype, tested on healthy volunteers. It is not a cleared medical device. Thank you."

**If it goes wrong:** Silent → show the on-screen card text and say playback is unverified. Don't promise arbitrary Kannada sentences in Word Mode — they need an offline Kannada speech pack still unverified on `RMX3392`; only bundled Kannada Emergency audio is claimed.

---

## Stage-safe numbers (copy-checked against `BUILD_LOG.md`)

| Claim | Value | Sample / condition |
|---|---|---|
| Right word in top 3 (no LM) | **74.1%** | Hybrid A+B 80/20 calibrated, **81** Test clips, 40 words |
| Top-1 (no LM) | **39.5%** | same 81 Test clips |
| ICU LM sentence test | `"i need blanket"` **0/8 → 8/8** | canonical ICU seed sentences, 264 combos, offline replay |
| 1 → 5 takes Top-3 | **43.2% → 69.1%** (+25.9 pts) | Engine A, 81 Test clips, 40 words |
| OOV rejection | **45.0% @ 9.9% FR** | **40** OOV clips, `tau=0.868` |
| Training data | 200 Train clips | 5 takes × 40 words, Vivek's face, `RMX3392` |
| ONNX encoder | CPU EP **317.3 ms** median | **20** runs, `RMX3392`, 4 threads; XNNPACK **413.2 ms** tested and rejected |

**Say nothing numeric about:** live Gaze 30-pick accuracy and 2-minute Midas check `[PENDING 02:30]`; extra-takes re-score `[PENDING 02:30]`; 3× consecutive Airplane Mode Finish Line run `[PENDING 02:30]`. Never quote JVM tests (`:core-gaze:test` 34/34) or `RMX5108` runs as live phone accuracy.
