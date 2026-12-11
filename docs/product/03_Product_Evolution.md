# 03 — Product Evolution

Every version of Lazarus, what changed, and why. Vivek's role was to dream; Claude's was to reality-check and say honestly when an older version was better.

---

## v0 — The GPT handoff
- **What:** a camera plus a wearable sensor (EMG, contact mic or IMU) that recognises 5–20 fixed phrases for one calibrated person, then speaks them.
- **Demo idea:** judges pick a phrase; the screen shows signals, confidence and latency; compare camera-only, sensor-only and both together.
- **Backup idea:** TrueVoice.
- **Problems found:** cheap EMG doesn't work, a contact mic picks up almost nothing for silent speech, and the real risk was proving the sensor adds anything beyond the camera.

## v1 — Headset (Vivek's idea)
- **What:** a call-centre-style boom headset. The "mic" at the end of the arm is a small USB camera aimed at the mouth. Two MPU6050 IMUs (jaw plus a behind-ear reference) go to an ESP32, and a laptop does all the processing offline. 5–8 phrases.
- **Why it was good:** the mouth stays framed when the head moves; it's wearable; it demos well; the boom carries camera and sensor together.
- **Pitch:** cheap and wearable, built from parts anyone in India can buy. No "first" or "novel".
- **Weaknesses:** needs hardware to build and possibly break; similar devices already exist in research; the jaw sensor's value was never proven (it probably can't separate p/b/m); there was no strong demo of its value apart from "still works when the mouth is covered".

## v1.5 — Headset + phone as the processor
- **What:** the same headset, but the phone does the processing (MediaPipe on Android, ESP32 over BLE, offline TTS). Training happens on the GPU laptops, and a laptop is the backup demo.
- **Why:** truly portable; the only extra thing to buy is the headset.
- **Risk:** plugging a USB camera into Android (UVC) works on some phones and not others.
- **Additions:** prototype framing, "not sure" rejection for random sentences, calibrating a judge's face in 10–15 repetitions, and phrase output in up to 10 languages.

## Turning point — "menu vs free writing"
Vivek had assumed real-time open speech, while the plan had quietly been a fixed-phrase menu. Researching free writing produced the **three levels** (menu → word box → any sentence) and the key trick: **a limited vocabulary plus per-person tuning makes it usable**.

## v2 — Phone + eyes (Vivek's pivot) ★
- **What:** no headset and no sensors. Mouth a word at the phone's **front camera**, see the **top 3 guesses**, pick one by **eye gaze**, and each pick **teaches the lip model and next-word prediction**. The sentence builds word by word, then is spoken.
- **Why it beats the headset:**
  - No hardware.
  - Judges get it in seconds.
  - A real user: an ICU patient who can move their lips but is too weak to type.
  - A clear new part: the loop.
- **What was lost:** the IEEE/electronics angle and working with the mouth covered. Claude's call: don't go back.
- **Cost:** speed, because every word needs mouth → look → pick. Fix: common phrases as one-step shortcuts.

## v3 — The dream, walked back to reality
- **Dream:** mouth any sentence at natural speed into the phone alone, words appear, fix with a glance.
- **Reality fixes:**
  - The big model runs on a laptop (the phone streams its camera over USB with scrcpy).
  - A word box of about 100–200 words plus a few minutes of personal tuning.
  - The system **steps through uncertain words** (gaze can't pick a specific word in a line).
- **Ladder:** Safe (phrase menu) → Middle (word by word) → Showpiece (natural-speed word-box sentences, phone + laptop) → Dream (not this week).
- Built as **one app with modes**.
- "Half portable, working on full portability; speech output already on-device and multilingual."

## v4 — After the research reports
- **Gaze:** Look to Speak edge glances (past the left edge / hold the centre / past the right edge), a 5 s calibration, hold-to-confirm, tap as backup.
- **Word box:** start at 25–40 words, grow towards 100 once accuracy holds.
- **Rules-safe fallback:** landmarks + DTW, no pretrained weights.
- **Multilingual:** promised for phrases, a bonus for built sentences.
- **Best demo:** a live **"learning your lips" meter**.

## Detour — "Why only medical?"
- Vivek: travellers on planes and trains who don't want to speak aloud.
- Reality: a traveller can type, so silent speech must match typing in speed and accuracy, which means open dictation, the hardest version.
- New evidence: one developer got about 1 in 6 words wrong after 20 minutes of personal fine-tuning.
- Idea: "one engine, two modes" (open for everyone, assisted for patients).
- **Vivek's final call:** a normal person would just type; even voice dictation isn't perfect; **put open dictation off ("kinda")**.

## v5 — FINAL, locked ★★
- **Default baseline:** word mode, a box of about 100 words, any sentence from those words, fine-tuned to the user's face, edge-glance confirm, learning loop, "not sure", emergency phrase menu, offline speech in English, Hindi, Kannada and more.
- **Advanced mode (stretch):** a laptop over USB runs Auto-AVSR on whole sentences; the user fixes the uncertain words with a glance. Vivek's dream version adds double-blink to send.
- **Future scope:** fully on-phone sentence mode; open dictation for everyone.
- **Cut entirely:** the headset, the jaw sensor, lidar, EMG, contact mic, "any sentence" as a promise, native on-phone sentence mode as a promise.

## What was dropped, and why

| Dropped | Why |
|---|---|
| EMG | Weak even with research hardware, hard to get, electrodes on the face |
| Contact mic | Almost no signal when mouthing silently |
| Lidar | 8×8 resolution is too blurry for lips |
| Jaw IMU | Value over the camera never proven; adds hardware |
| Headset | Phone-only is simpler, clearer and has a better user story |
| Gazing at a specific word | Phone gaze only resolves left / centre / right |
| Open dictation as core | Not accurate or fast enough to beat typing for normal users |
| Sentence mode natively on the phone | No phone-ready sentence model; quantising is a fiddly side experiment |
