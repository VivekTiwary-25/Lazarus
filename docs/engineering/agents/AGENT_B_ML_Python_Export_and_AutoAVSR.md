# AGENT BRIEF — TRACK B: Python ML Export, Parity Verification, Evaluation & Laptop Auto-AVSR Server

**Owned Directories (EDIT ONLY THESE):** `ml-python/`, `laptop-server/`  
**Read-Only Reference:** `02_Technical_Ground_Truth_and_Experiments.md`, `03_ML_Pipeline_Models_and_Personalization.md`, `04_Data_Protocol_Vocabulary_and_Evaluation.md`, `05_Interface_Contracts_and_Repo_Blueprint.md`

## 1. Mission
Deliver all offline Python ML tooling and the USB-connected Advanced Mode laptop server:
1. Acquire `mpc001`'s `snv1x_dsmstcn3x` (primary) and/or `rkmtlab/LipLearner` 3D-CNN (backup), strip the 500-class LRW head, export a **512-D L2-normalized embedding encoder** to opset-17 INT8 ONNX (`vsr_encoder_int8.onnx`), and verify FP32-vs-INT8 cosine similarity ≥ 0.995.
2. Build `verify_parity.py` to guarantee exact `< 0.02` pixel/tensor parity with Track A's Android mouth cropper.
3. Build `eval_suite.py` to compute Day-1 Go/No-Go metrics (Top-1, Top-3, OOV Rejection Rate, confusion matrix on viseme pairs) on team recordings, and calibrate $\tau_{\text{sim}}$ / $\tau_{\text{top3}}$.
4. Build optional Tier B2 rules-safe scratch `1D-DS-TCN` trainer (`train_scratch_1dtcn.py`, <200K params, zero external pretrained VSR weights) in case HACK-Z bans pretrained VSR models.
5. Build `laptop-server/` (FastAPI + Uvicorn on `ws://127.0.0.1:8765/vsr` via `adb reverse`) running `eschmechel/auto-avsr-lrs3-vsr-int8-onnx` + **Prefix-Trie Vocabulary-Constrained CTC Beam Search** with per-word confidence & top-3 alternatives.

## 2. Exact Implementation Requirements

### `ml-python/export_snv1x_onnx.py`
- Load `snv1x_dsmstcn3x` from `mpc001/Lipreading_using_Temporal_Convolutional_Networks`.
- Wrap in `nn.Module` that takes `x: FloatTensor[1, 1, 29, 88, 88]`, runs 3D Conv → ShuffleNet-V2 → MS-TCN → temporal mean pool, **omits the final 500-class FC layer**, and applies `F.normalize(emb, p=2, dim=-1)`.
- Export with `torch.onnx.export(..., opset_version=17, input_names=["video"], output_names=["embedding"])`.
- Run `onnxruntime.quantization.quantize_dynamic(..., weight_type=QuantType.QUInt8)` → `vsr_encoder_int8.onnx`.
- Assert `cosine_similarity(fp32_out, int8_out) >= 0.995` on 20 clips and print model file size + CPU latency.

### `ml-python/verify_parity.py`
- Implement the exact 3-point similarity affine warp from Doc 03 §2 (MediaPipe Python `FaceLandmarker` → `96×96` BT.601 grayscale → center-crop `88×88` → `(x / 255.0 - 0.421) / 0.165`).
- Compare saved `.npy` / `.bin` tensors exported from Track A's Android app on the same 10 frames; fail with clear diff diagnostics if `max_abs_diff >= 0.02`.

### `ml-python/eval_suite.py`
- Ingest recorded clips exported from the Android Data Recorder screen (train split vs. fresh-session test split + OOV split).
- Evaluate 3 configurations side-by-side:
  1. Engine A only (`vsr_encoder_int8.onnx` + 60/40 Prototype/kNN)
  2. Engine B only (`128-D` Articulatory Coarse-to-Fine Sakoe-Chiba DTW)
  3. Engine A + B Late Fusion (`0.65 * z_A + 0.35 * z_B`)
- Output JSON + Markdown summary table: Top-1, Top-3, per-word recall, viseme-collision confusion pairs, and optimal OOV rejection thresholds ($\tau_{\text{sim}}, \tau_{\text{top3}}$) achieving ≥85% OOV rejection with ≤10% in-vocab false reject.

### `laptop-server/` (Advanced Mode — Stretch)
- **`auto_avsr_onnx.py`:** Load `eschmechel/auto-avsr-lrs3-vsr-int8-onnx` (`model.onnx` + `tokens.txt`) using `onnxruntime` (`CUDAExecutionProvider` with `CPUExecutionProvider` fallback). Input `[1, 1, T, 88, 88]` float32 normalized `(crop88 / 255.0 - 0.421) / 0.165`, output `log_probs [T, 5049]`.
- **`ctc_trie_decoder.py`:** Build Prefix Trie from `icu_vocab_v1.json` (40 or 100 words) tokenized via Auto-AVSR's 5,049-token SentencePiece list. Run CTC beam search (`beam_size = 12`) with bigram LM rescoring at word boundaries. Extract frame-aligned per-word confidence `conf` and top-3 word alternatives from top-10 beams; set `uncertain = (conf < 0.70)`.
- **`server.py`:** Implement exact WebSocket protocol from Doc 05 §4 (`START_SENTENCE`, binary `9216`-byte frames, `END_SENTENCE` → `SENTENCE_RESULT`). Include Windows launcher `start_advanced_mode.bat` running `adb reverse tcp:8765 tcp:8765 && uvicorn server:app --host 127.0.0.1 --port 8765`.

## 3. Acceptance Criteria
- `vsr_encoder_int8.onnx` loads cleanly in both Python `onnxruntime` and Android `onnxruntime-android:1.26.0`.
- `eval_suite.py` produces a complete Day-1 Go/No-Go report on Dec 11 afternoon.
- `laptop-server` decodes a 3-second (75-frame) sentence in ≤ 1.5 s end-to-end over `adb reverse` on the RTX 4050/4060 Ti laptop.
