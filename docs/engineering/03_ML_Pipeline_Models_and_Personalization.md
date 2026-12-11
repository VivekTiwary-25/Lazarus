# 03 — ML Pipeline: Models, Preprocessing Parity, Online Learning & Decoding

## 1. Dual-Engine Isolated-Word VSR Architecture (Phone Core)

To guarantee immunity to the unresolved HACK-Z pretrained-model policy **and** solve the LRW 500-word vocabulary trap, Lazarus implements a single Kotlin inference contract backed by two interchangeable engines (or their late-fusion ensemble):

### Engine A: Pretrained Visual Speech Embedding Backbone (Default if Pretrained Weights Allowed)

- **Primary Model:** `snv1x_dsmstcn3x` (3D Conv frontend + ShuffleNet-V2 1× + Depthwise-Separable MS-TCN) from `mpc001/Lipreading_using_Temporal_Convolutional_Networks` (public Google Drive weights, 85.3% LRW).
- **Backup Model:** `LipLearner` 3D-CNN contrastive visual speech encoder (`rkmtlab/LipLearner`, public Google Drive weights, specifically contrastively pretrained on LRW for 1–5 shot mobile silent-speech customization; `128×128` grayscale ROI).
- **Critical Modification (Embedding Extraction):**
  1. Load the PyTorch checkpoint on the laptop.
  2. **Remove the final `nn.Linear(D, 500)` LRW classification layer.** Keep everything up through the temporal average-pooling layer so the network outputs a single clip-level visual speech embedding $z \in \mathbb{R}^{D}$ (e.g., $D = 512$ or $1024$), followed by an explicit L2-normalization layer inside the ONNX graph (`F.normalize(z, p=2, dim=-1)`).
  3. Export to ONNX (opset 17) with **dynamic temporal axis** `T` (`input: [1, 1, T, 88, 88]`, `output: [1, D]`) or fixed `T = 29` (temporally resampled via linear index interpolation for variable-length words between 12 and 45 frames—fixed `T = 29` is safer for Android NNAPI/XNNPACK!).
  4. Apply ONNX dynamic INT8 quantization (`onnxruntime.quantization.quantize_dynamic`, `QUInt8`) and verify **cosine similarity ≥ 0.995** between FP32 PyTorch and INT8 ONNX embeddings on 20 test clips before copying to `app/src/main/assets/models/vsr_encoder_int8.onnx`.

### Engine B: Zero-Pretrained-VSR Articulatory Engine (100% Rules-Safe Fallback & Fusion Partner)

- **Zero pretrained VSR weights.** Uses only MediaPipe Face Landmarker (standard Android CV SDK) + team-recorded silent speech clips.
- **Per-Frame 128-D Articulatory Feature Vector ($f_t \in \mathbb{R}^{128}$):**
  1. **Procrustes-Normalized Lip Geometry (40 dims):** Select 20 canonical outer + inner lip landmarks from MediaPipe's 478 mesh:
     - Outer lip (12): `61, 185, 40, 39, 37, 0, 267, 269, 270, 409, 291, 146`
     - Inner lip (8): `78, 191, 80, 81, 82, 13, 312, 311, 310, 415, 308, 14` (pick 8 symmetric inner points: `78, 81, 13, 311, 308, 402, 14, 178`).
     - Subtract mouth centroid $(\bar{x}, \bar{y})$, rotate by $-\theta_{\text{eye}}$ (angle between outer eye corners `33` and `263`) to cancel head roll, and divide by inter-ocular distance $d_{\text{eye}} = \|p_{263} - p_{33}\|_2$ to cancel camera distance!
  2. **MediaPipe Mouth & Jaw Blendshapes (18 dims):** `jawOpen`, `jawForward`, `jawLeft`, `jawRight`, `mouthClose`, `mouthFunnel`, `mouthPucker`, `mouthLeft`, `mouthRight`, `mouthSmileLeft`, `mouthSmileRight`, `mouthStretchLeft`, `mouthStretchRight`, `mouthPressLeft`, `mouthPressRight`, `mouthRollLower`, `mouthRollUpper`, `mouthLowerDownLeft` (averaged L/R where symmetric if desired, or kept full).
  3. **Geometric Articulatory Ratios (6 dims):** Outer Mouth Aspect Ratio (MAR = height/width), Inner MAR, normalized lip area, upper-lip thickness, lower-lip thickness, lip corner asymmetry.
  4. **Temporal First Derivatives ($\Delta f_t = f_t - f_{t-1}$, 64 dims):** Captures lip opening/closing velocity—essential for distinguishing silent bilabials (`p/b/m`) and stops.
  5. **L2-normalize** each 128-D frame vector and temporally resample captured clip to `T = 30` frames.
- **Classifier (2 tiers):**
  - **Tier B1 (Zero Training Time — Works on 1–5 Shots Immediately):** **Coarse-to-Fine Sakoe-Chiba Banded DTW** (`radius = 5`, cosine frame distance). Stage 1 computes cosine similarity of temporally pooled clip means to shortlist top-15 candidate words; Stage 2 runs exact banded DTW on those 15 × K templates. **VM-measured latency: 13.87 ms for 100 words × 5 templates.**
  - **Tier B2 (Optional Upgrade Trained From Scratch on Team Data in <2 min):** A tiny 3-block **Depthwise-Separable 1D-TCN** (`[1, 128, 30] -> [1, 128]` embedding, ~180K params, <0.8 MB ONNX) trained with Supervised Contrastive Loss + Cross-Entropy exclusively on the team's Day-1 recordings on the RTX 4050 laptop. Still 100% rules-safe (zero external pretrained VSR weights!).

### Late Fusion (When Engine A is Permitted)

When both Engine A and Engine B are active, compute calibrated z-scored word similarities:
$$S_{\text{visual}}(w) = 0.65 \cdot \tilde{S}_A(w) + 0.35 \cdot \tilde{S}_B(w)$$
This combines Engine A's deep visual texture (tongue/teeth visibility inside the mouth) with Engine B's invariant 3D geometric articulation.

---

## 2. Exact Mouth ROI Preprocessing Parity Contract (Risk #1 Mitigation)

The archive rightly flagged **Python-vs-Android preprocessing mismatch** as the #1 technical failure mode. Both Track B (Python export/eval) and Track A (Android Kotlin) MUST implement this **exact bit-for-bit contract**:

1. **Frame Orientation:** CameraX `ImageProxy` rotated upright (`imageInfo.rotationDegrees`) and **NOT horizontally mirrored** (or consistently un-mirrored in both Python and Android; choose **un-mirrored canonical front-camera coordinates** so left/right asymmetry matches LRW/LRS3).
2. **Landmark-Driven Affine Alignment (MediaPipe 478 → 3-Point Similarity Warp):**
   - Anchor 1 (Left Eye Outer Corner): MediaPipe landmark `33` → target `(18.0, -32.0)` (or directly align mouth-centered box using 3 canonical anchors: Left Eye Center `mean(33,133)`, Right Eye Center `mean(362,263)`, Mouth Center `mean(61,291,13,14)`).
   - **Exact 3-Point Canonical Target for `96×96` Mouth Crop:**
     - Compute eye-line angle $\theta = \text{atan2}(y_R - y_L, x_R - x_L)$ and inter-ocular distance $d_{\text{eye}}$.
     - Set scale factor $s = \frac{48.0}{0.55 \cdot d_{\text{eye}}}$ so the mouth width (~$0.55 \cdot d_{\text{eye}}$) spans ~48 px inside the `96×96` window (matching `mpc001`'s mean-face mouth scale!).
     - Build 2×3 similarity transform matrix $M$ rotating by $-\theta$, scaling by $s$, and mapping Mouth Center $(x_m, y_m) \mapsto (48.0, 48.0)$.
     - Warp RGB frame to `96×96` with bilinear interpolation (`cv2.warpAffine` in Python / `android.graphics.Canvas` with `Matrix` + `Paint.FILTER_BITMAP_FLAG` on Android).
3. **Grayscale Conversion:** Exact BT.601 luminance: `Y = 0.299 * R + 0.587 * G + 0.114 * B` (uint8 `[0, 255]`).
4. **Center Crop & Tensor Normalization:**
   - Slice center `88×88`: `crop88 = gray96[4:92, 4:92]`.
   - Normalize to `Float32`: `x = (crop88 / 255.0f - 0.421f) / 0.165f`.
5. **Temporal Resampling (Isolated Word Mode):**
   - Resample variable-length captured clip (`12 <= N <= 45` frames) to exact `T = 29` frames via uniform nearest/linear index sampling `idx = round(i * (N - 1) / 28.0)`.
   - Pack tensor as `[1, 1, 29, 88, 88]` in NCHW-temporal layout (matching `mpc001` and `eschmechel/auto-avsr`).
6. **Mandatory Parity Gate Test:** Feed the exact same 10 test PNG frames through Python and Android; assert `max_abs_diff(android_tensor, python_tensor) < 0.02` and `cosine_sim(android_emb, python_emb) > 0.998`.

---

## 3. On-Device Personalization, Online Learning & Undo

Every time the user confirms word $w^*$ via eye-gaze (or tap):

1. **Embedding / Template Storage:** Insert `(id, userId, wordId, embedding_f32_blob, articulatory_seq_blob, timestamp, wasTop1)` into Room DB (`user_exemplars` table).
2. **Prototype Update (<0.1 ms):**
   - Keep up to `MAX_EXEMPLARS_PER_WORD = 20` (FIFO eviction of oldest non-seed exemplars).
   - Recompute class prototype: $\mu_w = \text{normalize}\left(\frac{1}{|E_w|}\sum_{e \in E_w} e\right)$.
3. **Hybrid Scoring (Prototype + Exemplar kNN):**
   $$S_{\text{lip}}(w \mid q) = 0.60 \cdot (\mu_w^\top q) + 0.40 \cdot \max_{e \in E_w}(e^\top q)$$
   *Why hybrid?* Pure centroid averaging blurs bimodal articulations (e.g., slow vs. fast mouthing), while pure 1-NN is sensitive to a single noisy shot. The 60/40 blend gives smooth generalization plus crisp adaptation from the very first confirmed pick!
4. **Instant Undo:** Pop the last transaction ID from `confirmation_history`, delete that exemplar row from Room DB, recompute $\mu_{w^*}$ from remaining exemplars, decrement the n-gram bigram/trigram count, and roll back the sentence buffer. Zero stale weights!
5. **"Learning Your Lips" Meter (Demo Hero Visual):**
   - Tracks a rolling window of the last 10 confirmed picks: `top1HitRate` + `personalExemplarCount` + `meanMarginGain`.
   - Renders the subtle upward trend sparkline shown in `Lazarus_Hero.jpg` (no fake percentages; displays real confirmed-word count e.g. `+12 words learned` and honest rolling Top-1/Top-3 trend).

---

## 4. Next-Word N-gram LM & Out-of-Vocabulary ("Not Sure") Rejection Gate

### On-Device N-gram Language Model (`:core-lm`)
- **Pre-seeded ICU Corpus:** 150 realistic ICU patient sentences built strictly from the 40–100 word box (e.g., `"I need water"`, `"I need blanket"`, `"I am in pain"`, `"call nurse please"`, `"my throat hurts"`), stored as JSON unigram/bigram/trigram counts with **Add-k smoothing ($k = 0.1$)** and backoff:
  $$P_{\text{LM}}(w \mid w_{t-2}, w_{t-1}) = 0.65\,P_3(w \mid w_{t-2}, w_{t-1}) + 0.25\,P_2(w \mid w_{t-1}) + 0.10\,P_1(w)$$
- **Online Adaptation:** Every confirmed word increments `count(w_{t-1}, w)` and `count(w_{t-2}, w_{t-1}, w)` in Room DB.
- **Score Fusion (Temperature-Scaled Log-Linear Combination):**
  $$\text{Score}(w) = (1 - \alpha)\,S_{\text{lip}}^{\text{norm}}(w) + \alpha\,\log P_{\text{LM}}(w \mid \text{ctx}), \quad \alpha = 0.20$$
  *Guardrail:* Cap $\alpha \le 0.25$ so the LM breaks viseme ties (`I need` → boosts `water`/`blanket`, breaks `want/wait`) without ever overriding a clear lip reading!

### Safety Rejection Gate ("Not sure, try again")
A mouthed clip is rejected (never spoken, never auto-added) if **ANY** of the following hold:
1. **Duration / Motion Gate:** Clip length `< 8 frames` (0.32 s) or peak lip motion energy `< MIN_MOTION_ENERGY` (prevents yawns/micro-twitches from triggering words).
2. **Absolute Similarity Gate:** $\max_w S_{\text{lip}}(w \mid q) < \tau_{\text{sim}}$ (calibrated on Day-1 held-out OOV words so OOV False Accept Rate ≤ 10%).
3. **Top-3 Concentration / Entropy Gate:** If the softmax probability over the top-3 candidates is flat (`sum(top3_probs) < tau_top3`), reject.
- On rejection: UI shows **"Not sure, try again"** in amber, clears buffer, returns to `LISTENING_LIPS`.

---

## 5. Advanced Mode (Stretch): Auto-AVSR INT8 ONNX + Vocabulary-Constrained CTC Decoding

- **Model Acquisition (Laptop):** Download `eschmechel/auto-avsr-lrs3-vsr-int8-onnx` (`model.onnx` + `tokens.txt` / SentencePiece vocab) from Hugging Face.
- **Inference Pipeline (FastAPI Laptop Server):**
  1. Receive binary WebSocket stream of `96×96` uint8 mouth crops from Android (`adb reverse tcp:8765 tcp:8765`) during a continuous sentence (1.5 s – 6.0 s, i.e., `T = 37..150` frames).
  2. Center-crop `88×88`, normalize `(x / 255.0 - 0.421) / 0.165`, shape `[1, 1, T, 88, 88]`.
  3. Run ONNX Runtime (`CUDAExecutionProvider` on RTX 4050/4060 Ti, fallback `CPUExecutionProvider`) → `log_probs [T, 5049]`.
- **Vocabulary-Constrained Prefix-Trie CTC Beam Search (VM-measured: 6.24 ms):**
  1. Pre-tokenize all 100 ICU words using Auto-AVSR's 5,049-token SentencePiece vocabulary into a **Prefix Trie**.
  2. Run CTC beam search (`beam_size = 12`) constrained strictly to valid trie transitions + ICU bigram LM score at word boundaries.
  3. **Per-Word Uncertainty & Top-3 Alternatives Extraction:**
     - From the top-10 surviving beams, align word positions by frame span (`[t_start, t_end]`).
     - Compute per-word confidence $c_i = \exp(\text{mean CTC log-prob over word span})$ and beam agreement ratio.
     - Any word with $c_i < 0.70$ (or disagreeing across top-3 beams) is flagged `uncertain = true` with its **top-3 alternative words** from the beam lattice (padded by nearest viseme/LM neighbors if <3).
  4. Return JSON sentence payload to Android over WebSocket; Android's `ADV_REVIEW` state steps through each `uncertain` word one by one for left/centre/right gaze fixing, followed by Speak (or optional cancellable double-blink: 2 blinks within 500 ms + 1.2 s countdown).
