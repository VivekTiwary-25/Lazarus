# Lazarus Pretrained Lip-Reading Model Recipe

## 1. Winner & Why

**Winner:** **`snv1x_dsmstcn3x`** from `mpc001/Lipreading_using_Temporal_Convolutional_Networks` (ShuffleNet-V2 1× + 3D Conv frontend + Depthwise-Separable Multi-Scale TCN), with the final 500-class linear head (`tcn.tcn_output`) stripped and replaced by L2 normalization.

- **Why it won:**
  1. **Downloads reliably:** Direct Google Drive download succeeded (`37.5 MB` / `35.8 MiB`, `best_prec = 0.85948`).
  2. **Compact ONNX size:** `33.87 MiB` (FP32) and **`8.89 MiB` (INT8)** — well under 100 MB, easy to bundle in Android `assets/models/`.
  3. **Exact preprocessing parity:** Matches Doc 03 §2 (`(x / 255.0 - 0.421) / 0.165`) verbatim in `mpc001/lipreading/dataloaders.py`.
  4. **Backup (`rkmtlab/LipLearner`) failed download:** Its Google Drive checkpoint (`1RK7no1QH8QFZzjVrmg64X8wuCLRfJzu3`) failed in `gdown` ("Cannot retrieve the public link of the file").

---

## 2. Model Inventory, Download URLs, Licenses & Sizes

| Role | Model | Download URL | License | File Size | Status |
|---|---|---|---|---|---|
| **Primary (Phone Core)** | `mpc001` `snv1x_dsmstcn3x` | `https://bit.ly/3ep9W06` → `https://drive.google.com/uc?id=1gUsKdcUSni1xxYEbQOXFNXtpfnRHTmk_` | **Non-commercial / individual research & private study only** (`mpc001/LICENSE`) | Checkpoint: `35.8 MiB`<br>FP32 ONNX: **`33.87 MiB`**<br>INT8 ONNX: **`8.89 MiB`** | **Verified & exported** |
| **Backup (Phone Core)** | `rkmtlab/LipLearner` | `https://drive.google.com/file/d/1RK7no1QH8QFZzjVrmg64X8wuCLRfJzu3/view?usp=share_link` | **MIT License** (code) / LRW dataset terms | N/A | **Download failed** via `gdown` |
| **Stretch (Laptop Only)** | `eschmechel/auto-avsr-lrs3-vsr-int8-onnx` | `https://huggingface.co/eschmechel/auto-avsr-lrs3-vsr-int8-onnx/resolve/main/lipread_ctc.int8.onnx`<br>`https://huggingface.co/eschmechel/auto-avsr-lrs3-vsr-int8-onnx/resolve/main/tokens.json` | **LRS3 Research Non-Commercial** (`Amanvir/LRS3_V_WER19.1`) | ONNX: **`193.94 MiB`** (`203,357,712` B)<br>`tokens.json`: `76.6 KiB` | **Verified & benchmarked** |

**Hackathon License Note:** Both `mpc001` (`snv1x_dsmstcn3x`) and `auto-avsr-lrs3-vsr-int8-onnx` carry **non-commercial research/study** terms. That is standard for academic hackathon prototypes, **provided you do not commercialize the weights** and provided HACK-Z 2026 rules allow pretrained VSR weights (otherwise flip `VsrEngineMode` to `RULES_SAFE_ARTICULATORY_ONLY` for Engine B).

---

## 3. Exact Input Tensor, Output Shape & Preprocessing (Copy This to Android)

- **ONNX Input Name:** `"video"`
- **ONNX Input Shape & Dtype:** `float32[1, 1, 29, 88, 88]` (`[batch=1, channel=1, T=29, H=88, W=88]`, fixed `T = 29`)
- **ONNX Output Name:** `"embedding"`
- **ONNX Output Shape & Dtype:** `float32[1, 768]` — **768-D L2-normalized embedding** (`||emb||_2 == 1.0`).
  - **Important Doc Correction:** Doc 03 & Doc 05 assumed `512-D` (`embedding512`). The actual `snv1x_dsmstcn3x` pre-classifier layer (`tcn.tcn_output`) has **768** input channels, so Android's `VsrContracts.kt` / `UserExemplarEntity` should store **768 floats** (`3072` bytes).

### Exact Preprocessing Formula (Verified in `mpc001/lipreading/dataloaders.py`)
1. Take the aligned, un-mirrored `96×96` RGB mouth crop (bilinear warp from MediaPipe landmarks).
2. Convert to BT.601 grayscale uint8 `[0, 255]`: `Y = 0.299*R + 0.587*G + 0.114*B`.
3. Center-crop `88×88` (`rows 4..91`, `cols 4..91`).
4. Resample the captured clip (`12 <= N <= 45` frames) to exact `T = 29` frames (`idx = round(i * (N - 1) / 28.0)` for `i in 0..28`).
5. Normalize each pixel to `Float32`:
   ```kotlin
   val normalized = (grayU8 / 255.0f - 0.421f) / 0.165f
   ```
6. Pack in row-major `[1, 1, 29, 88, 88]` order (`frame` outer loop, then `y`, then `x`).

---

## 4. Parity Results (`verify_parity.py`, 20 Clips, `[1, 1, 29, 88, 88]`)

| Comparison | Max Abs Diff | Min Cosine Sim | Mean Cosine Sim | Target (`< 0.02`, `>= 0.995`) |
|---|---:|---:|---:|---|
| PyTorch FP32 vs ONNX FP32 | `1.19e-07` | `1.000000` | `1.000000` | **PASS** |
| PyTorch FP32 vs ONNX INT8 | `0.018813` | `0.995332` | `0.996436` | **PASS** |

---

## 5. CPU Latency Benchmarks (`benchmark_latency.py`, VM Xeon 8481C 2 vCPU)

| Model | File Size | Threads | Mean (ms) | Median (ms) | P95 (ms) |
|---|---:|---:|---:|---:|---:|
| `vsr_encoder_fp32.onnx` (T=29) | 33.87 MiB | 1 | **46.50** | 46.33 | 48.56 |
| `vsr_encoder_fp32.onnx` (T=29) | 33.87 MiB | 4 | **72.20** | 72.07 | 91.04 |
| `vsr_encoder_int8.onnx` (T=29) | 8.89 MiB | 1 | **87.79** | 87.13 | 93.26 |
| `vsr_encoder_int8.onnx` (T=29) | 8.89 MiB | 4 | **172.18** | 169.04 | 191.68 |
| `lipread_ctc.int8.onnx` (Auto-AVSR, T=29) | 193.94 MiB | 2 | **137.3** | — | — |
| `lipread_ctc.int8.onnx` (Auto-AVSR, T=75, 3s) | 193.94 MiB | 2 | **327.0** | — | — |

*Note on `threads=4` & INT8:* This VM only has 2 vCPUs, so `threads=4` adds thread-pool contention. On x86 CPU, dynamic INT8 `ConvInteger` is ~1.9× slower than FP32; on Snapdragon 695 (ARM64), benchmark **both** `vsr_encoder_fp32.onnx` (33.87 MiB) and `vsr_encoder_int8.onnx` (8.89 MiB) on-device and keep whichever is faster.

---

## 6. Word-Separation Results

**Not tested on real human speech clips.** Neither `mpc001` nor `rkmtlab/LipLearner` ships sample lip-reading video clips, and random-noise inputs cannot measure real word separation. Real Top-1 / Top-3 separation must be measured on Day 1 using your team's recorded silent-speech clips (`eval_suite.py`).

---

## 7. What Failed Along the Way & Why

1. **`rkmtlab/LipLearner` Google Drive download failed:** `gdown` returned `Cannot retrieve the public link of the file`.
2. **Dynamic `T` ONNX export failed at runtime (`T != 29`):** Exporting `snv1x_dsmstcn3x` with `dynamic_axes={"video": {2: "num_frames"}}` succeeded during `torch.onnx.export`, but failed in ONNX Runtime for `T=19` with `Reshape` shape mismatch (`Input shape:{19,116,11,11}, requested shape:{29,2,58,11,11}`). Root cause: `mpc001`'s `ShuffleNetV2.channel_shuffle` captures `batchsize` (`T`) as a Python constant during tracing. **Fix:** exported with **fixed `T = 29`**, matching Doc 03 §2's temporal resampling contract.
3. **Auto-AVSR filename mismatch in Doc 03:** Doc 03 listed `model.onnx` and `tokens.txt` (both HTTP 404). The actual files in `eschmechel/auto-avsr-lrs3-vsr-int8-onnx` are `lipread_ctc.int8.onnx` and `tokens.json` (both HTTP 200).
4. **Embedding dimension mismatch in Doc 03/05:** Docs assumed `512-D`; actual `snv1x_dsmstcn3x` embedding before `tcn_output` is **`768-D`**.

---

## 8. What Still Needs Testing on the Real Phone (Realme 9 Pro+ / Snapdragon 695)

1. **On-device ONNX latency (`vsr_encoder_fp32.onnx` vs `vsr_encoder_int8.onnx`)** with 4-thread XNNPACK vs NNAPI.
2. **Real silent-speech Top-3 accuracy & OOV rejection** on the Day-1 40-word recording session.
3. **End-to-end preprocessing parity** (`verify_parity.py`) between Track A's Android Kotlin `96×96` affine mouth cropper and Python OpenCV on the same 10 frames.
