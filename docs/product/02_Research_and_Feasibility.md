# 02 — Research and Feasibility

These are all the research findings from the Lazarus discussion. Numbers are given as each source reported them. **(est)** marks Claude's estimates, not measured figures.

---

## 1. Silent speech prior art (papers from the handoff, checked)

| Work | Real? | What it shows |
|---|---|---|
| UCLA "Speaking without vocal folds" (Nat Comms 2024) | ✅ | Custom magnetoelastic throat patch, 94.68% accuracy |
| "Wearable intelligent throat" (Cambridge, Nat Comms, Jan 2026) | ✅ | Textile strain-sensor choker, 4.2% WER, 5 stroke patients |
| Nature Sensors review, "Sensing technologies for silent speech interfaces" | ✅ | Compares sensors outside the body, on the skin and inside the body |
| SilentWear (arXiv 2603.02847) | ✅ | 14-channel EMG: 77.5% on 8 silent words, **59.3% across sessions** |
| Laryngectomy sEMG pilot (Sept 2026) | ❓ not found | Older equivalent work: 8 laryngectomy patients, 8 EMG sensors, 2,500-word vocabulary (since 2009) |
| IEEE Sensors artificial throat | ❓ not checked | |
| MyoVoice | ✅ | Clinical trial of EMG silent speech for laryngectomy patients |
| AVE Speech | ✅ | Lip video + 6-channel EMG, 100 participants |

**Takeaway:** silent speech is well established. Most systems are lab-made or expensive, so Lazarus must never say "first" or "novel".

## 2. Sensors (headset era)

| Sensor | Verdict | Why |
|---|---|---|
| EMG (BioAmp EXG Pill) | ❌ | 1 channel per board, about ₹2,249, out of stock; even research hardware with 14 channels only reaches 77.5% |
| Custom skin patches | ❌ | Have to be made in a lab |
| Contact mic | ⚠️ | Silent mouthing produces almost no vibration |
| **Jaw IMU (MPU6050 + ESP32)** | ✅ (at the time) | MuteIt: 2 IMUs, **94.8% on 100 words across 20 people**; JawSense: 9 unvoiced phonemes; cheap hobby parts |
| Lidar VL53L5CX | ⚠️ | An 8×8 grid (64 points) at 60 Hz is probably too blurry for lips; might tell jaw open from closed |

The two-IMU trick: one sensor on the jaw and one behind the ear as a reference, so normal head motion can be subtracted. MuteIt's authors say jaw motion alone isn't distinctive enough, so it should be paired with the camera. On reflection, **the jaw sensor probably can't separate p/b/m**, because those sounds differ in the throat and nose, not the jaw.

## 3. Camera-based headset and wearable prior art

- A USB camera on a 3D-printed headset, filming the face from the side.
- **SpeeChin (Cornell):** an IR camera necklace under the chin, 54 English and 44 Chinese silent commands.
- **EchoSpeech (Cornell):** sonar glasses, about 95% on up to 31 commands.
- Patents for headsets with a mouth camera on the boom arm.
- Practical issues found: a wide lens close to the mouth distorts the image, low light needs IR, and wired USB beats ESP32-CAM.

## 4. Lip reading with a camera alone

- **Training on the one user makes a big difference:** on MIRACL-VC1 phrases, 66.7% for speakers the model hadn't seen vs 79.2% speaker-specific.
- **Silent vs voiced:** lips move differently when mouthing silently. Models trained on normal speech do worse on silent mouthing. One study found errors roughly doubled (about 12% → about 23%).
- **Look-alike sounds:** p, b and m look almost identical on the lips.

## 5. Open-vocabulary ("free writing") lip reading

| Item | Finding |
|---|---|
| **Auto-AVSR** | 20.3% WER for lip reading on LRS3 (TED talks: voiced, frontal, good light). About 250M parameters. Code free; weights carry dataset (research-only) terms |
| Latency on RTX 4050 | Fits (est); about 1 s per short sentence clip (est, not measured) |
| torchaudio streaming AV-ASR | Runs locally, permissive licence, but built for audio + video; lips-only performance unknown |
| Harder test sets | Every model drops a lot; even the large ones get about half the words wrong on varied, unfamiliar video |
| Cornell wearable silent dataset | 34 hours of recordings, still **26.3% WER** on silent speech |
| **Lip-Siri (2026)** | Open sentences: 36.87% WER. **Limited to 100 command words: 92% average accuracy** |
| Speaker adaptation | Under 5 minutes of the target person's data improves accuracy a lot |
| **LipLearner (CHI 2023)** | Custom commands: 25 commands at F1 0.8947 with **1 example each**; code public |
| **"Duration" developer report (Oct 2026, via GPT report)** | Auto-AVSR on iPhone, silent mouthing, fine-tuned on about 20 min of one person's data on a laptop: **27.7% → 15.6% WER**. A developer report, not peer-reviewed; the phone build isn't public |
| **MELDER (CHI 2024)** | Silent phrases through a phone's front camera, processing on a separate computer, about 20% WER |
| Other languages | Spanish lip reading about 44.5% WER; no Indian-language lip reading |

**Takeaway:** the word box is a **dial, not a wall**. A tight box gives high accuracy on fewer words; a loose box allows any sentence with more errors.

## 6. Phone-sized models

| Model | Level | Size | Accuracy |
|---|---|---|---|
| 2025 "practical isolated-word VSR" | Word | **<1.5M params** | 92.3% (word-level) |
| ShuffleNet + temporal conv (distilled family) | Word | 28.8M | 85.5% on 500-word LRW |
| Phone word lip-reader (earlier) | Word | 6× fewer params than the state of the art at the time | 73% |
| LiteVSR, SparseVSR | Sentence | Efficient | No evidence anyone has run them on a phone |
| Google's new on-device tools | — | — | Audio only, not lip reading |

**Takeaway:** word-by-word can run fully on the phone. Natural-speed sentences need a laptop for now.

## 7. Phone + eyes prior art

- **SRAVI (Liopa):** a phone lip-reading app for critically ill patients, about 40 predefined phrases, shows the top 3 ranked phrases (ICU study, Critical Care 2023).
- **Google Look to Speak:** front-camera gaze; glance left or right (or up) to choose, then it speaks.
- Phone gaze with a short personal calibration (about 100 frames, under 30 s) can be quite accurate (Google research).
- **Gaze limit:** a phone can tell left / centre / right, but **not which word in a line** you're looking at.
- **Novelty check:** neither research report found the exact loop (lips suggest → eyes confirm → each confirmation teaches the lip model *and* next-word prediction).

## 8. USB streaming and on-phone quantisation

- **scrcpy** can stream the phone camera to a PC over USB on **Android 12+** (`--video-source=camera`, front camera selectable). It quotes 35–70 ms latency for mirroring; camera latency should be similar (est).
- Usually only one app can use the camera at a time, so the laptop should do **both lip reading and gaze** from the same feed.
- **Quantising Auto-AVSR for a phone:** possible in theory (similar size to on-phone ASR models). In practice it's a fiddly conversion through ONNX, TFLite or ExecuTorch, including the decoder, and would likely be several seconds per sentence on a mid-range phone (est), with some accuracy loss. Treat it as a side experiment only.

## 9. Hardware notes

- Laptop RTX 4050 = 6 GB VRAM. Fine-tuning the big model on 6 GB means freezing most of it and training adapters or LoRA (est). Check whether the 4060 Ti is the 8 GB or 16 GB version.
- Training runs on the teammates' GPU laptops; Vivek's RTX 2050 isn't the training machine.

## 10. Rules and licences

- HACK-Z bans "pre-built solutions" but requires 40% of the work done beforehand, which is ambiguous for pretrained models. Suggested asking the coordinators.
- Pretrained lip-reading weights mostly come from Oxford datasets (LRS/LRW), which are **non-commercial / research-only**. Vivek's call: fine for a student hackathon.
- **Rules-safe fallback:** MediaPipe mouth landmarks + DTW matching on the team's own recordings, with no pretrained weights at all.

## 11. Research reports from GPT and Neon (8 Dec)

| Topic | GPT | Neon | Decision |
|---|---|---|---|
| Phrase menu | Go | Go | Core |
| Word-by-word | Conditional go, start with 25–40 words | Go, 100–200 words | Start small, grow to about 100 once tests pass |
| Sentence mode | Laptop only; phone is an experiment | Laptop over USB; phone is a Day 3 stretch | Laptop showpiece |
| Tone | Careful, labels everything | Confident, overreaches (called its novelty claim "verified"; cites a "UX Factory" source) | GPT for claims, Neon for how to build |

**Day-one go/no-go tests (GPT thresholds):**
- Silent accuracy: 20–25 words, 2–3 people, a fresh session. **Go if the correct word is in the top 3 at least 85% of the time.**
- Gaze: 30 picks per person, plus 2 minutes of reading and blinking. **Go if at least 90% of picks are right and nothing gets picked by accident.**
- Latency: **Go if guesses appear within about 0.8 s** of finishing a word, on the real phone.

## 12. Abstract statistics (verified for the final abstract)

- **About 8,500 tracheostomies a year in Indian ICUs.** This is the DISSECT study authors' extrapolation; the study itself recorded 923 tracheostomies (Indian J Crit Care Med 2020).
- **35,169 new laryngeal cancer cases a year in India** (GLOBOCAN India fact sheet).
- **Voiceless ICU patients** describe frustration, distress and isolation (Brambilla et al., Nursing in Critical Care 2025).
- **43.55%:** how much even experienced lip-readers understand (Auer & Bernstein 2007).
- SRAVI Critical Care 2023 study; Look to Speak (Google 2020); Auto-AVSR (ICASSP 2023).
