# Lazarus — Full Discussion Archive

**Project:** Lazarus — a silent speech app
**Event:** HACK-Z 2026, SIT Tumakuru (IEEE Photonics & ComSoc). 12-hour event on 12 Dec 2026, abstract due 8 Dec 2026. Theme: "Vision to Innovation".
**Team:** Vivek Tiwary (NIE Mysuru, 2nd-year CSE) and team. Training laptops: RTX 4050 (6 GB) and possibly a 4060 Ti.
**Discussion dates:** 7–8 Dec 2026

This archive covers everything discussed about Lazarus in one thread: every version of the idea, Vivek's thinking at each step, the reality checks, the research numbers, the abstract and its visuals, and every prompt that was written.

## Files

| File | What's in it |
|---|---|
| `01_Timeline_and_Chain_of_Thought.md` | The whole discussion in order, turn by turn: what Vivek proposed, how it was checked, and what was decided |
| `02_Research_and_Feasibility.md` | Every research finding: papers, prior art, sensors, lip-reading models, accuracy numbers, latency, licences |
| `03_Product_Evolution.md` | Each version of Lazarus side by side: what changed, what was dropped and why |
| `04_Final_Product_Spec.md` | The locked product: modes, demo story, build plan, time estimates, day-one tests, risks, pitch rules |
| `05_Abstract_and_Visuals.md` | How the abstract was written, the three ChatGPT rounds, every face iteration, and the final abstract text |
| `06_Decision_Log.md` | Every decision in one table, plus open items |
| `07_Raw_Turn_Notes.md` | Compact turn-by-turn notes of the whole thread (backup index) |
| `prompts/` | The three full ChatGPT Work-mode prompts (plus the research prompt), word for word |
| `deliverables/` | The final abstract (PDF and Word) and the two final illustrations |

## Lazarus in one paragraph (final, locked version)

Lazarus is an offline Android app for people who can move their lips but can't make a sound, such as ICU patients with a tracheostomy, people whose voice box was removed, and some stroke patients. The user silently mouths a word at the phone's front camera. The app shows its **top 3 guesses**, and the user picks one **with a glance**: look past the left edge, look past the right edge, or hold the centre (the Look to Speak approach), with tap as a backup. **Every pick trains a personal lip model and improves next-word prediction.** It speaks the sentence offline in English, Hindi, Kannada and more, and it says **"not sure, try again"** instead of guessing. It has an emergency phrase menu and a word mode built from a box of about 100 words. **Advanced mode (stretch):** a USB-connected laptop runs Auto-AVSR on whole sentences, and the user fixes only the uncertain words. **Future scope:** fully on-phone sentence mode and open dictation for everyone.

**The pitch in one line:** lips suggest, eyes confirm, the phone learns.

## How it got there, in five steps

1. **GPT handoff:** a camera plus a wearable sensor (EMG, contact mic or IMU) reading 5–20 phrases.
2. **Headset version (Vivek's idea):** a call-centre-style boom headset with a camera instead of a mic, plus a jaw IMU (MPU6050 + ESP32), running on a laptop.
3. **Phone as processor:** the headset sends to a phone instead of a laptop.
4. **Phone + eyes (Vivek's pivot):** no hardware at all. The phone's front camera reads the lips, eye gaze picks from 3 guesses, and every pick teaches the model.
5. **Dream, walked back to reality:** natural-speed sentences were tested against the research, which led to a word box, per-person tuning, a laptop over USB for the heavy model, and the final locked product.
