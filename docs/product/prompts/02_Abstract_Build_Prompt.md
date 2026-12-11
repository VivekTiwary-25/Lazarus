# Prompt 2 — Abstract Build Prompt (ChatGPT Work mode)

Full brief for GPT to research stats, write the Lazarus abstract in the HACK-Z template and render the 3D illustrations. Attach the HACK-Z template DOCX (and the CPR Coach PDF as the quality reference).

```text
You are producing a hackathon abstract document for "Lazarus", a student project entering HACK-Z 2026 (SIT Tumakuru, India; organised by the IEEE Photonics & Communications Society chapter; theme "Vision to Innovation"). Work end to end: research, write, generate illustrations, assemble the document, verify it, and hand back finished files. Do not stop to ask me questions; make sensible decisions and list them at the end.

ATTACHED FILES
1. HACK-Z-2026-Abstract-Template.docx — the official template. You MUST fill this exact template (keep its logos, header, heading styles and section order).
2. CPR_Coach_HACK-Z_2026_Abstract.pdf (if attached) — a finished abstract from another team in the same template. Match its visual quality, layout and tone.

=====================================================================
PART 1 — THE PRODUCT (locked; do not change, add or remove features)
=====================================================================
Lazarus is an Android app that lets people who can move their lips but cannot make a sound "speak" using only a phone.

How it works:
- The user silently mouths a word at the phone's front camera.
- Lazarus reads the lip movements and shows its TOP 3 guesses on screen.
- The user confirms the right one with a GLANCE: look past the left edge of the phone = option 1, hold gaze in the middle = option 2, look past the right edge = option 3 (same coarse-gaze approach Google's Look to Speak uses; tap is a backup).
- Every confirmed pick teaches Lazarus that user's lips (personal model improves with use) AND improves next-word predictions.
- When the sentence is ready, the phone speaks it aloud — offline, in the user's language (English, Hindi, Kannada and more for the phrase set).
- If Lazarus is not confident, it says "not sure, try again" instead of guessing. It never speaks words the user did not confirm.

Modes:
- Emergency phrase menu: large, instant phrases ("I'm in pain", "I need water", "Call the nurse", "Help").
- Word-by-word sentence building from a word box of about 100 words a patient actually needs.
- ADVANCED MODE (stretch, label it as such): mouth a whole sentence at normal speed; a laptop connected over USB runs the heavier lip-reading model; Lazarus highlights only the words it is unsure of and the user fixes them with a glance.
- Future scope (one line only): fully on-phone sentence mode; open dictation for everyone (silent speech in trains, libraries, meetings).

Target users: ICU patients with a tracheostomy/breathing tube, people whose voice box was removed (laryngectomy), some stroke patients — awake, aware, able to move their lips, often too weak to type or write.

Technology (use exactly these in the Tools section):
- Android app: Kotlin, Jetpack Compose, CameraX
- Face, lip and iris tracking: MediaPipe Face Landmarker (one camera feed gives both mouth crop and eye/iris position)
- Lip reading: lightweight visual speech recognition model (ShuffleNet-V2 + temporal convolution network) running on-device via ONNX Runtime / LiteRT, plus a personal few-shot classifier that learns from every confirmed pick
- Next-word prediction: on-device n-gram language model over the word box
- Speech output: Android offline Text-to-Speech with Indian-language voices
- Advanced mode: laptop GPU running Auto-AVSR visual speech recognition with vocabulary-constrained decoding, phone connected over USB

=====================================================================
PART 2 — WRITING RULES (important)
=====================================================================
- Be AGGRESSIVE and confident about the problem, the vision and what makes Lazarus different. Short punchy sentences. Present tense for what Lazarus does.
- Be HONEST about results: never invent accuracy numbers, user counts, lives saved or clinical outcomes. Never use "first", "world's first", "novel", "never been done", "breakthrough". This is a prototype tested on healthy volunteers.
- Do NOT hedge repeatedly. No "may", "might", "estimates", "experimental" sprinkled through the text. Exactly ONE safety line at the end of the document.
- Plain English a judge can skim. No jargon without a 3-word explanation.
- Keep my draft text below as close as possible; only edit to fit verified statistics or length.

=====================================================================
PART 3 — SECTION TEXT (use this; fill [VERIFY] items from research)
=====================================================================
Project Title: Lazarus: Speak Without a Sound
Domain: HealthTech / Assistive Technology
Team Name: [Team name]   ← leave as a red placeholder
Team Members table: leave empty

PROBLEM STATEMENT
A patient wakes up in the ICU. A tube in their neck keeps them alive and takes their voice. They are awake, aware and thirsty — and they cannot say a single word. [VERIFY: number of tracheostomies per year — e.g. the SRAVI ICU study (Critical Care 2023) cites ~14,000 per year in the UK and ~58,800 in the US; find an India figure if one exists.] [VERIFY: India laryngeal cancer burden — new cases per year from GLOBOCAN / ICMR / a peer-reviewed source.] Thousands more lose their voice to throat surgery or stroke.
Today they point at alphabet boards, scribble when they are too weak to hold a pen, or simply give up. [VERIFY: a study showing ICU patients who cannot speak experience significant distress/frustration/fear — cite it.] Nurses try to read lips; most people can't. [VERIFY: figure that even skilled lip-readers understand only ~30–45% of spoken English — a MELDER CHI 2024 paper cites this; verify the original source.]
Lip-reading apps exist, but they only understand a fixed list of phrases. Eye-gaze boards exist, but they can't read lips and are slow. Nobody has put both into the phone in a patient's hand.

OBJECTIVE
To give a voice back to people who can move their lips but cannot make a sound: an offline Android app where the patient's lips suggest the words, their eyes confirm them, and the phone learns their lips with every sentence — then speaks for them.

PROPOSED SOLUTION
Lazarus turns a phone camera's vision into a voice.
[insert "How it works" illustration here]
• It reads lips. MediaPipe tracks the lips and eyes from a single front-camera feed. An on-device lip-reading model turns each silently mouthed word into its top 3 guesses.
• It listens to your eyes. Glance left, centre or right to pick the right word — no hands, no touch, no typing.
• It learns you. Every confirmed word becomes a new training example. The more you use Lazarus, the better it reads your lips. Next-word prediction makes each guess sharper as the sentence grows.
• It speaks for you. The finished sentence is spoken aloud — offline, in English, Hindi, Kannada and more.
• It never puts words in your mouth. If Lazarus isn't sure, it says "not sure, try again" instead of guessing.
Emergency phrases are always one glance away. Word mode builds any sentence from a box of ~100 everyday words. Advanced mode (stretch goal) reads a whole sentence at natural speed with a laptop connected over USB, and asks the user to fix only the words it is unsure of.
Existing lip-reading apps recognise a fixed phrase list; existing eye-gaze apps can't read lips. Lazarus closes the loop: lips suggest, eyes confirm, the phone learns.
[One sentence on what the team will build during the 12 hours.]  ← leave as a red placeholder

BLOCK DIAGRAM
[insert block diagram illustration]

SOFTWARE / HARDWARE TOOLS USED
(bullet list — from Part 1 Technology; hardware: any Android phone with a front camera, phone stand; laptop with GPU for advanced mode only)

APPLICATIONS / KEY FEATURES
• Silent speech for the voiceless — ICU tracheostomy, laryngectomy and stroke patients.
• Hands-free by design — eyes confirm, so weak or immobile patients can communicate.
• Learns every user — personal lip model improves with every confirmed word.
• Safe by default — "not sure" instead of a wrong word; nothing is spoken without confirmation.
• Offline and private — no internet, no cloud; camera frames never leave the phone.
• Speaks India's languages — Hindi, Kannada and more for phrase output.
• Costs nothing extra — runs on a phone hospitals and families already own.
• Where it goes next: hospital ICUs and rehab wards, fully on-phone sentence mode, and silent dictation for everyone.
Closing line (bold): Lazarus doesn't just read lips. It gives back the one thing a hospital bed takes first: a voice.
Safety line (italic, small, grey, the ONLY caveat in the document): Lazarus is a communication prototype, not a medical device; it is tested on healthy volunteers and is not a replacement for clinical care.

REFERENCES
Numbered [1], [2]… matching in-text markers. Each reference: authors/organisation, title, venue, year + a clickable hyperlink.

=====================================================================
PART 4 — RESEARCH / CITATION RULES
=====================================================================
- Verify every [VERIFY] item against a PRIMARY source (peer-reviewed paper, PMC/PubMed, government/ICMR/WHO/GLOBOCAN, official organisation page). Prefer India-specific figures where they exist.
- Put the number exactly as the source states it. If you cannot verify a claim, REMOVE that sentence rather than keep an unverified number. List removed claims in your final report.
- Also cite: SRAVI (Liopa) as existing phrase-level lip-reading app; Google Look to Speak as existing eye-gaze app.
- Do not cite news aggregators or SEO blogs.

=====================================================================
PART 5 — ILLUSTRATIONS (quality bar is HIGH)
=====================================================================
Overall look: polished, modern product-launch quality — soft 3D renders + clean glassy UI overlays. NOT flat clip-art, NOT ASCII, NOT stock photos, NOT real app screenshots. Consistent palette across all three images:
navy #141B2D (text/dark UI), accent red #FF4D5A (corrections/emphasis), teal #2EE6C5 (tracking/AI), soft backgrounds #F6F8FC → #EEF3FA, white cards with soft shadows, rounded corners (28–40px). Font: Inter (UI), Noto Sans Devanagari and Noto Sans Kannada for Hindi/Kannada text. No emoji.

TOOLS (use these; they produced the reference quality):
- Three.js (npm "three") rendered in headless Chromium via Playwright. Launch flags: --use-gl=angle --use-angle=swiftshader --enable-unsafe-swiftshader --ignore-gpu-blocklist. Serve files via a local http server (ES modules don't load over file://). Render at deviceScaleFactor 2.
- Human models: Mixamo-rigged GLB files from the three.js repository, e.g. https://raw.githubusercontent.com/mrdoob/three.js/dev/examples/models/gltf/Michelle.glb (stylised woman, textured) and .../Xbot.glb (mannequin). Bone names: mixamorigHips, mixamorigSpine, mixamorigNeck, mixamorigHead, mixamorigLeftArm/ForeArm/Hand, mixamorigLeftUpLeg/Leg/Foot, etc.
- Pose bones with an "aim" helper: rotate a bone so its child points at a world-space target (compute current child direction vs target direction in world space, setFromUnitVectors, convert back to the bone's local quaternion relative to its parent's world quaternion). Pose from the hips outward. Render pure side and front views to check the pose before composing final shots.
- Lighting: HemisphereLight + DirectionalLight with shadows, ACESFilmicToneMapping, exposure ~1.1, sun high to keep shadows short and soft. Warm, calm hospital room (light walls, soft floor, window light feel).
- Overlays: HTML/CSS/SVG layered over the canvas. When overlay dots must sit on the body (lips, eyes), compute them by projecting 3D bone/vertex positions with camera.project() — never place them by guess.
- Icons: lucide-static (npm). Fonts: @fontsource/noto-sans-devanagari, @fontsource/noto-sans-kannada.
- Export each image as JPG, 2600px wide, quality ~92.

IMAGE 1 — HERO (≈2.1:1 landscape, full page width)
Left ~60%: a 3D render, FRONT three-quarter view, of a hospital room: a hospital bed (build from rounded boxes: frame, mattress, raised head section, pillow, side rail, white/blue blanket covering the legs), a patient lying with the head section raised ~35°, face clearly visible, a small white dressing at the front of the neck (suggesting a tracheostomy; nothing graphic). Beside the bed, a phone on a tripod / flexible bedside arm, pointed at the patient's face, with a faint teal camera frustum from the phone to the face. Calm, warm, hopeful mood.
Right ~40%: a large portrait PHONE MOCKUP ("side panel") showing everything the app does, connected to the phone in the scene by a thin dotted leader line. The screen shows:
  - The camera view of the patient's face (render the same 3D scene from the phone's camera position, close on the face) with teal lip-contour landmark dots around the mouth and small iris dots on the eyes.
  - Three large word cards across the screen: "pain" | "water" | "nurse". The middle card ("water") highlighted with a filling ring = gaze dwell in progress; a small eye icon with a "look" hint (← left · ● centre · right →).
  - A sentence bar: "I need  →  water" with a "Speak" chip.
  - Status chips: "Offline", "Lips ✓  Eyes ✓", language chip "EN · हिंदी · ಕನ್ನಡ".
  - A small "Learning your lips" chip with an upward trend sparkline (NO percentages).
  - A big emergency button "SOS · Call nurse".
Caption under the image: "Lazarus reads silent lips through the phone camera; the patient confirms each word with a glance."

IMAGE 2 — HOW IT WORKS (≈3:1, three equal cards with arrows between)
Card 1 "Mouth a word": 3D close-up of the patient's face from the phone's view with lip landmark dots and a small "silent" (muted speaker) badge.
Card 2 "Glance to choose": phone screen with 3 word cards and an eye icon; gaze arrow pointing to the chosen card; hint "← left · centre · right →".
Card 3 "It speaks — and learns": phone with speech bubbles "I need water", "मुझे पानी चाहिए", "ನನಗೆ ನೀರು ಬೇಕು" plus a small "+1 word learned" chip.
Each card: image area on top, red numbered circle, bold title, two-line plain description.

IMAGE 3 — BLOCK DIAGRAM (≈2.4:1)
White rounded cards with lucide icons, arrows between, inside a dashed frame with a navy tag "RUNS ON THE PHONE · NO INTERNET · NOTHING LEAVES THE DEVICE".
Row: Front Camera → Face & Iris Tracking (MediaPipe) → splits into Lip Reader (on-device VSR, top-3) and Gaze Selector (left / centre / right) → Sentence Builder (next-word prediction) → Output card listing: Spoken voice (offline TTS) · Indian languages · Emergency phrases.
A highlighted feedback arrow from Gaze Selector back to Lip Reader labelled "every confirmed word trains your personal model".
A separate dashed box at the side: "Advanced mode (stretch): laptop over USB · Auto-AVSR sentence reading".

QUALITY CHECK each image: open it and look. Overlay dots must sit on the lips/eyes; no clipped text; no overlapping labels; the patient's face must be clearly visible and pleasant; consistent palette and fonts.

=====================================================================
PART 6 — DOCUMENT ASSEMBLY
=====================================================================
- Fill the attached .docx template (python-docx or direct XML edit). Keep the three logos, "HACK – Z 2026 / ABSTRACT" header, and every heading in its original order and style.
- Place the hero image after the team-members table (start of page 2 is fine), with its caption.
- Body text: Times New Roman 11.5 pt, justified, 1.12 line spacing; bullets with hanging indent; bold lead-ins in red (#C01E2E) for the Proposed Solution bullets.
- Placeholders (team name, "[One sentence on what the team will build during the 12 hours.]") in bold red so they can't be missed.
- Set "keep with next" on headings so no heading is stranded at a page bottom; no caption orphaned on the next page.
- Target 4 pages, maximum 5, US Letter, 1-inch margins. Adjust image widths (not font size) to avoid big empty gaps.
- References at the end with working clickable links.

=====================================================================
PART 7 — VERIFY, THEN DELIVER
=====================================================================
Before delivering: convert to PDF, render every page to an image and inspect it; check page count, gaps, image sharpness, overlay alignment, that every [n] in the text matches a reference, and that all links are clickable.
Deliver:
1. Lazarus HACK-Z 2026 Abstract.docx (editable)
2. Lazarus HACK-Z 2026 Abstract.pdf (submission)
3. The three illustrations as separate JPG files
4. A short report: sources used, any claims removed because they couldn't be verified, and any decisions you made.
```
