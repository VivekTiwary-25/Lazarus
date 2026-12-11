# LAZARUS — Master Engineering Plan (HACK-Z 2026)

**Project:** Lazarus: Speak Without a Sound  
**Event:** HACK-Z 2026, SIT Tumakuru (IEEE Photonics & ComSoc) — **December 12, 2026 (12 hours)**  
**Current Planning Date:** December 10, 2026  
**Team:** 4 Engineers + AI Coding Agents | Target Hardware: Android 12+ phone (Android 8+ compatible with our revised USB transport) + NVIDIA RTX 4050 (6 GB) / RTX 4060 Ti (8/16 GB) laptops  

---

## 1. Archive Audit & Source Verification (16 / 16 Files Verified)

Every file in `Lazarus Archive.zip` was extracted and verified accessible. Zero files were corrupted or unreadable:

| # | Archive File | Status | Role in This Plan |
|---|---|---|---|
| 1 | `README.md` | Verified | Project overview & 5-step evolution summary |
| 2 | `01_Timeline_and_Chain_of_Thought.md` | Verified | Chronological rationale and rejected alternatives |
| 3 | `02_Research_and_Feasibility.md` | Verified | Baseline research claims (audited & updated in Doc 02) |
| 4 | `03_Product_Evolution.md` | Verified | Confirmed dropped hardware (headset, IMU, EMG, lidar) |
| 5 | `04_Final_Product_Spec.md` | Verified | **Locked Product Vision** (modes, behaviors, demo story, pitch rules) |
| 6 | `05_Abstract_and_Visuals.md` | Verified | Submitted abstract text, UI visual contract, citations |
| 7 | `06_Decision_Log.md` | Verified | Locked product & pitching constraints + open items |
| 8 | `07_Raw_Turn_Notes.md` | Verified | Backup index cross-checked for edge details |
| 9 | `deliverables/Lazarus HACK-Z 2026 Abstract.pdf` | Verified | 4-page submitted PDF (text extracted & cross-checked) |
| 10 | `deliverables/Lazarus HACK-Z 2026 Abstract.docx` | Verified | 58-paragraph editable DOCX matching PDF |
| 11 | `deliverables/Lazarus_Hero.jpg` | Verified | Visually inspected (2600×1238): defines target UI layout & visual cues |
| 12 | `deliverables/Lazarus_How_It_Works.jpg` | Verified | Visually inspected (2600×868): defines 3-step UX & EN/HI/KN outputs |
| 13–16 | `prompts/01–04_*.md` | Verified | Historical research & visual prompts (non-binding) |

---

## 2. Executive Summary of Architectural Upgrades Over the Archive

Independent primary-source verification uncovered **five critical engineering realities** that materially change how Lazarus must be built:

1. **The LRW 500-Word Vocabulary Trap (Critical Fix):** The archive suggested picking words from the 500-word LRW list. Primary-source verification of Chung & Zisserman (2016) confirms LRW contains *only* BBC News words of **5–10 characters**—meaning essential ICU words (`I`, `need`, `pain`, `help`, `yes`, `no`, `hot`, `cold`, `bed`) **do not exist** in LRW's classifier head. **Solution:** Strip the 500-class head of `mpc001`'s ShuffleNet-V2 + MS-TCN (`snv1x_dsmstcn3x`) or `LipLearner`'s 3D-CNN, export the **512-D visual speech embedding encoder** to ONNX, and run a **personal Prototype + Exemplar kNN classifier** on-device (<0.1 ms inference, <0.1 ms online learning & undo, zero backprop on Android).
2. **`scrcpy` V4L2 Webcam Sink Does Not Work on Windows (Critical Fix):** Official `Genymobile/scrcpy` docs confirm `--v4l2-sink` is **Linux-only**, whereas team laptops run Windows 11—and `scrcpy --video-source=camera` locks the Android camera away from the Lazarus app. **Solution:** Replace `scrcpy` with **`adb reverse tcp:8765 tcp:8765`** + a lightweight binary WebSocket from the Lazarus Android app streaming pre-aligned `96×96` grayscale mouth crops (~225 KB/s raw at 25 fps). Works on Windows/Linux/macOS, works on Android 8+, and keeps CameraX + MediaPipe eye-gaze + Compose UI running natively on the phone.
3. **Already-Quantized INT8 ONNX Auto-AVSR Exists (October 2026 Breakthrough):** Instead of wrestling with PyTorch/ESPnet dependencies on hackathon day, Hugging Face repo `eschmechel/auto-avsr-lrs3-vsr-int8-onnx` (Oct 4, 2026) provides an opset-17, standard-ops-only INT8 ONNX export of Auto-AVSR (`LRS3_V_WER19.1`) outputting frame-level CTC `log_probs [T, 5049]`. Pairing this with our **Prefix-Trie Vocabulary-Constrained CTC Beam Search** (measured at **6.24 ms** in Python for 100 words) delivers Advanced Mode sentence reading, per-word confidence highlighting, and top-3 word alternatives with zero ESPnet setup pain.
4. **MediaPipe 52 Face Blendshapes Upgrade Both Gaze & Rules-Safe Lip Reading:** `face_landmarker.task` (3.76 MB FP16) outputs 478 3D landmarks (10 iris points) **plus 52 ARKit expression blendshapes** and head-pose matrices on Android in one pass. We fuse iris ratio + `eyeLookIn/Out` blendshapes + `eyeBlinkLeft/Right` blink-gating for drift-resistant gaze, AND fuse Procrustes-normalized lip contours + 18 mouth/jaw blendshapes + $\Delta$ velocities into a **128-D Articulatory Engine** (Sakoe-Chiba banded DTW measured at **13.87 ms** for 100 words × 5 templates).
5. **Dual-Engine Policy Immunity (Pretrained Allowed vs. Disallowed):** A single Kotlin `LipFeatureExtractor` interface supports both **Engine A (Pretrained Visual Encoder + Personal Prototype)** and **Engine B (Zero-Pretrained-VSR 128-D Articulatory DTW + Scratch 1D-TCN)** via a 1-line runtime toggle—ensuring zero wasted work regardless of how HACK-Z coordinators rule on pretrained weights or the 40% pre-work rule.

---

## 3. Package Map & How to Use This Plan

| Document | Audience | Purpose |
|---|---|---|
| `01_Architecture_and_Tech_Decisions.md` | All engineers & agents | Definitive system architecture, component boundaries, technology rationale |
| `02_Technical_Ground_Truth_and_Experiments.md` | Tech Lead & ML Lead | Primary-source verification, VM benchmark results, open unknowns & Day-1 tests |
| `03_ML_Pipeline_Models_and_Personalization.md` | ML Engineer (Track B & C) | Model weights, ONNX export, preprocessing parity, online learning, OOV gate, CTC beam search |
| `04_Data_Protocol_Vocabulary_and_Evaluation.md` | Entire Team | Audited 40+60 ICU vocabulary, EN/HI/KN phrases, recording protocol, Go/No-Go harness |
| `05_Interface_Contracts_and_Repo_Blueprint.md` | All AI Coding Agents | Exact monorepo layout, Kotlin interfaces, Room DB schema, WebSocket binary/JSON protocol |
| `06_Parallel_Execution_and_Hackathon_Plan.md` | Team Lead | 4-track zero-conflict parallel plan, Dec 11 prep vs. Dec 12 12-hour schedule, demo script |
| `07_Testing_Validation_and_Risk_Register.md` | QA / Integration Lead | Reproducible on-device Android validation tests, decision gates, risk register & fallbacks |
| `agents/AGENT_A–D_*.md` | AI Coding Agents | Self-contained, copy-pasteable build briefs with strict file ownership & acceptance criteria |
| `scripts/benchmark_feasibility.py` | ML Engineer | Reproducible Python benchmark script used to validate latencies & viseme collisions |
| `scripts/icu_vocab_v1.json` | Tracks B, C, D | Canonical 40 Core + 60 Extended ICU words + 8 multilingual Emergency Phrases (EN/HI/KN) |

---

## 4. Recommended Workflow for the Team (Starting Tonight, Dec 10)

1. **Read Docs 01, 04, and 06 together (20 min).** Assign each of the 4 team members to one track:
   - **Track A (Camera, MediaPipe & Eye-Gaze):** Owns `:core-vision` and `:core-gaze`
   - **Track B (Python ML, ONNX Export & Laptop Advanced Mode):** Owns `ml-python/` and `laptop-server/`
   - **Track C (On-Device VSR Inference, Online Learning & N-gram LM):** Owns `:core-vsr` and `:core-lm`
   - **Track D (Compose UI, State Machine, Offline TTS & USB Client):** Owns `:app` and `:core-usb`
2. **Resolve the 3 external open items immediately (Friday morning, Dec 11):**
   - Message HACK-Z coordinators on pretrained-model policy and 40% pre-work definition.
   - Verify exact VRAM on the 4060 Ti laptop and confirm offline Hindi/Kannada TTS voice packs on the demo Android phone.
   - Execute the **Day-1 Recording Session** (Doc 04) on 2–3 teammates (40 Core words × 5 silent reps + 1 separate test session) and run the Go/No-Go gate (Doc 07) *before* scaling to 100 words.
3. **Hand each `agents/AGENT_*.md` brief directly to your coding agent** alongside `05_Interface_Contracts_and_Repo_Blueprint.md`. Agents must never modify files outside their owned modules.
