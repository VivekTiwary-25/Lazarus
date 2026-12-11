# Prompt 3 — Character Revision Prompt

Sent with GPT's first ZIP. It replaces the human patient with an original mannequin + friendly-robot character, fixes the hero composition and phone position, and swaps in the punchier problem statement.

```text
You previously produced the Lazarus HACK-Z 2026 abstract (DOCX + PDF + three illustrations) using a Three.js + Playwright pipeline. I'm attaching that complete project ZIP. Revise it as described below. Reuse your existing scene, bed, room, phone stand, app panel, block diagram and document-assembly scripts; change only what this brief asks for. Work end to end without asking me questions, then deliver the files listed at the end.

=====================================================================
1. REPLACE THE HUMAN PATIENT WITH AN ORIGINAL CHARACTER
=====================================================================
The current human face looks uncanny and must be removed everywhere it appears (hero scene, hero phone panel camera view, "How it works" card 1). Do not use Michelle.glb or any realistic human face anywhere.

Design a NEW, ORIGINAL character: a subtle blend of a smooth designer mannequin and a gentle, friendly robot. It must stay far away from the uncanny valley and must NOT imitate or resemble any existing film, TV, game or toy robot or character. Treat it like a premium 3D brand mascot.

Character spec:
- Body: use the Xbot.glb mannequin rig (three.js examples) for posing. Matte, fully opaque materials only (no glass, no see-through parts, no visible internals, no glowing veins/circuits). Body wears a simple soft hospital gown look: pale blue-grey (#C9D6EA) matte on the torso, the rest of the body warm pearl white (#F3EEE8).
- Head: build a custom head from smooth primitives and attach it to the mixamorigHead bone (hide Xbot's own head mesh). Proportions: slightly oversized, softly rounded egg shape, smooth matte warm-pearl finish (#F3EEE8, roughness ~0.5).
- Face: friendly and simple, cartoon proportions, never realistic.
  • Eyes: two medium soft rounded ovals, deep navy (#1E2A47) glossy, each with one small white catch-light so they feel alive and kind. Calm, gentle expression. No eyelashes, no realistic eyelids.
  • Mouth: clearly sculpted, simple stylised lips in a soft coral (#E98A7E), slightly parted, so the lip-tracking overlay has an obvious target. This is essential: the app reads lips.
  • Nose: none, or a very tiny subtle bump.
  • A faint, thin panel seam running around the face outline (like a premium product's part line) is the only "robot" hint on the face.
  • Ears: small flat round discs with a thin teal (#2EE6C5) ring, matte, not glowing brightly.
  • No hair. No skin texture. No pores, no wrinkles.
- Neck: a small rounded white dressing/patch at the front of the neck (tracheostomy hint, nothing graphic, no tubes).
- Overall feeling: calm, warm, likeable, a little hopeful. Judges should feel empathy, not unease.

Before composing anything, render a character sheet (front, three-quarter and side views of the head and upper body) and CHECK it: if any view looks creepy, too human, too mechanical or resembles a known character, revise and re-render. Deliver this sheet too.

=====================================================================
2. FIX THE HERO SCENE COMPOSITION
=====================================================================
- Camera: front three-quarter view at roughly bed height, closer in. The patient must be the clear subject: head and upper body should fill about 40–50% of the left area's height. The bed should support the scene, not dominate it.
- Patient pose: lying in bed with the head section raised ~35°, face turned slightly toward the phone and visible to the viewer, arms resting naturally on top of the blanket (straight, relaxed, hands near the lap; no bent or twisted joints). Check the pose from front and side views before final render.
- Phone placement (this is important and currently wrong): the phone sits on a bedside flexible arm / tripod stand IN FRONT of the patient's face, about 60–80 cm away, at eye level, angled at the face. The SCREEN faces the patient (Lazarus uses the front camera, and the patient must see the three word choices to glance at them), so the viewer sees the phone's back/edge. A faint teal camera frustum goes from the phone's screen side to the patient's mouth and eyes.
- Keep the dotted leader line from the phone to the side-panel phone mockup.
- Keep the right-hand app panel exactly as it is (Lazarus header, Offline chip, Lips ✓ Eyes ✓, EN · हिंदी · ಕನ್ನಡ, Choose a word: pain | water | nurse with the dwell ring on "water", left · centre · right hint, "I need → water" + Speak, Learning your lips sparkline, SOS · Call nurse). ONLY replace the camera-view image at the top of the panel: render the new character from the phone's camera position, close on the face, with teal landmark dots around the sculpted lips and small dots on the eyes. Compute all dots by projecting 3D positions of the lip/eye geometry with camera.project(); they must sit exactly on the lips and eyes.

=====================================================================
3. FIX "HOW IT WORKS" CARD 1
=====================================================================
Replace the human close-up in card 1 ("Mouth a word") with the new character close-up (same camera style as the hero panel, projected lip and eye dots, "Silent" badge kept). Cards 2 and 3 stay unchanged.

=====================================================================
4. TEXT CHANGES (replace the Problem Statement with this exact text)
=====================================================================
Keep citation numbers as they are.

PROBLEM STATEMENT
A patient wakes up in the ICU. A tube in their neck keeps them alive and takes their voice. They are awake, aware and thirsty, and they cannot say a single word. An estimated 8,500 Indians a year receive a tracheostomy in intensive care [1]. Another 35,169 are diagnosed with laryngeal cancer every year [2], a disease that can cost them their voice box.

Today they point at alphabet boards, scribble when they are too weak to hold a pen, or mouth words that nurses struggle to read. Patients describe the frustration, distress and isolation of being voiceless [3]. Even people who rely on lip-reading every day catch fewer than half the words: 43.55% in one study [4].

The tools that exist each solve half the problem. SRAVI reads lips, but only from a fixed list of phrases [5]. Look to Speak lets the eyes choose, but it cannot read lips [6]. Lazarus does both, on the patient's own phone.

Writing rules still apply: confident tone, no invented numbers, no "first"/"novel"/"breakthrough", exactly one safety line at the end. Do not soften the text above.

=====================================================================
5. DOCUMENT FIXES
=====================================================================
- References: show the actual URL (or DOI link) as clickable text instead of the word "Source", so they still work when printed.
- Set "keep with next" so the "PROPOSED SOLUTION :" heading never sits alone at the bottom of a page; same for every heading and caption.
- Keep: template logos and headings, 4 pages (5 maximum), red placeholders ([Team name] and "[One sentence on what the team will build during the 12 hours.]"), the block diagram, all other text.

=====================================================================
6. VERIFY, THEN DELIVER
=====================================================================
Render every page of the PDF to images and inspect them. Check: no human face anywhere; the character looks friendly and original; the phone faces the patient at eye level; overlay dots sit exactly on the lips and eyes; no clipped text; no stranded headings; all links clickable.

Deliver:
1. Lazarus HACK-Z 2026 Abstract.docx
2. Lazarus HACK-Z 2026 Abstract.pdf
3. Updated Lazarus_Hero.jpg and Lazarus_How_It_Works.jpg (block diagram unchanged unless you had to touch it)
4. Character sheet image (front / three-quarter / side)
5. A short change log
```
