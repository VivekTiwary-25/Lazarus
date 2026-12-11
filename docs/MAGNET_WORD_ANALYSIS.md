# Magnet-Word Analysis & Photometric Robustness Evaluation

**Dataset:** 321 real clips recorded by Vivek on Realme RMX3392 (`200 Train` = 5 takes/word across all 40 core words, `81 Test`, `40 OOV`; stored outside git).
**Model:** `vsr_encoder_int8.onnx` (768-D, `[1, 1, 29, 88, 88]`, INT8 vs FP32 cosine parity `0.997776` under `clip_meanshift`, `norm = 1.000000`).
**Tooling:** Reproducible via `ml-python/magnet_word_eval.py`, `ml-python/eval_suite.py`, and `android/scripts/pull_and_eval.ps1 -RunMagnetEval`.
**Important:** All numbers below are real offline measurements on Vivek's recorded clips (healthy volunteer, no language model unless noted). Live hospital/venue performance is unmeasured.

---

## 1. Root Causes of the Attractor Problem (`pain` 7x, `family` 6x, `throat` 5x)

In the baseline fixed-mean (`0.421`) 80/20 Hybrid evaluation (`39.5%` Top-1 / `74.1%` Top-3), three words accounted for `18/49` (`36.7%`) of all wrong Top-1 predictions: `pain` (7x), `family` (6x), and `throat` (5x). Diagnostic analysis on the 321 real clips ruled out two common hypotheses and identified **three distinct, real root causes**:

1. **NOT exemplar imbalance and NOT Engine A prototype broadness:** Every word has exactly `5` Train takes (`min = max = 5`), and Engine A false-positive counts show near-zero correlation with intra-class spread (`r = +0.032`) or similarity to the global mean (`r = +0.045`).
2. **Root Cause #1 — `pain` is an Engine B (DTW) hub (`19/81` Engine B false Top-1s):**
   - In Engine B alone (`engine_b_raw`), `pain` falsely wins **`19/81` (23.5%)** of Test clips because its articulatory templates sit near the center of the 128-D landmark space (highest Train cross-class DTW impostor mean `0.9909`), whereas Engine A alone only mispredicts `pain` `3–4x`.
   - Train-only max-impostor T-Norm on Engine B (`engine_b_tnorm`) drops `pain` false Top-1s from **`19 -> 0`** and lifts Engine B OOV rejection at 9.9% FR from `22.5% -> 52.5%`.
3. **Root Cause #2 — `family` / `throat` drift from Train-to-Test brightness shifts:**
   - Mouth crops showed up to `+23.7` uint8 mean brightness shift between Train and Test sessions (e.g., `call`: Train `100.5` -> Test `124.2`, shift `+23.7`; `feel`: `+20.2`; `yes`: `+18.4`; `food`: `+18.2`; `cough`: `+17.7`; `pain`: `+16.1`).
   - Dark-trained words drifted toward bright-trained prototypes (`family` Train mean `124.6`, `throat` `120.0`) under fixed-mean `(x/255 - 0.421) / 0.165` preprocessing.
   - Naive Train-only T-Norm on Engine A actually made `family` *worse* (`6 -> 9–11x` FP) because `family` has the *lowest* Train impostor mean (`0.7549`) yet the largest Train-to-Test cosine shift (`+0.0192`).
4. **Root Cause #3 — Shipped Kotlin `shortlistK = 15` bug (P0 caught & fixed tonight!):**
   - `docs/VSR_PARITY_AUDIT.md` discovered that `PersonalClassifier.kt` passed default `shortlistK = 15` to `ArticulatoryDtwMatcher`, giving 25/40 words coarse-only negative scores `<= 0` while the shortlisted 15 received `~0.99`. That created a bimodal `2.066` z-score cliff (`+0.413` in Hybrid) and a `0.20` raw-similarity cliff.
   - On Vivek's 81 Test clips under `clip_meanshift`, `shortlistK = 15` degraded Hybrid Top-3 to **`51/81 (63.0%)`** (`-12.3 pts` vs full-40 DTW **`61/81 (75.3%)`**) and inflated Test false-rejects from `13.6%` to `19.8%`. Fixed on `main` via `shortlistK = active.size` (`PersonalClassifier.kt`).

---

## 2. Real 3-Way Comparison on Vivek's 81 Held-Out Test Clips (40 Core Words, No LM)

All rows below use exact Android parity: half-up 29-frame resampling (`floor(i*(n-1)/28 + 0.5)`), 88x88 center crop, `Double`-accumulated mean subtraction, full 40-word banded DTW (`shortlistK = 40`), 80/20 Hybrid ranking, and zero Test/OOV leakage.

| Configuration | Status on Phone | Top-1 | Top-3 | Delta vs Baseline | Raw-Sim OOV Rej @ <=10% FR | Tracked Attractors (`pain / family / throat`) |
|---|---|---:|---:|---|---:|---|
| `shortlistK=15` + `clip_meanshift` *(old bug)* | **FIXED** | 33/81 (40.7%) | 51/81 (63.0%) | +1.2 / -11.1 pts | 37.5% @ 19.8% FR (full gate) | 8 / 6 / 5 |
| `baseline_fixed_0421` (80/20 Hybrid, full DTW) | Superseded | 32/81 (39.5%) | 60/81 (74.1%) | +0.0 / +0.0 pts | 37.5%–45.0% @ 9.9% FR | 7 / 6 / 5 |
| **`brightness_only` (80/20 Hybrid, full DTW)** | **SHIPPED** | **33/81 (40.7%)** | **61/81 (75.3%)** | **+1.2 / +1.2 pts** | **42.5% @ 9.9% FR (`tau=0.877`)** *(47.5% w/ full gate)* | 8 / 6 / 4 |
| `engine_a_brightness` (Engine A 60/40 only) | Available in Diag | 34/81 (42.0%) | 61/81 (75.3%) | +2.5 / +1.2 pts *(+6.2 pts vs fixed Engine A 69.1%)* | 42.5% @ 9.9% FR (`tau=0.848`) *(47.5% w/ full gate)* | 4 / 6 / 2 |
| **`brightness_plus_ridge_b_tnorm`** (`lambda=0.05` Train-LOOCV) | **HELD FOR 02:30** | **38/81 (46.9%)** | **63/81 (77.8%)** | **+7.4 / +3.7 pts** | See note below | **3 / 5 / 6** (`pain` -57%) |

> **Preprocessing rounding transparency note:** In our earlier scratch prototype (`half-even` `np.rint` + float64 mean), `brightness_only` Hybrid reached `64/81 (79.0%, +4.9 pts)` (and `62/81 = 76.5%` under exact float32 `half-even`). Under exact unified Android/Python `half-up` + float32 parity (`eval_suite.py` & `OnnxVisualPreprocessor.packTensor`), `brightness_only` reaches **`61/81 (75.3%, +1.2 pts)`** Hybrid Top-3 and **`61/81 (75.3%, +6.2 pts)`** Engine A Top-3 — clearing Vivek's `>= 74.1%` merge gate while making preprocessing 100% invariant to uniform venue lighting shifts.
>
> **OOV score-scale note:** `magnet_word_eval.py` reports z-score OOV rejection (`5.0%–15.0%`) because hybrids rank on per-query z-scores; Android `OovRejectionGate` thresholds raw visual similarity `0.80*A + 0.20*B`, where `eval_suite.py` measures **`42.5%` OOV rejection at `9.9%` FR (`tauSimHybrid = 0.8766`)** and full Kotlin `OovRejectionGate` replay measures **`47.5%` OOV rejection at `13.6%` FR (`tauSimHybrid = 0.877f`)**.

---

## 3. Updated Learning Curve & Sentence LM Lift (Under Shipped `clip_meanshift`)

- **Personalization learning curve (`ml-python/learning_curve_eval.py`, Engine A, 81 held-out Test clips):**
  - 1 take/word: `28.4%` Top-1 / **`42.0%` Top-3** (mean true rank `10.58`)
  - 2 takes/word: `33.3%` Top-1 / **`53.1%` Top-3** (mean true rank `7.04`)
  - 3 takes/word: `35.8%` Top-1 / **`56.8%` Top-3** (mean true rank `5.41`)
  - 4 takes/word: `35.8%` Top-1 / **`70.4%` Top-3** (mean true rank `4.85`)
  - 5 takes/word: `42.0%` Top-1 / **`75.3%` Top-3** (mean true rank `4.59`, **`+33.3 pts` Top-3 gain**)
- **Sentence LM lift (`ml-python/sentence_lm_eval.py`, 264 canonical seed-sentence combinations / 812 word occurrences; seed sentences also train the LM, so not unseen-text evaluation):**
  - Word Top-1: `32.8% -> 81.5%` (`+48.8 pts`)
  - Word Top-3: `59.6% -> 86.7%` (`+27.1 pts`)
  - Full-sentence Top-3 pass rate: `20.8% -> 63.6%` (`+42.8 pts`)
- **Priority-25 clip-weighted accuracy (`vocab_and_oov_advisor.py`, ranked against all 40 enrolled words):**
  - Hybrid 80/20: **`44.0%` Top-1 / `78.0%` Top-3**

---

## 4. Recommendation for Vivek's 02:30 IST Session

1. **Keep per-clip brightness normalization (`brightness_only`) + `shortlistK = active.size` + calibrated `OovThresholds` (`0.849f / 0.877f / 0.993f`) shipped right now:** passes `>= 74.1%` gate (`75.3%`), eliminates the `-12.3 pt` `shortlistK=15` bug, protects against HACK-Z venue lighting changes, and adds zero runtime overhead.
2. **Record ~5 extra Train takes for the 8 weak words (`need, call, light, cough, blanket, you, chest, better`)**, then run ONE command:
   ```powershell
   .\android\scripts\pull_and_eval.ps1 -Serial EILZRCFQLZIZ6H6P -User vivek -OutDir "$env:TEMP\lazarus-eval-0230" -OnnxPath "android\app\src\main\assets\models\vsr_encoder_int8.onnx" -RunMagnetEval
   ```
3. **Decide on Fix B/C (`brightness_plus_ridge_b_tnorm`) using the new 3-way table:** Currently `+7.4 pts` Top-1 (`46.9%`) and `+3.7 pts` Top-3 (`77.8%`) with `pain` false Top-1s cut `7 -> 3`. If the extra takes push `brightness_only` high enough on its own, keep Kotlin simple; if `brightness_plus_ridge_b_tnorm` still leads by `>= 3 pts` Top-3, port it cleanly to `PersonalClassifier.kt` (~45 lines of pure Kotlin Cholesky/Ridge + cached Train impostor stats).
