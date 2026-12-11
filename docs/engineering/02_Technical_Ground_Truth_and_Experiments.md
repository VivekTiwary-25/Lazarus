# 02 — Technical Ground Truth & Feasibility Experiments

This document separates **verified primary-source facts**, **VM-measured benchmarks**, and **unverified target-hardware unknowns** that must be resolved on Day 1 (Dec 11).

---

## 1. Primary-Source Verification Matrix (Challenging Archive Claims)

| Component / Model | Archive Claim | Primary-Source Ground Truth | Source |
|---|---|---|---|
| **LRW 500-Word Lexicon** | "Pick from the model's 500-word LRW list where possible" | **FALSE for ICU vocabulary.** Chung & Zisserman (2016) constructed LRW from the 500 most frequent BBC News words of **5–10 characters** (`1.16s` / `29 frames` @ 25fps). Short ICU words (`I`, `need`, `pain`, `help`, `yes`, `no`, `hot`, `cold`) are **not in LRW**. Must use LRW models as **embedding extractors**, not direct 500-class classifiers. | [Lip Reading in the Wild (PDF)](https://www.researchgate.net/publication/314520875_Lip_Reading_in_the_Wild) |
| **`mpc001` ShuffleNet-V2 + MS-TCN (`snv1x_dsmstcn3x`)** | "ShuffleNet-V2 + temporal conv, 28.8M params, 85.5% on LRW" | **Verified weights public.** `mpc001/Lipreading_using_Temporal_Convolutional_Networks` hosts public Google Drive / BaiduDrive weights: `snv1x_dsmstcn3x` (**85.3%** LRW, legacy 96×96 preprocessing) and `resnet18_dctcn_video` (**89.6%** LRW, 92.1% w/ word boundaries). Code & weights are **non-commercial / benchmarking only**. Preprocessing: face align to mean face → `96×96` grayscale mouth ROI → center-crop `88×88` → normalize `(x/255 - 0.421)/0.165`. | [mpc001/Lipreading_using_Temporal_Convolutional_Networks](https://github.com/mpc001/Lipreading_using_Temporal_Convolutional_Networks) |
| **`rkmtlab/LipLearner` (CHI 2023)** | "25 commands at F1 0.8947 with 1 example each; code public" | **Verified code & weights public.** GitHub `rkmtlab/LipLearner` provides PyTorch contrastive pretraining (3D CNN on LRW, `128×128` grayscale ROI), **public Google Drive pretrained weights**, and an iOS on-device few-shot silent-speech app. Strong secondary candidate for Engine A embedding backbone. | [rkmtlab/LipLearner](https://github.com/rkmtlab/LipLearner) |
| **Panagos et al. (Aug 2025) `<1.5M params`** | "2025 practical isolated-word VSR, <1.5M params, 92.3%" | **Paper verified (`arXiv:2508.17894`, Aug 25, 2025); public weights NOT verified.** Authors wrote *"Code and trained models will be made publicly available"*, using MobileNetV4-S + 3D conv `(3,5,5)` + Star-V 1D-TCN blocks, but no verified public checkpoint download URL was found. **Verdict: Do NOT depend on it for Dec 12.** | [arXiv:2508.17894](https://arxiv.org/pdf/2508.17894) |
| **Auto-AVSR (`LRS3_V_WER19.1`) + INT8 ONNX** | "~250M params, PyTorch/ESPnet on laptop; ONNX quantization is a fiddly side experiment" | **Major upgrade verified (Oct 4, 2026).** `eschmechel/auto-avsr-lrs3-vsr-int8-onnx` on Hugging Face provides a verified **opset-17, standard-ops-only INT8 ONNX export** (`dyn-pw8-rn16`: per-channel `MatMulInteger` for 134 MatMuls, FP16 ResNet/3D convs, position table trimmed to 999 frames). Input `[1, 1, T, 88, 88]` float32 `(x/255 - 0.421)/0.165`, output `log_probs [T, 5049]` CTC tokens. Weights derive from `Amanvir/LRS3_V_WER19.1` (non-commercial LRS3 terms). | [eschmechel/auto-avsr-lrs3-vsr-int8-onnx](https://huggingface.co/eschmechel/auto-avsr-lrs3-vsr-int8-onnx/commit/e471b0324216cb259278e12a41b2cc6ec729b4ba) |
| **`amanvirparhar/chaplin`** | Not in archive | **Verified real-time Auto-AVSR reference.** Open-source local silent-speech tool using `LRS3_V_WER19.1` + MediaPipe detector (`detector=mediapipe`) + `setup.sh` auto-downloading weights from Hugging Face. Provides a battle-tested MediaPipe → Auto-AVSR crop reference for Track B. | [amanvirparhar/chaplin](https://github.com/amanvirparhar/chaplin) |
| **MediaPipe Face Landmarker (Android)** | "One camera feed gives mouth crop and iris position" | **Verified & upgraded.** `com.google.mediapipe:tasks-vision:latest.release` + `face_landmarker.task` (**3.76 MB FP16**) bundles BlazeFace + 478 3D FaceMesh V2 (10 iris points) + **52 ARKit expression blendshapes** + `facialTransformationMatrixes`. | [Google AI Edge Face Landmarker](https://developers.google.com/edge/mediapipe/solutions/vision/face_landmarker) / [Hugging Face Card](https://huggingface.co/litert-community/MediaPipe-FaceLandmarker) |
| **ONNX Runtime Android** | "ONNX Runtime / LiteRT" | **Verified Maven Central artifact:** `com.microsoft.onnxruntime:onnxruntime-android:1.26.0` (MIT license, released May 2026), supports all standard ONNX ops + NNAPI/XNNPACK. | [Maven Central: onnxruntime-android](https://mvnrepository.com/artifact/com.microsoft.onnxruntime/onnxruntime-android) |
| **`scrcpy` USB Camera Streaming** | "Stream phone front camera to laptop via scrcpy on Android 12+" | **Critical OS blocker verified.** `Genymobile/scrcpy` README explicitly states: **`mirroring as a webcam (V4L2) (Linux-only)`**. Fails on Windows 11 laptops and blocks the Android app from using CameraX simultaneously. **Replaced with `adb reverse` + WebSocket.** | [Genymobile/scrcpy](https://github.com/genymobile/scrcpy) |

---

## 2. Silent Speech vs. Voiced Benchmark Reality Check

Never equate published LRW (85–92%) or LRS3 (19.1–20.3% WER) accuracy with expected silent-mouthing accuracy:

- **Voiced-to-Silent Degradation:** Silent mouthing reduces jaw excursion and omits glottal/voicing co-articulation cues. Archive literature notes error rates roughly double (e.g., ~12% → ~23%) when voiced-trained models are applied directly to silent speech.
- **Homophene / Viseme Collisions:** Phonemes sharing visual articulation (`p/b/m`, `t/d/n/l/s/z`, `f/v`, `k/g/h`) are visually indistinguishable without acoustic voicing. Our programmatic audit (Section 3, Exp 6) confirmed **5 viseme-colliding pairs even in a 40-word ICU core** and **13 collision groups in 100 words**.
- **Why Lazarus's Architecture Beats Raw Lip-Reading Accuracy:**
  1. **Closed-set personal prototypes** adapt directly to the *user's silent mouthing style* (closing the voiced→silent domain gap from 5 shots + continuous confirmed picks).
  2. **Top-3 + Eye-Gaze Confirmation** turns a Top-1 accuracy problem into a **Top-3 recall problem** (typically +12–20 percentage points higher than Top-1).
  3. **N-gram Next-Word Fusion** breaks viseme ties using sentence context (`I` → `need`/`want` over `less`/`wait`).

---

## 3. VM Feasibility Benchmarks (Measured, Not Estimated)

All 6 benchmarks below were executed in the sandbox VM (Python 3.11.2, NumPy 2.1.3, OpenCV 4.11.0, SciPy 1.15.2) via `scripts/benchmark_feasibility.py`. These measure **algorithmic latency, memory, and collision structure**—NOT real silent-speech recognition accuracy (which requires real human recordings on Day 1).

| Exp # | Experiment | Measured Result (VM CPU) | Engineering Implication |
|---|---|---|---|
| **1** | **Sakoe-Chiba Banded DTW** (`T=30` frames, `128-D` articulatory features, `radius=5`) | 40 words × 5 templates (200): **35.33 ms** full / **13.70 ms** coarse-to-fine top-15.<br>100 words × 5 templates (500): **84.33 ms** full / **13.87 ms** coarse-to-fine top-15. | Rules-safe Engine B easily meets the `<800 ms` latency budget even at 100 words (Kotlin ART JVM loops will run even faster than CPython). |
| **2** | **Personal Few-Shot Prototype + Exemplar kNN** (`512-D`, 100 classes × 5 shots) | Prototype build: **1.39 ms**.<br>Inference per word: **0.052 ms**.<br>Online 1-shot update: **0.048 ms**.<br>RAM footprint: **1,200 KB (1.2 MB)**. | Instant on-device learning & undo with zero backprop and negligible RAM/CPU overhead. |
| **3** | **Prefix-Trie Vocabulary-Constrained CTC Beam Search** (`T=75` frames = 3s sentence, `V=5049` SPM, 100-word vocab, `beam=12`) | **6.24 ms** total decode time in pure Python. | Adding 100-word lexicon constraint to Auto-AVSR INT8 ONNX adds <10 ms overhead on the laptop. |
| **4** | **Mouth ROI Affine Warp + Normalization** (`640×480` RGB → `96×96` → `88×88` float32) | **0.071 ms / frame**.<br>USB raw `96×96` uint8 bandwidth @ 25fps: **225.0 KB/s**. | Preprocessing overhead is negligible; raw USB mouth-crop streaming uses <1% of USB 2.0 bandwidth. |
| **5** | **Gaze Dwell State Machine Simulation** (2 min @ 30fps, 34 natural blinks, 20 brief 250 ms accidental edge glances) | **0 false-positive edge picks** at **733 ms** dwell threshold with blink-gate pause + asymmetric decay (`+1` / `-2`). | Confirms dwell + hysteresis + blink-gating mathematically eliminates Midas-touch triggers from natural blinking and reading saccades. |
| **6** | **100-Word ICU Vocabulary Viseme-Collision Audit** | 40-word Core: **35 unique viseme signatures** (5 colliding pairs: `need/less`, `want/wait`, `call/head`, `no/now`, `hot/cold`).<br>100-word Full: **81 unique visemes** (13 collision groups). | Explicitly flags exact pairs that must be disambiguated by Top-3 cards + N-gram LM and stress-tested in Day-1 evaluation. |

---

## 4. Explicit Uncertainties & Day-1 Resolution Experiments (Dec 11)

The following items **cannot** be verified in a headless VM without the physical Android device, webcam/phone camera, and GPU laptop. They are mandatory **Day-1 Go/No-Go experiments**:

| Unknown | Why Unverified in VM | Day-1 Validation Experiment (Dec 11) | Go / Pivot Threshold |
|---|---|---|---|
| **U1. Real Silent-Speech Top-3 Accuracy (Engine A vs. Engine B)** | No human silent-mouthing video data in VM. | Record 2–3 teammates on 40 Core words (5 train reps + 2 separate-session test reps per person). Evaluate Engine A (`snv1x_dsmstcn3x` 512-D embeddings), Engine B (`128-D` Articulatory DTW), and `A+B` late fusion. | **Go:** Top-3 ≥ 85% on fresh session.<br>**Pivot (<85%):** Trim word box to top 25 most distinct words; rely on `A+B` fusion. |
| **U2. On-Phone ONNX Latency (`snv1x_dsmstcn3x` FP16/INT8)** | VM lacks target Android ARM64 SoC / NNAPI. | Push exported ONNX encoder to demo Android phone; time 20 runs of `[1, 1, 29, 88, 88]` on CPU (4 threads XNNPACK) vs. NNAPI. | **Go:** ≤ 450 ms inference (leaving 350 ms for VAD/UI inside 800 ms budget).<br>**Pivot (>600 ms):** Switch default to Engine B (128-D DTW + scratch 1D-TCN) or quantize to INT8. |
| **U3. Real-World Eye-Gaze Reliability on Demo Phone** | Real camera lighting, glasses glare, and bedside angles cannot be simulated. | Run 30 randomized L/C/R picks per teammate + 2 min natural reading/blinking on phone stand at 60–70 cm. | **Go:** ≥ 90% pick accuracy, **0 accidental picks**.<br>**Pivot:** Increase dwell to 900 ms, widen edge threshold, highlight Tap backup. |
| **U4. Auto-AVSR INT8 ONNX Latency & Silent WER on Laptop** | Requires downloading Hugging Face weights onto RTX 4050/4060 Ti laptop. | Download `eschmechel/auto-avsr-lrs3-vsr-int8-onnx`; run 10 silent 4-word ICU sentences from `adb reverse` stream with 100-word CTC Prefix-Trie decoder. | **Go:** ≤ 1.5 s per sentence & ≥ 75% word accuracy (so only 0–1 word needs gaze fix).<br>**Pivot:** Keep Advanced Mode clearly framed as experimental showpiece or use isolated-word segmentation. |
| **U5. HACK-Z Pretrained-Model & 40% Pre-Work Ruling** | Coordinator reply pending. | Confirm via WhatsApp/email with SIT Tumakuru coordinators on Dec 11 morning. | **Allowed:** Ship Engine A + Engine B fusion.<br>**Disallowed:** Toggle `ENGINE_MODE = RULES_SAFE_ARTICULATORY` (Engine B only—zero pretrained VSR weights). |
| **U6. Offline Hindi & Kannada Android TTS Voices** | Depends on installed Google Speech Services voice packs on the specific demo phone. | Test `TextToSpeech` in Airplane Mode for `en-IN`, `hi-IN`, `kn-IN` on demo phone. | **Go:** All 3 voices speak in Airplane Mode.<br>**Fix:** Pre-download `hi-IN` & `kn-IN` offline voice data in Android Settings → Speech Recognition & Synthesis on Dec 11. |
