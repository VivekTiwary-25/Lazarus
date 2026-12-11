# 06 — Decision Log

| # | Decision | Who | Reason |
|---|---|---|---|
| 1 | The discussion here overrides the GPT handoff; keep this thread on Lazarus only; ignore GPT's scores | Vivek | Handoff unverified; avoid contaminating the thread |
| 2 | Scope is about a week of prep plus a 12-hour event, not all-out like SIH | Vivek | Time |
| 3 | Rule out EMG, custom patches and contact mic; pick the jaw IMU | Claude | Evidence and availability |
| 4 | Headset with a boom-arm camera becomes the default pitch | Vivek | His idea; framing and demo value |
| 5 | Don't volunteer that it's assembled from existing work; never say "first"/"novel" | Vivek + Claude | Normal pitching; avoid getting caught on one word |
| 6 | Laptop processing; later, the phone as main device with the laptop as backup | Vivek | Portability; team has built apps with agents (iTantra, CPR Coach) |
| 7 | Training on teammates' RTX 4050 / 4060 Ti laptops | Vivek | Hardware |
| 8 | Prototype framing with easy pre-chosen phrases; know accuracy on random sentences beforehand | Vivek | Honesty and control |
| 9 | Build in "not sure" rejection instead of guessing | Claude | A closed-set model can't output untrained sentences |
| 10 | Output in multiple languages (phrases pre-translated, offline TTS) | Vivek | India context |
| 11 | **Pivot: phone + eyes, no headset** | Vivek (idea), Claude (endorsed over headset) | No hardware, clearer story, real user, new loop |
| 12 | Gaze can't pick a specific word, so the system steps through uncertain words | Claude | Phone gaze resolves only left / centre / right |
| 13 | Use Look to Speak edge glances + calibration + hold-to-confirm + tap backup | From research reports | Reliability |
| 14 | Start the word box at 25–40 words and grow towards 100 | GPT report, Claude agreed | Recording load (100 words ≈ 25 min/person) and accuracy |
| 15 | Keep a rules-safe fallback (landmarks + DTW, no pretrained weights) | GPT report | Possible "pre-built" rule |
| 16 | Licences of pretrained weights acceptable for a student hackathon | Vivek | — |
| 17 | **Default baseline = word mode, ~100-word box, tuned to the user's face** | Vivek | — |
| 18 | Stretch = open dictation + eye-fix + double-blink to send; later "put off, kinda" | Vivek | Normal users would type; accuracy and speed bar too high |
| 19 | Abstract describes what the product **is**; dream as one line of future scope | Claude, accepted | Judges compare prototype with abstract at 2:30 PM |
| 20 | ChatGPT Work mode builds the abstract and visuals from a detailed prompt | Vivek | Save tokens |
| 21 | No human face; Sonny declined; original mannequin + friendly robot mix | Vivek (choice), Claude (declined Sonny) | Uncanny human face; copyright |
| 22 | Finish visuals in-house instead of more GPT rounds | Vivek | Diminishing returns |
| 23 | No dots on the face features; simple smiley face (dot eyes, line mouth) | Vivek | Creepy otherwise |
| 24 | Face box + 9 dots on neutral spots to show face recognition | Vivek | Visual cue without creepiness |

## Open items when the discussion ended
- [ ] Fill in the team name, member table and the "what we'll build in 12 hours" line; export the PDF; submit (8 Dec).
- [ ] Message the HACK-Z coordinators: are pretrained models allowed, and what counts as the 40% pre-work?
- [ ] Confirm the demo phone is Android 12+ (needed for USB camera streaming).
- [ ] Check VRAM on each laptop (4060 Ti: 8 or 16 GB?).
- [ ] First recording session → real accuracy, gaze reliability and latency against the day-one go/no-go thresholds.
