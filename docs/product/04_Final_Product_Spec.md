# 04 — Final Product Spec (locked)

## What Lazarus is
An offline Android app for people who can move their lips but can't make a sound: ICU patients with a tracheostomy, people whose voice box was removed (laryngectomy), and some stroke patients. They are awake and aware, and often too weak to type or write.

**Core loop:** lips suggest → eyes confirm → the phone learns → the phone speaks.

## Modes

| Mode | What it does | Where it runs | Status |
|---|---|---|---|
| Emergency phrase menu | Big instant phrases: "I'm in pain", "I need water", "Call the nurse", "Help" | Phone | Core |
| Word mode | Any sentence from a box of about 100 words; mouth one word at a time, see top 3, glance to pick | Phone | **Default baseline** |
| Advanced mode | Mouth a whole sentence at natural speed; laptop (Auto-AVSR, vocabulary-limited) reads it; uncertain words get highlighted; fix them with a glance | Laptop over USB | Stretch |
| Open dictation | Any sentence, for anyone, tuned to the user; after dictation, eye-fix words, double-blink to send | Laptop | Stretch / put off ("kinda") |
| Fully on-phone sentence mode | — | — | Future scope |

## Key behaviours
- **Top 3 guesses** for every mouthed word.
- **Gaze selection (Look to Speak style):** look past the left edge = option 1, hold the centre = option 2, look past the right edge = option 3. A 5 s calibration at the start, a hold-to-confirm timer, tap as backup.
- **Learning loop:** every confirmed word (1) becomes a training example for the user's personal lip model and (2) updates next-word prediction (an n-gram over the word box). Includes undo.
- **"Not sure, try again"** when confidence is low. Nothing is spoken unless the user confirmed it.
- **Offline speech output** in English, Hindi, Kannada and more for phrases; built sentences in other languages are a bonus.
- **Personal tuning:** the model adapts to the user's face.

## Tech stack (as in the abstract)
- **App:** Kotlin, Jetpack Compose, CameraX
- **Face, lip and iris tracking:** MediaPipe Face Landmarker; one camera feed gives both the mouth crop and the eye position
- **Lip reading:** ShuffleNet-V2 + temporal convolution network (word level) via ONNX Runtime / LiteRT, plus a personal few-shot classifier that learns from confirmed picks
- **Next word:** on-device n-gram over the word box
- **Speech:** Android offline TTS with Indian-language voices
- **Advanced mode:** laptop GPU running Auto-AVSR with vocabulary-limited decoding; phone connected over USB (scrcpy camera stream, Android 12+). The laptop does lip reading *and* gaze from the same feed.
- **Rules-safe fallback:** MediaPipe mouth landmarks + DTW on the team's own recordings (no pretrained weights)
- **Training:** teammates' RTX 4050 (6 GB) / 4060 Ti laptops; for fine-tuning the big model, freeze most of it and train adapters/LoRA (est)

## Demo story (the "best buildable" plan)
1. **Setup (30 s):** phone on a stand, 5 s eye calibration (centre, left, right).
2. **Emergency first:** mouth "water", glance to confirm, the phone says it. A safe opening that works first time.
3. **Hero moment:** word mode. "I" → "need" (next-word prediction already leans towards it) → "blanket". The phone says "I need blanket".
4. **Learning moment:** an on-screen **"learning your lips" meter** rises; a word it got wrong earlier is now right. Judges watch it learn.
5. **Safety moment:** a judge asks for a word outside the box → "not sure, try again".
6. **Showpiece:** plug into the laptop, mouth a full sentence, fix an uncertain word with a glance, it speaks. Pitched as where Lazarus is going.
7. **Closer:** the same phrase in Kannada or Hindi, for a nurse who speaks a different language.
- *Optional:* a triple-blink emergency gesture (only if it doesn't clash with gaze picking).
- *Judge variants:*
  - A judge asks Vivek to mouth a random sentence: say up front it's less accurate than the demo words (the number is known beforehand).
  - A judge wants to try it themselves: offer to calibrate to their face in 10–15 repetitions.

## Build plan and estimates (word-box version, with agents writing most of the code)

| Part | Estimate | Note |
|---|---|---|
| App skeleton, camera, face tracking | ~1 day | Familiar from CPR Coach |
| Lip model on the phone | ~1 day | **Riskiest part:** the phone's mouth crop must exactly match what the model expects (size, grayscale, 25 fps); compare phone output with Python on the same clip |
| Choose and record words | ~0.5 day | Pick from the model's 500-word LRW list where possible; 5 examples per word ≈ 25 min/person for 100 words, plus a separate test session |
| Learning loop + undo | ~0.5 day | |
| Next-word guessing | a few hours | |
| Eye picking | ~1 day | **Second-riskiest part:** tuning |
| Speech output, phrase menu, UI | ~0.5 day | |
| **Total** | **~4–5 days of work, ~2–3 days real time across 4 people** | Start soon, test early |

**Word box:** start with about 40 visually distinct words, run the accuracy test, and grow towards 100 only if it holds. The point where accuracy starts to drop is itself an honest number to show judges.

## Day-one go/no-go tests
- **Accuracy:** 20–25 words, 2–3 people, a fresh session → correct word in the top 3 at least 85% of the time.
- **Gaze:** 30 picks per person, plus 2 minutes of reading and blinking → at least 90% correct, no accidental picks.
- **Latency:** guesses within about 0.8 s on the real phone.
- **Open-mode check (cheap):** record 5 minutes, run untuned Auto-AVSR, then fine-tune and compare.
- **Fallback if word mode fails:** phrase menu + gaze + learning is still a complete product.

## Stretch design notes (Vivek's dream version)
- After dictation, the app **jumps from one uncertain word to the next**. For each one, glance left or right to pick a replacement, or hold the centre to keep it.
- **Double-blink to send:** two blinks within about 0.5 s, plus a short cancellable "sending…" countdown so natural blinks don't send by accident.

## Pitch rules
- Be aggressive about the problem, the vision and what's different. Be honest about results: it's a prototype tested on healthy volunteers, with no invented numbers.
- Never say "first", "world's first", "novel", "never been done" or "breakthrough".
- Mention that prior research exists (mostly lab-made or expensive) without dwelling on it. If asked directly: "Yes, the pieces exist; we built them into one offline Android workflow."
- One safety line, at the end only.
- In the abstract, describe what the product **is** at demo level. The dream goes in one line of future scope. Under-promise, over-show (judges compare the prototype to the abstract at the 2:30 PM evaluation).

## Historical bill of materials (headset era — no longer needed)
Boom headset frame, small USB camera (mini webcam or endoscope camera, IR is a bonus), 2× MPU6050 (jaw + behind-ear reference), ESP32, power bank, jumper wires and thin wire, breadboard, USB OTG adapter, medical or double-sided tape, cable ties, hot glue, Android phone, GPU laptops. Optional: Bluetooth speaker, spare parts, contact mic (only if someone already owns one).

**Final version needs only:** an Android phone with a front camera, a phone stand, and a GPU laptop plus USB cable for advanced mode.

## Open items at the end of the discussion
- Ask the HACK-Z coordinators whether pretrained models are allowed and what counts as the 40% pre-work.
- Demo phone: needs Android 12+ for USB camera streaming.
- Check VRAM on each laptop (4050 = 6 GB; is the 4060 Ti 8 or 16 GB?).
- Real accuracy numbers come only from the first recording session.
