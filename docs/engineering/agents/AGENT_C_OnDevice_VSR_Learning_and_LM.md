# AGENT BRIEF — TRACK C: On-Device VSR Inference, Online Learning, Room DB & N-gram LM

**Owned Modules (EDIT ONLY THESE):** `android/core-vsr/`, `android/core-lm/`  
**Read-Only Reference:** `android/core-contracts/`, `03_ML_Pipeline_Models_and_Personalization.md`, `05_Interface_Contracts_and_Repo_Blueprint.md`, `scripts/icu_vocab_v1.json`

## 1. Mission
Implement the 100% offline Android inference, personalization, undo, OOV rejection, and next-word prediction engine behind `WordVsrEngine` (`:core-contracts`). Must support hot-swapping between **Engine A (ONNX visual embeddings)**, **Engine B (rules-safe 128-D articulatory DTW)**, and **Hybrid A+B fusion** via a single enum (`VsrEngineMode`).

## 2. Dependencies to Add
- `com.microsoft.onnxruntime:onnxruntime-android:1.26.0`
- `androidx.room:room-runtime:2.6.1`, `room-ktx:2.6.1`, KSP `room-compiler:2.6.1`
- `org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3`

## 3. Exact Implementation Requirements

### Module `:core-vsr`
1. **ONNX Visual Encoder (`OnnxVisualEncoder.kt` — Engine A):**
   - Load `models/vsr_encoder_int8.onnx` from Android `assets/` once at startup.
   - Configure `OrtSession.SessionOptions()` with `setIntraOpNumThreads(4)` and `OptimizationLevel.ALL_OPT` (CPU XNNPACK default; make NNAPI an opt-in flag after verifying numerical parity on target device).
   - Temporal resampling: take `clip.mouthCrops96` (`N` frames), uniformly sample 29 indices `round(i * (N - 1) / 28.0)`, center-crop `88×88` (`x in 4..91, y in 4..91`), normalize `(byteUnsigned / 255.0f - 0.421f) / 0.165f`, pack into `FloatBuffer` of shape `[1, 1, 29, 88, 88]`.
   - Run inference and return L2-normalized `FloatArray(512)`.
2. **Coarse-to-Fine Sakoe-Chiba DTW (`ArticulatoryDtwMatcher.kt` — Engine B):**
   - Resample `clip.articulatorySeq` to `T = 30` frames of `128` floats (L2-normalized per frame).
   - Stage 1 (Coarse): compute temporally pooled mean vector of query (`128-D`), dot-product against all stored template means, shortlist Top-15 candidate words.
   - Stage 2 (Fine): run exact Sakoe-Chiba banded DTW (`radius = 5`, cosine frame distance `1f - dot(a, b)`) on the shortlisted templates. Convert minimum distance per word $d_w$ to similarity $S_B(w) = 1.0 - d_w$.
   - Avoid heap allocations inside the inner DP loop (reuse pre-allocated `FloatArray(31 * 31)`).
3. **Personal Few-Shot Classifier + Late Fusion (`PersonalClassifier.kt`):**
   - Maintain in-memory cache of per-word prototypes $\mu_w$ and up to `MAX_EXEMPLARS_PER_WORD = 20` exemplars loaded from Room DB.
   - Engine A score: $S_A(w) = 0.60 \cdot (\mu_w^\top q) + 0.40 \cdot \max_{e \in E_w}(e^\top q)$.
   - Hybrid fusion: z-score normalize $S_A$ and $S_B$ across active vocabulary; $S_{\text{lip}}(w) = 0.65 \cdot \tilde{S}_A(w) + 0.35 \cdot \tilde{S}_B(w)$.
   - Combine with `:core-lm`: $\text{Score}(w) = 0.80 \cdot S_{\text{lip}}(w) + 0.20 \cdot \text{lmScore}(w \mid \text{prevWords})$.
4. **OOV Rejection Gate (`OovRejectionGate.kt`):**
   - Reject (`VsrPredictionResult.NotSure`) if: `clip.mouthCrops96.size < 8`, OR `clip.peakMotionEnergy < minMotionEnergy`, OR `maxVisualSim < tauSim`, OR `top3SoftmaxMass < tauTop3`. Load calibrated thresholds from JSON config so Track B can tune them without recompiling.
5. **Room DB, Online Learning & Exact Undo (`LazarusDatabase.kt`, `PersonalizationStore.kt`):**
   - Implement exact 4-table schema from Doc 05 §3 (`user_profiles`, `user_exemplars`, `confirmation_log`, `ngram_counts`).
   - `commitConfirmation(...)`: insert exemplar + confirmation log, update in-memory prototype $\mu_w$ in `<1 ms`, increment bigram/trigram counts in `:core-lm`.
   - `undoLastConfirmation(userId)`: pop latest `confirmation_log` row, delete linked `user_exemplars` row, recompute $\mu_w$, decrement n-gram counts.
   - `getLearningStats(userId)`: return total confirmed count + rolling 10-pick Top-1 accuracy history for the Compose sparkline.

### Module `:core-lm`
1. **On-Device Trigram LM (`IcuNgramLm.kt`):**
   - Load `icu_vocab_v1.json` seed sentences (150 ICU patient utterances) on first launch into `ngram_counts`.
   - Compute interpolated Add-k smoothed (`k = 0.1`) log-probability `0.65*P3 + 0.25*P2 + 0.10*P1` over the active vocabulary.

## 4. Acceptance Criteria
- Unit tests verify: (a) online learning updates prototype & boosts confirmed word score, (b) `undoLastConfirmation` restores exact prior DB & prototype state, (c) OOV rejection triggers on low-similarity inputs, (d) DTW runs in <30 ms for 100 words × 5 templates on JVM/Android.
- Real-phone ONNX inference benchmark completes in ≤ 450 ms (or cleanly falls back to Engine B if device SoC is slower).
