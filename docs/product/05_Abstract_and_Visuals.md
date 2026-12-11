# 05 — Abstract and Visuals

## Writing approach
- **Template:** the official HACK-Z 2026 abstract template. Sections in order: title, domain, team name, member table, problem statement, objective, proposed solution, block diagram, tools, applications/key features. Abstracts are submitted as PDF.
- **Is vs wishes to be:** write what the product **is** at demo level, plus one line of future. Present tense for the core; "stretch" / "future scope" for the dream.
- **Tone:** aggressive about the problem, the vision and the difference; honest about results; no "first"/"novel"/"breakthrough"; only one safety line, at the end.
- **References:** numbered [n] markers with clickable links (and visible URLs, so they still work when printed).
- **Placeholders left for the team (in red):** team name, member table, and "[One sentence on what the team will build during the 12 hours.]"

## How it was built

### Round 1 — ChatGPT Work mode builds everything
- Claude wrote the full prompt: locked product, drafted section text with [VERIFY] markers, the 3D tool recipe, three image specs, assembly and verification (`prompts/02_Abstract_Build_Prompt.md`).
- The hero image followed Vivek's direction: a front 3D view of the bed, the patient in it, the phone on a tripod or arm pointed at the patient, and a side panel showing everything the app does.
- **GPT's output:** 4 pages, template intact, 7 clickable references, a clean block diagram, a great app panel. The DISSECT statistic was verified correctly.
- **Problems:**
  - The human face looked horrific (in three places).
  - The phone sat above and behind the head, pointing down, so it couldn't have seen the lips.
  - The patient was tiny in a frame dominated by the bed.
  - GPT softened the text.
  - The references showed "Source" instead of the URL.
  - A heading was orphaned at the bottom of a page.

### The Sonny request
Vivek asked for Sonny's face from *I, Robot*. Claude declined, because it's a studio-owned character design and a lookalike counts too. Claude offered original directions instead: a smooth mannequin, an original friendly robot (story risk: why does a robot need a voice?), or a stylised clay human. **Vivek chose a subtle mix of smooth mannequin and friendly robot, staying out of the uncanny valley.**

### Round 2 — Original character (prompt: `prompts/03_Character_Revision_Prompt.md`)
- **New character:** Xbot rig, custom egg-shaped head, navy oval eyes with a highlight, coral sculpted lips, a face seam, teal-ring ear discs, a small neck dressing, matte materials. It must not resemble any existing character.
- **Hero fixes:**
  - Closer framing.
  - Phone in front of the face at eye level, 60–80 cm away, screen facing the patient.
  - Teal camera frustum.
- **Exact new problem-statement text** (punchier: "An estimated 8,500 Indians a year…", "…catch fewer than half the words: 43.55%…", "SRAVI reads lips, but only from a fixed list… Look to Speak lets the eyes choose, but it cannot read lips… Lazarus does both").
- **Result:** text fixes done correctly, but Vivek said: "what's the obsession with scary faces lol?!"

### Round 3 — Face fix (prompt: `prompts/04_Face_Fix_Prompt.md`)
- **Diagnosis:**
  - Realistic lips pasted onto a blank egg (the creepiest part).
  - A dead doll stare (flat eyes, no lids or brows, set high and wide).
  - Too much empty face.
  - A seam that looked like a mask.
  - Hero head too close; stiff arms.
- **Fix:** baby-schema / mascot proportions.
  - Features low and close together.
  - Bigger eyes with two highlights and soft lids.
  - Blush, a small simple mouth, warm cream colour, no seam.
  - Eyes looking at the phone.
  - Three variants (A/B/C) to pick from.
- GPT picked variant B ("gentle smile").

### Round 4 onwards — Done in-house (Vivek: "diminishing returns")
Claude took over GPT's project (`build/scene.js`, `build/mascot.js`, `build/illustrations.js`, `start-render.sh`, `swap-artwork.py`):

| Step | Vivek's feedback | Change |
|---|---|---|
| 1 | (GPT's B face mostly fine; close-ups the issue) | Zoomed the close-up cameras (FOV 44.5/44.2 → 27/26) so the face fills the frame; moved the eye dots from *inside the pupils* (glowing-eyes look) to rings around the eyes; made the lip dots bigger |
| 2 | "The blue dots outline make it look creepy" | Removed every dot from the face; just a small teal corner frame around the mouth (the "Lips ✓ Eyes ✓" chip still signals tracking) |
| 3 | "No real lips, circular eyes… just a line… literally a smiley face" | Rebuilt the face: plain round navy dot eyes, one curved smile line; removed lids, brows and sculpted lips |
| 4 | "Add a box and some strategic dots on the face showing facial recognition" | A teal face box with bold corner brackets and a "FACE LOCKED" tag in its bottom-right corner; 9 small teal dots with white rims, **kept off the features**: forehead, between the eyes, beside each outer eye, both cheeks, both mouth corners, chin |

After each change: re-render, then swap only the two image streams into the DOCX and PDF with GPT's swap script. That script checks that it's still 4 pages, with identical text and identical links.

**Lesson:** dots *on* facial features (pupils, lips) read as creepy. Tracking marks should frame the face or sit on neutral spots.

## Final illustrations
- **Hero (`deliverables/Lazarus_Hero.jpg`):** a hospital bed with the smiley-faced mascot patient (head raised), the phone on a bedside arm in front of the face, and a side-panel phone mockup showing: camera view with the face box and dots, "Offline", "Lips ✓ Eyes ✓", "EN · हिंदी · ಕನ್ನಡ", word cards pain | water | nurse (dwell ring on "water"), the left · centre · right hint, "I need → water" + Speak, a "Learning your lips" sparkline, and "SOS · Call nurse".
- **How it works (`deliverables/Lazarus_How_It_Works.jpg`):** 1 Mouth a word (close-up + "Silent" badge) → 2 Glance to choose → 3 It speaks and learns ("I need water" / मुझे पानी चाहिए / ನನಗೆ ನೀರು ಬೇಕು, "+1 word learned").
- **Block diagram (inside the PDF):** front camera → face & iris tracking → lip reader (top 3) + gaze selector → sentence builder (next word) → output (offline TTS, Indian languages, emergency phrases); a feedback loop labelled "every confirmed word trains your personal model"; a separate box for advanced mode (laptop over USB, Auto-AVSR).

---

## Final abstract text (as submitted, with placeholders)

**Project Title:** Lazarus: Speak Without a Sound
**Domain:** HealthTech / Assistive Technology
**Team Name:** [Team name]

*Hero caption:* Lazarus reads silent lips through the phone camera. The patient confirms each word with a glance.

### PROBLEM STATEMENT
A patient wakes up in the ICU. A tube in their neck keeps them alive and takes their voice. They are awake, aware and thirsty, and they cannot say a single word. An estimated 8,500 Indians a year receive a tracheostomy in intensive care [1]. Another 35,169 are diagnosed with laryngeal cancer every year [2], a disease that can cost them their voice box.

Today they point at alphabet boards, scribble when they are too weak to hold a pen, or mouth words that nurses struggle to read. Patients describe the frustration, distress and isolation of being voiceless [3]. Even people who rely on lip-reading every day catch fewer than half the words: 43.55% in one study [4].

The tools that exist each solve half the problem. SRAVI reads lips, but only from a fixed list of phrases [5]. Look to Speak lets the eyes choose, but it cannot read lips [6]. Lazarus does both, on the patient's own phone.

### OBJECTIVE
To give a voice back to people who can move their lips but cannot make a sound. In Lazarus, the patient's lips suggest the words, their eyes confirm them, and the offline Android app learns their lips with every confirmed word. Then it speaks for them.

### PROPOSED SOLUTION
Lazarus turns a phone camera's vision into a voice.
- **It reads lips.** MediaPipe tracks lips and eyes from one front-camera feed. An on-device model turns each silently mouthed word into its top three guesses.
- **It listens to your eyes.** Look past the left or right edge, or hold your gaze in the centre, to pick a word. Tap is a backup.
- **It learns you.** Every confirmed word teaches the personal lip model and updates next-word predictions as the sentence grows.
- **It speaks for you.** The phone speaks the finished sentence offline. The phrase set includes English, Hindi, Kannada and more.
- **It never puts words in your mouth.** When confidence is low, Lazarus says "not sure, try again." Only confirmed words are spoken.

Emergency phrases are one glance away: "I'm in pain," "I need water," "Call the nurse," or "Help." Word mode builds sentences from a box of about 100 words patients need. Advanced mode (stretch) reads a full sentence at natural speed on a USB-connected laptop. It highlights only the uncertain words for the user to fix with a glance.

Lazarus closes the loop: lips suggest, eyes confirm, the phone learns.

[One sentence on what the team will build during the 12 hours.]

### SOFTWARE / HARDWARE TOOLS USED
- **Android app.** Kotlin, Jetpack Compose, CameraX.
- **Face, lip and iris tracking.** MediaPipe Face Landmarker. One camera feed gives both the mouth crop and eye/iris position.
- **Lip reading.** ShuffleNet-V2 + temporal convolution network (reads motion sequences), on-device via ONNX Runtime / LiteRT. A few-shot classifier learns from each user's confirmed picks.
- **Next-word prediction.** On-device n-gram language model (counts word sequences) over the word box.
- **Speech output.** Android offline Text-to-Speech with Indian-language voices.
- **Advanced mode (stretch).** Laptop GPU running Auto-AVSR visual speech recognition [7] with vocabulary-constrained decoding (limits word choices). The phone connects over USB.
- **Hardware.** Android phone with front camera and a stand. GPU laptop and USB cable for advanced mode only.

### APPLICATIONS / KEY FEATURES
- **Silent speech.** For awake patients who can move their lips after tracheostomy, laryngectomy (voice box removal) or stroke.
- **Hands-free by design.** Gaze confirmation helps people too weak to type or write.
- **Learns every user.** Each confirmed word updates the personal lip model.
- **Safe by default.** Lazarus asks the user to retry when uncertain and speaks only confirmed words.
- **Offline and private.** Core modes keep camera frames on the phone. Stretch mode uses USB.
- **Speaks India's languages.** English, Hindi, Kannada and more for phrase output.
- **Uses the phone you own.** Core modes need only an Android phone with a front camera and a stand.
- **Future scope.** Fully on-phone sentence mode and open dictation for trains, libraries and meetings.

**Lazarus gives back the one thing a hospital bed can take away. A voice.**

### REFERENCES
1. Gupta S et al. Dilatational Percutaneous vs Surgical TracheoStomy in IntEnsive Care UniT: A Practice Pattern Observational Multicenter Study (DISSECT). Indian J Crit Care Med, 2020. https://doi.org/10.5005/jp-journals-10071-23441
2. International Agency for Research on Cancer. India Fact Sheet. Global Cancer Observatory, GLOBOCAN 2024, 2026 release. https://gco.iarc.who.int/media/globocan/factsheets/populations/356-india-fact-sheet.pdf#page=2
3. Brambilla S et al. Communication difficulties in mechanically ventilated voiceless patients in intensive care units: A qualitative study. Nurs Crit Care, 2025. https://doi.org/10.1111/nicc.70037
4. Auer ET Jr and Bernstein LE. Enhanced Visual Speech Perception in Individuals With Early-Onset Hearing Impairment. J Speech Lang Hear Res, 2007. https://doi.org/10.1044/1092-4388(2007/080)
5. Musalia M et al. A user evaluation of speech/phrase recognition software in critically ill patients: a DECIDE-AI feasibility study. Critical Care, 2023. https://doi.org/10.1186/s13054-023-04420-x
6. Cave R. Look to Speak helps people communicate with their eyes. Google, 2020. https://blog.google/company-news/outreach-and-initiatives/accessibility/look-to-speak/
7. Ma P et al. Auto-AVSR: Audio-Visual Speech Recognition with Automatic Labels. IEEE ICASSP, 2023. https://arxiv.org/abs/2303.14307

*Lazarus is a communication prototype, not a medical device. It is tested on healthy volunteers and is not a replacement for clinical care.*
