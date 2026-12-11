# Prompt 1 — Research Prompt (ChatGPT Work mode)

Written 8 Dec 2026 to research on-phone lip-reading models, personalisation, silent vs voiced speech, phone eye-gaze and prior art. GPT and Neon both ran it; their verdict is summarised in 02_Research_and_Feasibility.md section 11.

```text
I'm a CSE undergrad on a 4-person team preparing for a 12-hour hackathon (HACK-Z 2026, SIT Tumakuru, India, 12 Dec 2026). I need a dedicated research run to find out whether we can do LIP-READING ON AN ANDROID PHONE, and which models we should use. Please research thoroughly, verify everything against primary sources, and deliver a report plus a comparison spreadsheet.

## Our product (context)
"Lazarus": a phone app for people who can move their lips but can't make sound (e.g. ICU patients with a tracheostomy). The user silently mouths words to their phone's FRONT camera. The app reads their lips, shows the top 3 guesses on screen, and the user picks the right one by looking at it (eye-gaze selection, left/middle/right). Each confirmed pick (1) improves next-word predictions and (2) becomes a new training example, so the model adapts to that user's lips over time. Finished sentences are spoken aloud by on-device TTS, optionally in up to 10 languages.

We plan three modes:
1. Phrase menu: recognise ~10–40 fixed phrases (simple classifier).
2. Word-by-word: user mouths one word at a time from a "word box" of ~100–200 words; app shows top 3; eye picks.
3. Sentence mode (stretch): user mouths a whole sentence at normal speed, limited to the word box; app highlights uncertain words; eye picks fixes.

## Our constraints
- Build time: about 4 days before the event, plus the 12-hour event itself. Our team builds software with AI coding agents; we have shipped Android apps with on-device ML before.
- Hardware: Android phones (exact models TBD; assume mid-range, Android 12+). Training laptops: RTX 4050 and RTX 4060 Ti (6–8 GB VRAM). Fallback: phone streams its camera over USB to a laptop (e.g. scrcpy) and the laptop runs the model.
- Hackathon rules ban "pre-built solutions" but require 40% of the work done beforehand. Pretrained models may or may not be allowed, so licence and how much we'd need to build ourselves both matter.
- Users mouth SILENTLY. Models trained on normal (voiced) speech may degrade on silent mouthing; please look for evidence on this.
- English first. Indian-language lip-reading is a bonus, not required.

## Research questions
1. ON-PHONE LIP-READING MODELS: Find every model that could realistically run on an Android phone for (a) isolated words, (b) short phrases, (c) continuous sentences. Prioritise recent work (2024–2026) but include strong older ones. Known leads to check and go beyond: "Designing Practical Models for Isolated Word Visual Speech Recognition" (2025, <1.5M params), ShuffleNet + MS-TCN distilled models, MobiVSR, "Lightweight Operations for Visual Speech Recognition" (2025), LiteVSR (ICASSP 2024), SparseVSR (2023), LipLearner (CHI 2023, few-shot commands, iOS app), Auto-AVSR (~250M params, laptop-class).
2. For each model: task level (word/phrase/sentence), parameter count, accuracy and which dataset, whether weights are public, licence (code AND weights), whether anyone has run it on a phone (TFLite/LiteRT, ONNX Runtime Mobile, ExecuTorch, NCNN, CoreML) and reported latency, and whether it can be fine-tuned on a few minutes of one person's data.
3. SENTENCE-LEVEL ON PHONE: Is there ANY evidence of continuous-sentence lip-reading running on a phone? If not, what's the most realistic route (quantising Auto-AVSR to INT8, distillation, a smaller conformer, restricting decoding to a ~200-word vocabulary)? Estimate effort and phone latency, and label estimates clearly as estimates.
4. PERSONALISATION: Best evidence on adapting a lip-reader to one person with 1–10 minutes of data (e.g. prompt tuning for speaker-adaptive VSR, "Personalized Lip Reading" 2024). How much does it help, and is it doable on-phone or laptop-only?
5. SILENT vs VOICED: Evidence on accuracy loss when models trained on voiced speech are used on silent mouthing, and any datasets of silent mouthing we could use.
6. EYE-GAZE ON PHONE: Best way to do left/middle/right gaze selection with an Android front camera (e.g. MediaPipe Face Landmarker iris landmarks, Google's Look to Speak approach). Expected reliability, calibration needed, lighting/mounting requirements. Can the same camera feed do lip-reading AND gaze at the same time?
7. PRIOR ART CHECK: Has anyone combined phone lip-reading with eye-gaze confirmation and per-user learning from confirmations? Check SRAVI (Liopa), Look to Speak, LipLearner and anything newer. Tell me precisely what overlaps with our idea and what doesn't.

## Rules for your research
- Use primary sources: papers (arXiv, conference proceedings), official GitHub repos, model cards, official docs.
- Do not invent numbers, models, links or results. If something isn't reported, write "not reported".
- Clearly label every item as: verified fact / reported by authors / your estimate.
- Note dataset conditions behind each accuracy number (e.g. "LRW, voiced, frontal").

## Deliverables
1. A SPREADSHEET with one row per model: name, year, task level, params, accuracy + dataset, weights public (Y/N + link), licence (code/weights), phone deployment evidence (runtime + device + latency, or "none found"), fine-tunable on small personal data (Y/N/unknown), notes, source links.
2. A REPORT (plain, simple English; I'm a 2nd-year student, so define jargon briefly) with:
   - A one-paragraph bottom line: what can run on a phone TODAY for each mode (menu / word-by-word / sentence).
   - Recommended model per mode, with reasons.
   - The realistic path for sentence mode (phone vs laptop fallback), with effort and risk.
   - Eye-gaze recommendation.
   - Prior-art overlap summary.
   - Top 5 risks and how to test each one quickly.
   - Go/no-go: is word-by-word mode on the phone achievable in ~4 days with AI coding agents? Explain why.
```
