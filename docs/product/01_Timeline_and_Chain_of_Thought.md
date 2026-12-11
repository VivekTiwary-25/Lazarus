# 01 — Timeline and Chain of Thought

This is the whole Lazarus discussion in order. Each step gives Vivek's input (**V**), what Claude found or advised (**C**), and what was decided.

---

## Phase 0 — Setting the ground rules

**V:** Read the GPT handoff to learn who I am and what the team is, then we'll discuss feasibility.

**C:** Read it. The handoff file stopped partway through section 11 (the live demo). Things that mattered:
- The abstract is due 8 Dec and HACK-Z is on 12 Dec. HACK-Z falls inside exam season.
- The rule that 40% of the work is done beforehand seems to contradict the "no pre-built solutions" rule.

**V (ground rules, important):**
- Don't trust everything in the handoff. Anything we discuss here wins.
- Don't bring up other topics in this thread, because it gets contaminated.
- Ignore GPT's internal scores (it rated the idea 91/100).

**C:** The full handoff demo plan:
- Judges pick a phrase.
- The screen shows the signals, the confidence and the latency.
- Camera-only, sensor-only and both together are compared.
- Lazarus was shortlisted, not approved, with **TrueVoice** (cryptographic protection against AI voice-impersonation scams) as the backup.

**V:** The brochure details are basically right. Run a feasibility and tech check. We have about a week, and the event is 12 hours, so not all-out like iTantra at SIH.

---

## Phase 1 — Feasibility of the handoff idea (camera + wearable sensor)

**C researched the papers in the handoff.** Most are real:
- UCLA magnetoelastic throat patch (Nature Communications 2024): 94.68%.
- Cambridge "wearable intelligent throat" textile choker (Nature Communications, Jan 2026): 4.2% WER on 5 stroke patients.
- The Nature Sensors review of sensing technologies.
- SilentWear (arXiv 2603.02847).

Two papers couldn't be found. Silent speech for laryngectomy patients goes back to at least 2009, and the MyoVoice device is in a clinical trial.

**C's sensor verdict:**
- **EMG is out:** SilentWear uses 14-channel research hardware and still gets only 77.5% on 8 silent words, falling to 59.3% across sessions. The cheap BioAmp EXG Pill is 1 channel at about ₹2,249 and was out of stock.
- **Jaw IMU is the realistic route:** MuteIt used 2 IMUs and got 94.8% on 100 words. JawSense exists too. MuteIt itself warns that the jaw alone isn't distinctive enough.
- **Contact mic:** there's very little vibration when mouthing silently.
- **Custom patches are out:** they have to be fabricated in a lab.

**Camera alone:** training on the one user matters a lot. On MIRACL-VC1, 66.7% for unseen speakers vs 79.2% speaker-specific. Mouthing silently moves the lips differently from talking aloud, so the training data has to be silent mouthing.

**The key insight:** the risk is no longer "will the sensor work?" but "**does the sensor add anything the camera can't already do?**"

**V:** Too many big words. Explain it simply, one chunk at a time.

**C** split it into 5 pieces:
1. How it "hears": the camera watches the lips, the sensor feels the jaw.
2. Prior art.
3. Which sensor.
4. How good the camera is alone.
5. The catch.

---

## Phase 2 — Vivek's headset idea

**V:** Imagine a call-centre mic with a boom arm, but the end of the arm is a small camera or lidar pointing at your mouth. It "picks up audio" like a mic, except there's no audio.

**C:** Strong idea.
- The mouth stays framed even when the head moves.
- The mouth is close and big in the picture.
- It's wearable, and it demos well.
- The boom could carry the camera *and* a jaw IMU.

**V:** Integrate it, and reality-check it.

**C (reality check):**
- **Prior art:**
  - A 3D-printed headset with a side camera.
  - Cornell SpeeChin: an IR camera necklace, 54 English + 44 Chinese commands.
  - Cornell EchoSpeech: sonar glasses, about 95% on 31 commands.
  - Patents for boom-arm mouth cameras.
- **Buildable:** easy. Watch out for wide-lens distortion when the camera is close, low light (needs IR), and use wired USB rather than an ESP32-CAM.
- **Lidar:** the VL53L5CX is an 8×8 grid (64 points at 60 Hz), probably too blurry for lips. It might tell jaw open from closed, and a quick test is cheap.
- **Verdict:** the headset is the body of Lazarus, not the novelty.

**Piece 2 (prior art, simply):** EMG, skin patches, cameras/sonar and jaw IMUs all exist, and almost all are lab-made or expensive. **The honest gap:** a cheap headset built from parts anyone in India can buy, combining camera and jaw sensor, trained in minutes.

**V (pitch strategy):** Don't volunteer that it's all glued together from existing parts. Say prior research exists and that it was lab-made.

**C:** That's fine, and normal in a pitch. But **never say "first", "novel" or "never been done"**. If asked, answer: "Yes, the parts exist in research. We made it cheap and put it in one headset."

**Piece 3 (sensor):** MPU6050 + ESP32 on the jaw.

**Piece 4 (camera alone):** probably good on a handful of clearly different phrases for one trained user. It can't separate p/b/m (they look the same on the lips), and it must be trained on silent mouthing.

**V:** Where does processing happen? A laptop is fine for the demo. Give me a narrative recap.

**C:** Everything runs on the laptop, offline. The camera plugs in by USB, and the ESP32 only relays the jaw readings. Small models run fine on an RTX 2050, or even a CPU.

**V:** Drop everything we're not doing. The headset is the default pitch. Give me the new brief (in words, not an artifact).

**C: Brief (headset version)**
- **Hardware:** a headset camera and an MPU6050 jaw sensor, with an ESP32 sending to the laptop.
- **Vocabulary:** 5–8 phrases ("I need help", "I need water", "Yes", "No", "Thank you").
- **Why both:** camera and jaw sensor cover each other's weak spots.
- **Pitch:** cheap and wearable. No medical claims; tested on healthy team members.
- **Demo:** mouth a phrase and it speaks; the screen shows lip tracking, the jaw signal, the prediction and the confidence; judges pick the phrase.
- **Open:** how to prove the jaw sensor adds value, real accuracy, and what hardware is on hand.

---

## Phase 3 — Phone as the processor

**V:** What if the phone does the processing instead of the laptop?

**C:**
- **Possible:** MediaPipe runs on Android, the model is small, TTS works offline, and the ESP32 can send over BLE.
- **Harder:** a USB camera into Android (UVC) is risky, an Android app is a lot more work, training still happens on a laptop, and battery drain.
- **Middle path:** laptop first, then phone.

**V:** The team isn't comfortable building Android apps, but we have tokens and time, and we've built apps before (iTantra, CPR Coach) with agents.

**C:** Right, I undersold the team.
- iTantra already did on-device speech models and Bluetooth.
- CPR Coach already did live camera feedback.

So the **phone becomes the main device**, the laptop is for training and is the backup demo. The one unknown is plugging a USB camera into the phone (fallback: a WiFi camera board).

**V:** Training runs on teammates' RTX 4050 / 4060 Ti laptops. We'll answer the open questions as we go.

**Piece 5 (the catch):**
- **Correction:** the jaw probably *can't* separate p/b/m, because the difference is in the throat and nose.
- **Way 1:** it still works when the camera can't see (hand over the mouth, a mask, dim light) for a few very different phrases.
- **Way 2:** show the numbers: camera only vs sensor only vs both.
- Both depend on the first recording session.

**V:** We don't need high accuracy. We'll call it a prototype and pre-pick easy phrases. If a judge says "try this", we'll already know the accuracy on random sentences. Also, we can speak the output in up to 10 languages.

**C:**
- Offered the "judge teaches it in a minute" option.
- 10 languages works offline because the phrases are fixed: store translations and use TTS. You mouth in one language and it speaks in any of 10.
- I misread "we figure it out" as "Anthropic figured out".

**V (correction):** I said "*we* figure it out". And the judge scenario is the judge asking *me* to mouth a random sentence; I'll warn them it's less accurate. Calibrating a judge's face in 10–15 repetitions is a nice extra.

**C:** A closed-set model **can't** output a sentence it wasn't trained on. It either picks the nearest phrase (a wrong answer spoken aloud) or says "not sure". So build in rejection, and pitch it as a feature: *"If it's one of the phrases it knows, it'll say it. If it isn't, it'll tell you it isn't sure instead of putting words in my mouth."*

---

## Phase 4 — "I thought we were doing real-time": menu vs free writing

**V:** I had a fundamentally different idea. I thought we were doing real-time processing of the input.

**C:** It *is* real-time; that's about speed. The real split is **menu** (fixed phrases) vs **free writing** (any sentence). Everything planned so far was the menu, because the handoff said 10–20 predefined phrases. I should have said that out loud earlier.

**V:** Check free writing. Can we run it? On Android? What's the latency? Assume a 4050 is the best device.

**C (research):**
- **Model:** Auto-AVSR gets 20.3% WER on LRS3 (voiced TED talks).
- **Worse for us:** silent mouthing, unfamiliar conditions and the headset angle all push it up.
- **Hardware:** about 250M parameters, which fits a 4050, at roughly 1 s per short clip (estimate).
- **Phone:** no sentence-level phone model exists; small phone models are single-word only.
- **Rules:** it could count as a "pre-built solution".
- **Licence:** the weights are under dataset (research-only) terms.
- **Language:** English only.
- **Verdict:** menu is the main demo; free writing is an experimental laptop mode.

**V:** Wait, list all the sensors and equipment we need. (See `04_Final_Product_Spec.md` → historical headset BOM.)

**V:** OK, let's dig into the cooler free-writing version.

**C (research):** three levels.
- **L1 Menu:** fixed phrases.
- **L2 Word box:** any sentence built from about 100 words.
- **L3 Full free writing:** any sentence at all.

Key findings:
- **L3 is too hard:** Cornell built a 34-hour wearable dataset and still got 26.3% WER on silent speech.
- **L2 is the exciting one:**
  - Lip-Siri goes from 36.87% WER on open sentences to 92% accuracy when limited to 100 command words.
  - Speaker adaptation with under 5 minutes of data helps a lot.
  - Show the top 2–3 guesses and let the user confirm.
  - LipLearner reaches F1 0.8947 on 25 commands from a single example each.

---

## Phase 5 — The pivot: phone + eyes

**V (new idea):** Forget the headset. You look at your phone and mouth something, and the front camera does the processing. It shows probable options on the screen, and **eye tracking chooses** the option. In the fancy version, the model **improves its predictions in real time**: if the user looks at one of 3 options when 4 words were possible, that influences the sentence being formed.

**C:** Got it. Mouth a word, see 3 guesses, glance to pick, and the pick teaches next-word prediction and the lip model, word by word.
- **Prior art:**
  - **SRAVI (Liopa):** about 40 ICU phrases, top-3 ranking.
  - **Google Look to Speak:** glance left/right/up to choose.
  - **New:** the combined loop.
- **Feasible:**
  - **Gaze:** 3 big options on the left, centre and right, with the phone on a stand. Google research: about 100 calibration frames, under 30 s.
  - **Lip reading:** isolated words on the phone work.
  - **Learning loop:** simple.
- **Cost:** speed, so keep common phrases as one-step shortcuts.
- **Premise:** ICU patients can move their lips but are too weak to type.

**V (role assignment):** "We're in idea land. I dream, you reality-check, and if the current product looks worse than an older one, tell me." How do we get the speed back? Maybe lip-read whole sentences and edit words with eye tracking. The cool version: speak and look at your phone at roughly normal speed, and it all works. Work back from that to reality.

**C (dream → reality):**
1. **Whole sentences need the big model.** The phone is the eyes, screen and voice; a laptop is the brain.
2. **Accuracy.** Use a word box of 100–200 words plus tuning.
3. **You can't gaze at a specific word.** The phone only resolves left, centre and right. Instead, **the system points**: it highlights one uncertain word at a time with 3 big alternatives.
4. **The learning loop still fits.**

| Level | Realistic this week? |
|---|---|
| **Dream:** any sentence, phone alone | No |
| **Showpiece:** natural-speed word-box sentences, phone + laptop, eyes fix uncertain words | Stretch |
| **Middle:** word by word | Likely |
| **Safe:** phrase menu | Yes |

**Honest comparison:** the phone version **beats the headset**. No hardware, instantly understood, a real user and a clear new idea. Losses: the IEEE electronics angle and working with the mouth covered. The jaw sensor's value was never proven, so don't go back.

**V:** Connect the phone to the PC over USB and run the model on the 4050 in near real time. Pitch it as "half portable", with on-device multilingual output. Could we quantise the big model for the phone ourselves?

**C:**
- **USB streaming:** scrcpy can stream the front camera over USB on Android 12+; it quotes 35–70 ms mirroring latency.
- **One camera:** only one app can use the camera at a time, so the laptop does both the lips and the gaze from the same feed.
- **The pitch:** "half portable" is honest.
- **Quantising:** possible in theory but fiddly (ONNX/TFLite/ExecuTorch, plus the decoder). Treat it as a side experiment for one agent.

**V:** Last try, then I drop it: search for a phone-runnable model, and give me a prompt for ChatGPT Work mode.

**C:**
- **Word level:** 2025 models exist with under 1.5M parameters at 92.3%, and ShuffleNet+TCN reaches 85.5% at 28.8M.
- **Sentence level:** nothing ready for phones.
- Wrote the full Work-mode research prompt (`prompts/01_Research_Prompt_WorkMode.md`).

**V:** Work mode is running. Recap as a friend and advisor.

**C:** Three versions, each better than the last.
- **Product now:**
  - Phrase menu (phone).
  - Word-by-word (phone).
  - Sentence mode (laptop, stretch).
- **Promise:** a prototype with honest numbers.
- **Advice:** the idea changed shape three times and the abstract is due today, so **lock it**. The research decides *how*, not *what*.

**V:** Not finalised yet. Word-by-word looks really lucrative, and sentence mode is a "wet dream". Let Work mode finish. Should the abstract say what the product *is* or what it *wishes to be*? (Shared the HACK-Z template.)

**C:** Write what it **is** at demo level, plus 1–2 lines of future. The 2:30 PM prototype evaluation compares the prototype to the abstract, so **under-promise, over-show**. Use present tense for the core and "is being extended towards" for the dream.

**V:** What's sentence mode, as you understand it?

**C:**
- Mouth a whole sentence at normal speed, built from the 100–200-word box.
- The text appears with uncertain words highlighted, and 3 alternatives per word on the left, centre and right.
- Glance at "Speak" to send.
- It runs on the laptop over USB.
- It's not "any sentence".

---

## Phase 6 — Research reports in (GPT + Neon)

**V:** Got reports from GPT and Neon. Verdict?

**C: GO, phone version.**
- **Phrase menu:** core.
- **Word-by-word:**
  - GPT says start with 25–40 words; Neon says 100–200.
  - Side with GPT: 100 words × 5 examples is about 25 minutes of recording per person.
- **Sentence mode:** laptop showpiece.
- **Novelty:** neither report found the exact loop. Wording: *"we built those pieces into one offline Android workflow."*
- **Which report to trust:** GPT for claims, Neon for the build plan. Neon overreached in places.

**Design changes:**
1. **Gaze uses Look to Speak edge glances:** past the left edge, past the right edge, or hold the centre. Add calibration, a hold-to-confirm timer and tap as backup.
2. **Rules-safe fallback:** MediaPipe mouth landmarks + DTW on your own recordings, with no pretrained weights.
3. **Multilingual:** promised for phrases, a bonus for built sentences.

**Licence:** the pretrained weights come from Oxford datasets and are non-commercial / research-only.

**Day-one go tests:**
- Top-3 accuracy ≥85%.
- Gaze ≥90%, with no accidental picks.
- Latency ≤0.8 s.

**V:** It's fine for a student hackathon, nobody cares about the licence. What's the **best** product we can build, given time, tokens and frontier models?

**C:** The best buildable Lazarus (see `04_Final_Product_Spec.md` for the 7-step demo):
- Emergency menu.
- Word mode with 25–40 words.
- Edge-glance picking.
- A **live "learning your lips" meter**.
- "Not sure" instead of guessing.
- A USB sentence-mode encore.
- A multilingual closer.
- Optional: a triple-blink SOS.

**V:** Why limit it to medical? Travellers on planes and trains don't want to speak. And I thought the big models on a laptop could do full flowing speech, so what happened? Explain everything; discussion mode, no hero sections.

**C:**
- **Why medical:** patients have small, predictable needs, which fits a small word box and good accuracy.
- **Why travellers are harder:** a traveller can just type, so silent speech has to match typing speed and accuracy, which means any sentence. That's the hardest version.
- **The laptop model always ran. The problem was the error rate:**
  - About 20% on voiced TED talks.
  - Errors roughly double for silent mouthing (about 12% → 23% in one study).
  - Add an unseen face and angle, and you could be at a third to half of words wrong out of the box.
- **A new finding from the GPT report:**
  - The "Duration" developer (Oct 2026) fine-tuned Auto-AVSR on about 20 minutes of one person's silent mouthing, going from **27.7% → 15.6% WER** (about 1 word in 6).
  - That's a developer report, not peer-reviewed.
  - MELDER reached about 20% WER using a phone camera with processing on a separate computer.
- **The word box is a dial, not a wall.**
- **Proposal:** one engine with two modes, *open* (for anyone) and *assisted* (for patients). "Silent speech for everyone, starting with the people who need it most."

**V (decision):** **The default baseline is word mode**: a box of about 100 words, any sentence built from those words, fine-tuned to the person's face. The **stretch** I really want: open dictation tuned to the user (aiming for about 1 in 6 wrong). When dictation ends, it switches to eye tracking, you fix words, and you **double-blink to send**. We'll try hard to demo it and may fail. I'm checking VRAM. How hard is the word-box version?

**C:**
- **Stretch tweaks:**
  - The app steps through the uncertain words for you, because you can't gaze at a specific one.
  - Double-blink needs a tight window (2 blinks within about 0.5 s) plus a cancellable countdown.
- **VRAM:** a laptop 4050 has 6 GB. Use LoRA/adapters with the big model frozen (estimate).
- **Word box difficulty:** medium. About 4–5 days of work, or 2–3 days split across 4 people.
- **Riskiest parts:** making the phone's preprocessing match the model's, and tuning the gaze.
- **Size:** start with about 40 words and grow towards 100.

**V (final call):** A normal person would just type. Silent dictation needs to be accurate and near real-time even in dim light. Even voice dictation isn't truly real-time, and I'm not confident a small team beats that. **I'm putting open dictation off, kinda.**

**C:** That's the right call. Remember that no silent dictation product exists anywhere yet, so this isn't falling short of something that already exists. Commit to the word box; open dictation becomes an encore if there's time.

*(The thread then moved to the CPR Coach abstract for another team, which is outside this archive, and came back to Lazarus afterwards.)*

---

## Phase 7 — The Lazarus abstract

**V:** CPR Coach is done ("Yeppp perfecttt"). Now let's finalise Lazarus.

**C (plan):**
- **Core:** the locked product.
- **Writing:** aggressive about the problem and the vision, honest about results.
- **Problem:** people who can move their lips but can't make a sound.
- **Visuals:** the same 3D pipeline.
- **Title idea:** "Lazarus: Speak Without a Sound".

**V:**
- **Hero image:** a front view of a 3D bed with the patient in it, a stand or tripod holding the phone pointed at the patient, and a side panel showing everything the app has.
- Tokens are precious, so have ChatGPT Work mode do it with very detailed instructions.

**C:** Wrote the full build prompt, with the drafted text, [VERIFY] markers, the 3D tool recipe and the image specs (`prompts/02_Abstract_Build_Prompt.md`).

**V:** GPT made it. Check it. The face looks horrific; don't attempt a human face. Use Sonny from I, Robot instead.

**C:**
- **Good:**
  - 4 pages, with the template intact.
  - 7 clickable references.
  - DISSECT verified: 923 tracheostomies in the study; 8,500 a year is the authors' extrapolation.
- **To fix:**
  - The face.
  - The phone is behind and above the head, so it couldn't see the lips.
  - GPT softened the text again.
  - The references show "Source" instead of the URL.
  - A heading is orphaned at the bottom of a page.
- **On Sonny:** declined, because it's a studio-owned character and a lookalike counts too. Offered original options: a smooth mannequin, an original friendly robot, or a stylised clay human.

**V:** A subtle mix of the smooth mannequin and the friendly robot, staying out of uncanny-valley territory.

**C:** Wrote the revision prompt (`prompts/03_Character_Revision_Prompt.md`).

**V:** Better, but "what's the obsession with scary faces lol?!"

**C:** Diagnosis:
- Realistic lips pasted on a blank egg.
- A dead doll stare.
- Too much empty face.
- A seam that looks like a mask.

Wrote the face prompt with baby-schema proportions and 3 variants (`prompts/04_Face_Fix_Prompt.md`).

**V:** We've hit diminishing returns. Let's do it ourselves here.

**C:** Took over GPT's project. GPT's chosen face (variant B) was mostly fine; the close-ups were the problem: the face was small in the frame, and the teal dots sat *inside the pupils*, which looked possessed. Zoomed the close-up cameras (FOV 44 → 27) and put rings of dots around the eyes.

**V:** The blue dot outlines make it look creepy.

**C:** Removed every dot from the face and used a small teal corner frame around the mouth instead.

**V:** No real lips and no eyelids. Circular eyes, and just a line instead of lips. Literally a smiley face.

**C:** Rebuilt the face as round navy dot eyes plus one curved smile line. Removed the lids, brows and sculpted lips.

**V:** Add a box and some strategic dots on the face to show facial recognition.

**C (final):**
- A teal face box with bold corner brackets and a "FACE LOCKED" tag in its bottom-right corner.
- **9 small teal dots with white rims, kept off the features:** forehead, between the eyes, beside each outer eye, both cheeks, both mouth corners and the chin.
- Swapped the new images into the DOCX and PDF. Still 4 pages, and only the 2 images changed.

**Status at the end:** the abstract is final. The team fills in the team name, the member table and the red "what we'll build in 12 hours" line, exports to PDF and submits on 8 Dec.
