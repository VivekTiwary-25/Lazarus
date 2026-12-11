# Prompt 4 — Face Fix Prompt

Sent with GPT's revised ZIP to fix the scary face using mascot (baby-schema) proportions and an A/B/C variant comparison. After this round the visuals were finished in-house (see 05_Abstract_and_Visuals.md).

```text
You previously produced the revised Lazarus HACK-Z 2026 abstract. I'm attaching that complete project ZIP. The text, references, app panel, block diagram, cards 2 and 3 and document layout are FINAL — do not change them. Only redesign the patient character's face/head and re-render the three places it appears (hero scene, hero phone-panel camera view, "How it works" card 1), then rebuild the DOCX and PDF. Work end to end without asking me questions.

=====================================================================
WHY THE CURRENT CHARACTER FAILS (do not repeat these)
=====================================================================
- Realistic parted coral lips floating on a featureless egg (no cheeks, no nose context) look "pasted on" — this is the creepiest element.
- Flat black eyes with tiny pinprick highlights, no lids, no brows, set wide apart and high on the head = a dead doll stare.
- Huge empty forehead and chin; large gap between eyes and mouth.
- The face-outline seam looks like a removable mask.
- In the hero, the head is too close and stares sideways; arms look like stiff tubes.

=====================================================================
NEW CHARACTER SPEC — cute, calm, friendly (an original design)
=====================================================================
Goal: something a child would call cute and an adult would find comforting — a premium designer vinyl toy / friendly hospital mascot that is a soft blend of a smooth mannequin and a gentle robot. It must be an original design and must not imitate any existing film, TV, game or toy character.

Head
- Rounder: close to a sphere, very slightly wider than tall. Reduce head size so it is about 1.15–1.2x a natural head relative to the body (currently far too big).
- Colour: warm cream (#F2E8DC), matte (roughness ~0.55). Not stark white.
- REMOVE the face-outline seam entirely.
- Keep small round ear discs with a thin teal (#2EE6C5) ring as the only robot hint (plus optionally one tiny teal status dot on the temple).

Face layout (baby-schema proportions — this is the key fix)
- All features sit in the LOWER-MIDDLE of the face: the eye centres at about 55–58% of the head height from the top.
- Eyes: larger (each eye ≈ 17–19% of face width), vertical rounded ovals, spaced about one eye-width apart (closer than now).
  • Colour: deep navy (#1E2A47) with a subtle radial gradient, glossy.
  • Two catch-lights per eye: one large soft white highlight (upper-outer) and one small one (lower-inner). This is what makes eyes look alive and kind.
  • Soft upper eyelids: a cream half-moon lid covering the top ~15–20% of each eye, giving a calm, gentle, slightly sleepy-content expression (never wide-eyed).
  • Optional: tiny, short, soft curved eyebrows in a warm grey-brown, raised gently (friendly), not angry, not surprised.
- Cheeks: two soft blush ovals (#F3B3A8, low opacity, blurred edges) just below and outside the eyes.
- Mouth: SMALL and close under the eyes (gap ≈ 0.6 of eye height). A simple stylised soft shape in muted rose (#D98E86): a gentle closed smile with a slightly fuller lower lip, or a small rounded open "o"-ish shape mid-word — cartoon-simple, NOT realistic lips, no teeth, no inner-mouth detail. It must still be a clear 3D shape so the lip-tracking dots have an obvious outline to sit on.
- No nose (or a barely-there tiny bump).

Expression and gaze
- Calm, gentle, slightly smiling. Eyes look AT THE PHONE SCREEN (the patient is reading the three word choices), not at the viewer and not blankly sideways.

Body
- Keep the Xbot rig and the pale blue-grey gown, but soften it: slightly rounder, chunkier limbs with smooth tapered ends (vinyl-toy feel), cream (#F2E8DC) arms and hands, simple mitten-like hands with a hint of a thumb.
- Arms rest relaxed on the blanket with a natural slight bend at the elbows, hands near the lap.

=====================================================================
DESIGN PROCESS (required)
=====================================================================
1. Make THREE variants (A, B, C) that differ in eye size/spacing and mouth shape within the spec above. Render each as a front + three-quarter head-and-shoulders view on one comparison sheet.
2. Judge them honestly with this test: "Would a child find this cute or creepy? Does it look like a calm patient?" Pick the friendliest. If none are clearly cute, iterate before continuing.
3. Render the final character sheet (front, three-quarter, side).

=====================================================================
RE-RENDER THE THREE IMAGES
=====================================================================
- HERO: pull the camera back so the head is about 18–22% of the left area's height and the head + upper body + bed + phone arm all read clearly. Front three-quarter view at bed height. Keep the current phone position (in front of the face at eye level, screen facing the patient, ~65–70 cm away), the teal frustum and the dotted leader line. Patient's eyes look at the phone screen.
- HERO PANEL camera view and CARD 1: close-up from the phone's camera position; the face fills ~45% of the frame height, centred, gentle expression. Teal landmark dots around the new mouth outline and small dots on the eyes, computed by projecting 3D geometry with camera.project() so they sit exactly on the features.
- Keep the same lighting style but add a soft warm key light from the front-side so the face reads warm and friendly (no harsh shadows across the face).

=====================================================================
DELIVER
=====================================================================
1. Lazarus HACK-Z 2026 Abstract.docx and .pdf (same 4 pages; only the images change)
2. Updated Lazarus_Hero.jpg and Lazarus_How_It_Works.jpg
3. The A/B/C variant comparison sheet and the final character sheet
4. A short change log
Before delivering, open every rendered image and the PDF pages and confirm the face looks cute and calm, the dots sit on the features, and nothing else in the document changed.
```
