# VSR / LM Parity Audit — Kotlin (phone) vs Python (eval)

Task `t261211-2318-0229` · Audit date 2026-12-11 · **Read-only static audit.** No Kotlin, Python, Gradle or other doc was edited.
No phone, no recordings, and no ONNX model were available to this audit, so **nothing below is a phone measurement**. Numbers marked *analytic* are closed-form arithmetic on the code's formulas; numbers marked *VM-measured* are quoted from `docs/engineering/02_Technical_Ground_Truth_and_Experiments.md:42` (CPython/NumPy VM, not the phone); numbers marked *illustrative* rest on a stated assumption and are not data.

Files compared (all paths repo-relative):

| Short name | Path |
|---|---|
| `Enc.kt` | `android/core-vsr/src/main/kotlin/com/lazarus/vsr/OnnxVisualEncoder.kt` |
| `Dtw.kt` | `android/core-vsr/src/main/kotlin/com/lazarus/vsr/ArticulatoryDtwMatcher.kt` |
| `Clf.kt` | `android/core-vsr/src/main/kotlin/com/lazarus/vsr/PersonalClassifier.kt` |
| `Gate.kt` | `android/core-vsr/src/main/kotlin/com/lazarus/vsr/OovRejectionGate.kt` |
| `Lm.kt` | `android/core-lm/src/main/kotlin/com/lazarus/lm/IcuNgramLm.kt` |
| `eval.py` | `ml-python/eval_suite.py` |
| `chk.py` | `ml-python/check_android_parity.py` |
| `slm.py` | `ml-python/sentence_lm_eval.py` |
| `lc.py` | `ml-python/learning_curve_eval.py` (cross-reference only) |

---

## 1. Executive summary

Of the 43 stages compared, 29 are `MATCH`, 8 are `MINOR_DIFF`, 5 are `MISMATCH` and 1 is not applicable (matrix in §2). The five mismatches are A2, A5, B9, C5 and C8.

The bugs that matter for tomorrow, in order:

1. **P0 — `shortlistK = 15` turns Engine B into a two-level step function inside `zScores`.** Python runs full DTW on all 40 words. Phone ranking therefore differs from every Python-measured Hybrid and Engine B number (§3.1).
2. **P0 — Per-clip mean subtraction exists only on the phone.** `Enc.kt:47-63` subtracts the clip mean. `eval.py:48` and `chk.py:43-44` subtract a fixed `0.421`. The per-clip change landed at 22:45 (commit `3b72001`), **after** `tauSimEngineA = 0.840` and the 321-clip numbers in `BUILD_LOG.md` were produced. So the shipped Engine A and Hybrid thresholds were calibrated on a different input distribution than the phone feeds the model (§3.2).
3. **P1 — `eval.py` "hybrid" is 0.65/0.35, not the shipped 0.80/0.20.** It is also calibrated on a z-score scale that cannot be used as `tauSimHybrid`. `tauSimHybrid = 0.868` has no reproducible derivation in the checked-in tooling (§3.3).
4. **P1 — Fixing P0-1 changes the softmax `FLAT_MARGIN` gate.** `tauTop3SoftmaxMass = 0.08` sits right at the edge for full-DTW Engine B similarities. The gate must be re-checked together with the shortlist fix (§3.4).
5. **P2 — Frame-index rounding.** Kotlin `kotlin.math.round` is half-to-even. Python and `chk.py` assume half-up. 17 of the 34 clip lengths in 12..45 hit this at least once (§3.5).
6. Low-severity items are in §4.

---

## 2. Stage-by-stage parity matrix

Verdicts: `MATCH` = same math, differences ≤ float rounding with no behavioural effect. `MINOR_DIFF` = real but small or edge-case difference. `MISMATCH` = different behaviour on realistic input.

### 2.1 Engine A preprocessing

| # | Stage | Kotlin | Python | Verdict | Note |
|---|---|---|---|---|---|
| A1 | Target frames / tensor shape `[1,1,29,88,88]` | `Enc.kt:30`, `VsrContracts.kt:5-6` | `eval.py:46-48` (`arange(29)`, `[None, None]`) | MATCH | |
| A2 | Frame index resampling formula | `Enc.kt:36`: `round(i*(n-1)/28.0)` | `eval.py:46`: `floor(i*(n-1)/28.0 + 0.5)`; `chk.py:42`: `(2*i*(n-1)+28)//56` | **MISMATCH** (half-integers) | `kotlin.math.round(Double)` rounds ties to even. Python rounds ties up. See §3.5. Away from ties the two agree. `n=1` and `n<29` repeat frames identically. |
| A3 | Centre crop offset | `Enc.kt:45`: `(96-88)/2 = 4`, loops `4 until 92` (`:50-51`) | `eval.py:47`: `[4:92, 4:92]`; `chk.py:43` | MATCH | Both cover pixels 4..91 inclusive. |
| A4 | Pixel scale `/255` | `Enc.kt:63`: `/ 255f` (float32) | `eval.py:48`: `/ np.float32(255)` | MATCH | |
| A5 | Brightness mean | `Enc.kt:47-56`: per-clip mean over the 29×88×88 sampled pixels, `Double` accumulator, `/ (29*88*88*255.0)`, cast to float32 | `eval.py:48`: **fixed `0.421`**; `chk.py:44`: fixed `0.421` | **MISMATCH** | Kotlin `MEAN = 0.421f` (`Enc.kt:26`) is dead code, kept only for tests. §3.2. |
| A6 | Std divisor `0.165` | `Enc.kt:27,63` (`/ STD`, float32) | `eval.py:48` (float32) | MATCH | Kotlin divides by `STD`; Python divides by `np.float32(0.165)`. Identical operation order `(x/255 - m)/0.165`. |
| A7 | Accumulator width | `Enc.kt:47`: `Double` | no mean computed | n/a (follows A5) | If Python adopts the per-clip mean it must use float64 (see fix F2) to stay bit-comparable. |
| A8 | ONNX I/O names | `Enc.kt:28-29`: `video` → `embedding` | `eval.py:113`: same; `chk.py:52` uses `get_inputs()[0].name` / output `[0]` | MATCH | |
| A9 | Embedding L2 normalisation to 768-D unit | `Enc.kt:70-78,194`: `Double` sum, float32 result | `eval.py:39-41,116`: float32 `np.linalg.norm`, zero-safe | MINOR_DIFF | ~1e-7 relative. Both leave a zero vector as zero. |
| A10 | ORT session settings | `Enc.kt:120-121`: 4 intra-op threads, `ALL_OPT`, CPU EP (`useXnnpack=false`) | `eval.py:110`, `chk.py:51`: `CPUExecutionProvider`, default options | MINOR_DIFF | Threading changes summation order, not the function. Same INT8 file is not guaranteed — `eval.py` takes `--onnx` as an argument. |

### 2.2 Engine B (articulatory DTW)

| # | Stage | Kotlin | Python | Verdict | Note |
|---|---|---|---|---|---|
| B1 | Resample to 30 frames | `Dtw.kt:16-27`: position `f*(n-1)/29` (double), float32 lerp | `eval.py:52-56`: `np.linspace(0, n-1, 30)`, float32 lerp | MATCH | `29 ∤ i*(n-1)` unless `29 | n-1`, in which case both are exact integers. `n=1` is handled identically (all zeros → same frame). |
| B2 | Per-frame L2 normalisation | `Dtw.kt:25,100-106`: `Double` accumulator, zero stays zero | `eval.py:39-41,56`: float32, zero stays zero | MATCH | |
| B3 | Frame cost `1 - dot`, clamped `[-1,1]` | `Dtw.kt:57` | `eval.py:60` | MATCH | |
| B4 | Sakoe-Chiba radius 5, band `[max(1,i-5), min(30,i+5)]` | `Dtw.kt:41,52-53` | `eval.py:65` | MATCH | 300 cells per pair in both. |
| B5 | Recurrence `min(up, left, diag)` | `Dtw.kt:58` | `eval.py:66` | MATCH | float32 vs float64 accumulation: ≈1e-6 on a path of ≤59 float32 additions, vs `tauMinMargin = 0.002`. |
| B6 | Path normalisation `/60` | `Dtw.kt:61`: `/(2f*30)` | `eval.py:68`: `/60.0` | MATCH | |
| B7 | Similarity `1 - distance` | `Dtw.kt:95`: `.coerceIn(-1f, 1f)` | `eval.py:68`: unclamped | MINOR_DIFF | The minimum-cost path is ≤ the diagonal path ≤ 60, so true similarity is ≥ 0 and the clamp never fires. |
| B8 | Multi-template: best (max sim) per word | `Dtw.kt:91-95` (min distance) | `eval.py:134` (`max` over templates) | MATCH | |
| B9 | **Words scored with full DTW** | `Dtw.kt:67,83-85,89-96`: only `shortlistK = 15` words get DTW; the other words get `(coarse-1)*0.5 ∈ [-1,0]` | `eval.py:134`, `slm.py:119`, `lc.py:55`: **all words** | **MISMATCH** | **P0.** §3.1. |

### 2.3 Classifier and fusion

| # | Stage | Kotlin | Python | Verdict | Note |
|---|---|---|---|---|---|
| C1 | Engine A score `0.60·proto + 0.40·max_exemplar` | `Clf.kt:105` | `eval.py:139`, `slm.py:124`, `lc.py:67` | MATCH | |
| C2 | Prototype = L2-normalised mean of L2-normalised exemplars | `Clf.kt:164-184,186-198` | `eval.py:127`: `normalize(mean)` of already-normalised rows | MATCH | Kotlin re-normalises on ingest (idempotent). |
| C3 | Exemplar population | `Clf.kt:151-162,223`: cap 20 per word, oldest non-seed evicted; confirmed clips are added online | `eval.py:120-124`: all train clips, no cap, no online adds | MINOR_DIFF | By design (eval has no online learning). Identical while ≤ 20 exemplars per word; the 5-take dataset is well under. |
| C4 | `dot` clamp `[-1,1]`, float32 | `Clf.kt:208-212` | `eval.py:139`: float32 matmul, no clamp | MATCH | |
| C5 | Visual ranking (hybrid) `0.80·z(A) + 0.20·z(B)` | `Clf.kt:125-130` | `slm.py:125`, `lc.py:72`: 0.80/0.20; **`eval.py:142,185`: `0.65·z(A) + 0.35·z(B)`** | **MISMATCH** (`eval.py` only) | §3.3. `slm.py` and `lc.py` agree with Kotlin. |
| C6 | `z`-score definition | `Clf.kt:214-220`: population std, `deviation <= 1e-8 → 0` | `eval.py:71-73`: `ndarray.std()` (population), eps `1e-12`; `slm.py:59-62`: eps `1e-8` | MINOR_DIFF | Only differs for degenerate near-constant inputs. |
| C7 | `z`-score population | `Clf.kt:91,126-127`: over `active` words (enrolled ∩ active vocab) | `eval.py:140-142`: over all enrolled `words`; subset eval re-z-scores over the subset (`:184-185`) | MATCH (same set when all 40 are enrolled and active) | Differs only if the active vocab ≠ enrolled vocab. |
| C8 | Raw visual similarity handed to `OovRejectionGate` | `Clf.kt:114-124,147`: `rawVisual = 0.80·A + 0.20·B` (raw cosine / DTW sim). Ranking and gate use different scales on purpose. | `eval.py:158-160`: Engine A and B calibrated on raw sims; **Hybrid calibrated on the per-clip fused z-score** (`score_scale: "per-clip fused z-score"`) | **MISMATCH** | §3.3. The z-scale value cannot be `tauSimHybrid`. `vocab_and_oov_advisor.py:39-40` also says the hybrid threshold is "retained". |
| C9 | OOV tau (`tau_sim`) semantics: reject iff max score `< tau` | `Gate.kt:42` | `eval.py:79,85-86` | MATCH | |
| C10 | `tauMinMargin`, `tauTop3SoftmaxMass`, `softmaxTemperature` | `Gate.kt:45-55`, defaults `:12-14` | `eval.py:94`: "no margin or duration threshold was measured" | MINOR_DIFF | No Python implementation exists, so these cannot be parity-checked. Coupled to P0-1 (§3.4). |
| C11 | LM fusion `(1-α)·visualRanking + α·z(LM)`, `α = 0.20` | `Clf.kt:25,137-142` (`α` clamped to `[0, 0.25]`) | `slm.py:65-68,184`: same clamp and formula | MATCH | |
| C12 | `z(LM)` population | `Clf.kt:133-136`: over `active` words; missing LM entries use the active minimum | `slm.py:67`: over `words` | MATCH | All 40 words always have an LM score on the phone. |
| C13 | Tie-break | `Clf.kt:146`: score desc, then `wordId` (UTF-16 order) | `slm.py:68`: `(-score, word)`; `eval.py:167`: stable argsort over alphabetically sorted `words`; `eval.py:188` `(-score, word)` | MATCH | Same for the ASCII ids in `icu_vocab_v1.json`. Near-ties can flip between float32 (phone) and float64 (Python); not systematic. |
| C14 | Confirm + Undo floating-point stability | `Clf.kt:164-184`: prototype is recomputed from the surviving exemplars in stable order, not by subtracting from a running sum, so add-then-undo restores the same float bits (test `EngineBClassifierTest` "undoRestoresEveryScoreBit") | n/a (no online learning in Python) | MATCH (within the 20-per-word cap) | At the cap, Undo does **not** restore an evicted exemplar. See §4, O1. |

### 2.4 Language model

| # | Stage | Kotlin | Python | Verdict | Note |
|---|---|---|---|---|---|
| L1 | Smoothing `k = 0.1`, `(count+k)/(total+k·V)`, uniform `1/V` fallback | `Lm.kt:20,135-140` | `slm.py:24,52-54` | MATCH | float32 vs float64. |
| L2 | Interpolation weights, 3 contexts: trigram 0.65, bigram 0.25, unigram 0.10 | `Lm.kt:75-77` | `slm.py:46`: `(0.10, 0.25, 0.65)` over `["<UNI>", bigram, trigram]` | MATCH | Order verified: weights pair with `<UNI>`, bigram, trigram. |
| L3 | Interpolation weights, 1 previous word or empty: bigram 0.80, unigram 0.20 | `Lm.kt:78-80` | `slm.py:46`: `(0.20, 0.80)` | MATCH | With no previous word the bigram context is `<BOS>` in both. |
| L4 | Floor `ln(max(p, 1e-9))` | `Lm.kt:81,170` | `slm.py:55` | MATCH | |
| L5 | `<UNI>` / `<BOS>` sentinels | `Lm.kt:167-169` (uppercase literals); `Lm.kt:160-165` restores sentinel case when persisted keys are re-lowercased | `slm.py:34,35,43`: uppercase literals | MATCH | Words are lowercased, so a word can never equal `<UNI>`/`<BOS>`. Python has no persistence, so there is nothing to restore. |
| L6 | Trigram key `"w1|w2"` and trigram counted for `index >= 2` | `Lm.kt:34-35,155-156` | `slm.py:36-37` | MATCH | |
| L7 | Seeds | `Lm.kt:25-37`, fed from `ngram_seed_sentences` (`LazarusRuntime.kt:128`) | `slm.py:91`: `IcuNgramLm(words, seeds)`; the 4 `EXAMPLES` only decide coverage, not LM training | MATCH | Verified that `"i have pain"` is **not** in the 40 seed sentences, and Python does not train on it either. |
| L8 | Tokenisation / case folding | `Lm.kt:29,158`: regex `\s+`, `lowercase(Locale.ROOT)` | `slm.py:30`: `str.lower().split()` | MINOR_DIFF | Identical for the all-ASCII seed file (verified). Python `split()` also splits Unicode spaces. |
| L9 | Online user counts (Confirm/Undo) | `Lm.kt:86-122` | not modelled ("offline seed-only counterpart", `slm.py:22`) | MINOR_DIFF | By design. Undo is exact (integer counts), so confirm+Undo returns the same probabilities. |
| L10 | Vocabulary `V` | `Lm.kt:59,73-74`: the active vocab passed at scoring time (seeds were filtered by the vocab passed at load time) | `slm.py:25,91`: enrolled train words | MATCH | Equal for the 40-word demo vocab. |

---

## 3. Findings in detail

### 3.1 P0 — `shortlistK = 15` (`Dtw.kt:67`) vs full DTW (`eval.py:134`)

**What the code does.** `scoreWords` (`Dtw.kt:64-98`) first ranks all words by pooled-mean cosine ("coarse", `:70-82`) and keeps the top 15 (`:83-85`). Only those get banded DTW (`:90-96`, score = `1 − distance`, which is ≥ 0 because a diagonal path costs ≤ 60). Every other word gets `(coarse − 1)·0.5`, which is ≤ 0 (`:89`). So `scoresB` is bimodal: 15 words near the DTW similarity level (≈ 0.98–0.99, since `tauSimEngineB = 0.990`), and 25 words in `[−1, 0]`, typically about `−0.03…0` when the coarse cosine is ≥ 0.94.

**Where it bites.** `PersonalClassifier.score` feeds `scoresB` straight into `zScores` (`Clf.kt:127`) and into `rawVisual` (`Clf.kt:121`). It never passes `shortlistK`, so the default of 15 applies (`Clf.kt:110`). The vocabulary is 40 words (`core_40_words`).

**Effect on `zScores(scoresB)` (analytic).** With `k` words at one level and `N − k` at another (cluster spreads are ≪ the gap between levels), `z` is a two-point distribution:

- `z_hi = +√((N−k)/k)`, `z_lo = −√(k/(N−k))`, and the gap is `1/√(p(1−p))` with `p = k/N`.
- For `N = 40, k = 15`: `z_hi = +1.291`, `z_lo = −0.775`, **gap = 2.066** in z units. This holds for any level values. I confirmed it numerically with the pairs (0.985, −0.015), (0.990, −0.005) and (0.980, −0.030): all three give the same z and the same gap.
- In the hybrid ranking this becomes a constant **+0.413** (`0.20 × 2.066`) bonus for the 15 words with the highest *pooled-mean cosine* over the other 25. That bonus is added before the LM term and before `sortedWith`. The 0.413 is roughly half of one z-unit of Engine A (the 0.80-weighted term).
- Inside the shortlist, DTW differences are compressed. The std of the bimodal vector is ≈ 0.48. Two shortlisted words whose DTW similarity differs by 0.004 differ by only 0.008 in z. With full DTW the std is the spread of the 40 DTW similarities. *Illustrative:* if that std is 0.01, the same 0.004 gap is 0.4 z, i.e. ~48× more fine-grained discrimination.
- Net effect on the phone: Engine B contributes mostly "is this word in the pooled-mean top 15?" rather than "which word's DTW path is closest". Every Python Hybrid number (39.5 % / 74.1 % in `BUILD_LOG.md`) was measured with full DTW, so it does not describe this behaviour. Engine B-only accuracy (18.5 % Top-1) is not affected in rank order inside the shortlist, but any true word outside the shortlist is forced to the bottom of Engine B's ranking.

The size of the accuracy loss depends on how often the true word falls outside the pooled-mean top 15. That is **not measurable without the 321-clip dataset**, which was pulled outside the repo (`BUILD_LOG.md:38`) and was not available to this audit.

**Effect on the OOV gate's raw similarity (analytic).** In hybrid, `rawVisual = 0.80·A + 0.20·B` (`Clf.kt:121`). Dropping a word from the shortlist lowers its `B` by ≈ 1.0 (0.985 → ≈ −0.015), so its raw hybrid similarity drops by ≈ **0.20**. `tauSimHybrid = 0.868` is on that scale, so a word with A ≈ 0.85 that falls outside the shortlist scores ≈ 0.68 vs ≈ 0.88 inside it, which is a hard `LOW_SIMILARITY` boundary. Rejection depends on whether the pooled-mean cosine ranks the best-A word in the top 15, which has nothing to do with `tau_sim` calibration.

**Runtime cost of raising `shortlistK` to the full vocabulary.**

| | pairs per query (5 templates/word, 40 words) | MACs per query | pairs at the 20-exemplar cap (40 words) | MACs |
|---|---:|---:|---:|---:|
| `shortlistK = 15` | 75 | 2.88 M | 300 | 11.5 M |
| `shortlistK = 40` | 200 | 7.68 M | 800 | 30.7 M |

Each banded pair is exactly 300 DP cells × 128 MACs = 38 400 MACs. The coarse stage costs 200 templates × 30 × 128 = 0.77 M adds today, and that stays the same (it is also recomputed on every query, `Dtw.kt:76`).

*VM-measured*, from `docs/engineering/02_Technical_Ground_Truth_and_Experiments.md:42` (CPython/NumPy, **not** the phone): 40 words × 5 templates takes 35.33 ms full vs 13.70 ms with top-15, i.e. **+21.6 ms**. Scaling that linearly (*extrapolation, not measured*) gives ≈ 0.18 ms per pair, so 800 pairs ≈ 141 ms vs 300 pairs ≈ 53 ms at the cap. No Kotlin on-phone DTW timing exists in the repo. The only Kotlin figure is the host-JVM test `benchmarkOneHundredWordsFiveTemplatesUnderOneHundredMilliseconds` (`EngineBClassifierTest.kt:104-122`), which asserts < 100 ms for 100 words and prints but does not record the number. For context, the measured on-phone encoder is 317.3 ms median (`BUILD_LOG.md:32`), against an 800 ms end-to-end budget. Full DTW is therefore a small relative cost at 5 takes/word, but the phone number is **unmeasured**.

**Recommendation.** Raise it so that every active word is scored with DTW (`shortlistK >= active.size`, i.e. ≥ 40 for the core vocabulary). Reasons: (1) it is the only configuration for which the Python accuracy/threshold work describes the phone; (2) it removes the artificial 0.413 z-step and the 0.20 raw-sim cliff; (3) extra cost is small next to the encoder. Keep the 15-word shortlist only as an opt-in latency fallback if a real on-phone measurement later shows Engine B is a bottleneck (e.g. `> 100` exemplars/word-vocab combinations at the cap). **This change must ship together with a re-check of the `FLAT_MARGIN` gate (§3.4).**

**Minimal fix for the orchestrator (one line, no test impact).** In `PersonalClassifier.kt:110-113`, pass the vocabulary size:

```kotlin
val scoresB = if (needsB) dtwMatcher.scoreWords(
    queryArticulatory30x128,
    active.associateWith { word -> words.getValue(word).map { it.articulatory30x128 } },
    shortlistK = active.size,
) else emptyMap()
```

`active` is non-empty here (early return at `Clf.kt:92`), so `require(shortlistK > 0)` in `Dtw.kt:69` holds. Do **not** change the default at `Dtw.kt:67` unless `EngineBClassifierTest.benchmarkOneHundredWords…` (default `shortlistK`, 100 words) is also given an explicit `shortlistK = 15`, because it would silently become a 500-pair benchmark. The explicit-15 assertion at `EngineBClassifierTest.kt:82` and the `shortlistK = 1` assertion at `:75` are unaffected.

### 3.2 P0 — Per-clip mean (Kotlin) vs fixed `0.421` (Python)

- Kotlin: `clipMean` is computed over the 29 sampled 88×88 crops (`Enc.kt:47-56`), then `(p/255f − clipMean)/0.165f` (`:63`). `MEAN = 0.421f` is not used by `packTensor`; it is only asserted by `OnnxVisualEncoderTest.kt:19`. The test that exercises `packTensor` feeds a constant image, where the per-clip mean makes every output exactly 0, so it cannot detect a deviation from `(x − 0.421)/0.165`.
- Python: `eval.py:48` and `chk.py:43-44` use the fixed `0.421`. `verify_parity.py:39`, `benchmark_latency.py:30` and `MODEL_RECIPE.md:10,42` also describe the fixed-mean recipe. `chk.py:41-46` claims to check "Android's … preprocessing", but it compares `preprocess_a` to its own re-derivation of the same Python formula, so it **does not exercise Kotlin at all** and will keep passing.
- Timeline from `git log`: Engine B/classifier/gate (including `shortlistK = 15` and the default taus) landed at 19:06, the BUILD_LOG calibration at 21:24, and the per-clip change (`3b72001`) at 22:45. The 321-clip metrics and `tauSimEngineA = 0.840` / `tauSimHybrid = 0.868` therefore describe the **fixed-mean** input, not what the phone now feeds the model.
- Why it matters: with per-clip subtraction the input has a per-clip constant offset of `(0.421 − m_clip)/0.165` removed relative to the Python path. For a clip with mean 0.30 that is a shift of ≈ 0.73 input-std units, which can move the embedding's cosine to the prototypes and therefore the raw `A` score that `tauSimEngineA` thresholds. The sign and size of the effect on the thresholds are **unmeasured**. Enrollment and queries on the phone both use the per-clip path, so within-session ranking stays self-consistent; the stale part is the threshold and the published accuracy.

**Recommendation.** Make Python match the phone (the phone is production, and the commit message says the change is deliberate for venue lighting), then re-run `eval_suite.py` (and `learning_curve_eval.py`) on the 321 clips and re-derive `tauSimEngineA`. If that re-run cannot happen before the demo, revert Kotlin to `(x/255 − 0.421)/0.165` instead, which restores parity with all existing measurements.

**Minimal Python fix (suggestion; not applied).** In `eval.py:44-48`:

```python
def preprocess_a(crops):
    indices = np.floor(np.arange(29) * (len(crops) - 1) / 28.0 + 0.5).astype(int)
    data = crops[indices, 4:92, 4:92].astype(np.float32)
    mean = np.float32(data.astype(np.float64).sum() / (29 * 88 * 88 * 255.0))  # = Enc.kt:56
    return ((data / np.float32(255) - mean) / np.float32(0.165))[None, None]
```

and in `chk.py:43-44` replace `np.float32(0.421)` by the same per-clip `mean` (over the 29 selected frames). Because `mean` is float64 → float32 exactly as in Kotlin, the tensors then match bit-for-bit, which is what `chk.py` claims to verify. The index formula in this snippet is the current Python (half-up) one; see §3.5 for which side should move.

### 3.3 P1 — Hybrid weights and scale in `eval.py`; `tauSimHybrid` provenance

- `eval.py:142,185` fuse `0.65·z(A) + 0.35·z(B)`. Kotlin (`Clf.kt:129`), `slm.py:125` and `lc.py:72` use 0.80/0.20. `BUILD_LOG.md` lists both configurations (42.0/71.6 for 65/35, 39.5/74.1 for 80/20), so the team knows, but `eval_suite.py` cannot reproduce the shipped 80/20 row, and its `hybrid` JSON/markdown is the 65/35 one.
- `eval.py:158-160` calibrates `hybrid` on the **max fused z-score** (`score_scale = "per-clip fused z-score"`). A max z of a 40-word vector is ≥ 1 by construction and is unrelated to the Kotlin gate input `0.80·A + 0.20·B` in `[−1, 1]` (`Clf.kt:121`). `vocab_and_oov_advisor.py:39-40` acknowledges this ("hybrid threshold retained"). No checked-in script computes the raw `0.8A + 0.2B` similarity or calibrates `tauSimHybrid`. The value 0.868 is numerically close to `0.8·0.840 + 0.2·0.990 = 0.870`, which suggests it may have been derived or estimated from the single-engine taus rather than measured. **That is an inference, not a verified provenance.**
- Even once the weights are fixed, the raw hybrid similarity depends on the full-vs-shortlist DTW level of `B` (§3.1): the `0.2·B` term is ≈ 0.197 for a shortlisted word and ≈ −0.003 for a non-shortlisted one.

**Recommendation.** After P0-1 is fixed, add a `hybrid_raw = 0.80·a + 0.20·b` series in `eval.py` and run `calibrate()` on it; use that for `tauSimHybrid`. Keep 0.80/0.20 everywhere and change `eval.py:142,185` to match, or relabel the 65/35 output clearly as non-shipped. (Python-side change; owner = ML-python task.)

### 3.4 P1 — `FLAT_MARGIN` gate is coupled to the shortlist (`Gate.kt:45-55`)

The softmax-mass test uses `exp((sim − top)/0.12)` over **all** `sortedVisualSims` (`Gate.kt:50-54`) and rejects if the top-3 mass is `< 0.08`. As all 40 similarities approach each other the top-3 mass approaches 3/40 = 0.075, so the 0.08 threshold sits right at the "everything looks alike" boundary.

*Analytic example* (B-only mode; top = 0.99; ranks 2–3 at the top; the other 37 words all `d` below the top; shortlist case: 12 shortlisted words at `d`, 25 non-shortlisted words at ≈ 1.0 below the top):

| `d` | top-3 mass, full DTW | top-3 mass, `shortlistK = 15` | Gate (0.08) |
|---:|---:|---:|---|
| 0.003 | 0.077 | 0.204 | full: reject; k=15: pass |
| 0.005 | 0.078 | 0.207 | full: reject; k=15: pass |
| 0.010 | 0.081 | 0.214 | full: marginal pass; k=15: pass |
| 0.020 | 0.087 | 0.228 | pass; pass |
| 0.050 | 0.110 | 0.275 | pass; pass |

So **with shortlist 15 the FLAT_MARGIN softmax test is almost always passed in Engine B mode** (the 25 low-scored words contribute ≈ 2.4e-4 each to the mass sum), whereas full-DTW similarities, which are typically within a few thousandths of each other, put the same test at its threshold. In hybrid mode the raw scale is dominated by A (spread of order 0.05–0.1 × 0.8), so the effect is weaker but still present: non-shortlisted words are down-weighted by `exp(−0.2/0.12) = 0.19` relative to equal-A shortlisted words.

*(These rows assume a uniform tail. They illustrate the mechanism and the size of the threshold sensitivity. They are not predictions of the real reject rate.)*

`tauMinMargin = 0.002` and `tauTop3SoftmaxMass = 0.08` have no Python implementation (`eval.py:94`). The calibrate step explicitly says only `tau_sim` was measured, so BUILD_LOG's "calibrated on 321 real clips" cannot apply to those two from the checked-in tooling. **Whether they were tuned against the shortlist behaviour is not recoverable from the repo.**

**Recommendation.** Ship the P0-1 fix only together with a quick replay of the 321 clips (or the Kotlin JVM equivalent) to count `FLAT_MARGIN` rejections of in-vocab test clips in B-only and Hybrid mode. If B-only `FLAT_MARGIN` false-rejects rise sharply, lower `tauTop3SoftmaxMass` (e.g. toward 0.05) or disable the mass check for `RULES_SAFE_ARTICULATORY_ONLY`; keep `tauMinMargin` as it is. `VsrContracts.kt:13` names Hybrid as the default mode when pretrained weights are allowed, so the hybrid check is the highest priority.

### 3.5 P2 — Frame-index rounding: half-to-even (Kotlin) vs half-up (Python)

- Kotlin `Enc.kt:36` calls `kotlin.math.round(Double)`, which is `Math.rint`: ties go to the even integer. (`roundToInt()` would be half-up; the code does not use it.)
- Python `eval.py:46` is `floor(x + 0.5)` and `chk.py:42` is `(2·i·(n−1) + 28)//56`. Both are half-up, and the comment at `eval.py:45` says "Android's `roundToInt` rounds nonnegative half-integers toward +infinity", which is a description of a function the Kotlin code does not call.
- Ties occur exactly when `i·(n−1) ≡ 14 (mod 28)`, in which case `i(n−1)/28` is an exactly representable half-integer. Enumerating `n = 12..45`, `i = 0..28`: **17 of the 34 clip lengths** contain at least one tie that rounds differently (n = 14, 15, 18, 19, 22, 23, 26, 27, 30, 31, 34, 35, 36, 38, 39, 42, 43). The worst cases are n = 15 and n = 43 with 7 of 29 sampled frames shifted by one source frame; n = 36 has 4; n = 22 has 3. The rest have 1.
- Effect: one source frame earlier on the affected sample slots (ties where `floor(x)` is even). That is a small temporal jitter, not a systematic bias, but it means `chk.py`'s "independent check of all samples" is verifying a different index set than the phone uses. No Kotlin test covers `sampleFrameIndices`.

**Minimal fix.** Either side works; the Kotlin change is the smaller one: in `Enc.kt:36` replace `round(...)` with `floor(i.toDouble() * (frameCount - 1) / (targetFrames - 1) + 0.5)` (or `.roundToInt()`), keeping the `coerceIn`. Changing Kotlin moves the phone toward the Python numbers that were measured, and no Kotlin-side recalibration is needed. If the phone behaviour is kept, `eval.py:46` and `chk.py:42` must switch to `np.rint`/round-half-even.

---

## 4. Lower-priority observations

| ID | Where | Observation | Suggested action |
|---|---|---|---|
| O1 | `Clf.kt:151-162,66-71`; `WordVsrEngineImpl.kt:142-152` | At the 20-exemplar cap, `addExemplar` evicts the oldest non-seed in memory only. `Undo` removes the new exemplar but does not bring the evicted one back, so in-session state (19) differs from the DB (which still holds the evicted one) and from a restart (`loadAll` re-inserts it). Needs ≥ 21 exemplars in one word; 5 seeds + ≥ 16 confirmations of the same word. | Not a demo risk at 5 takes/word. Note for later. |
| O2 | `Clf.kt:118-123` | If some words lack embeddings but others have them, `PRETRAINED_ONLY` mixes raw A and raw B for different words (`a ?: b!!`), and hybrid z-scores `A` over only the words that have it (`:126`). Not reachable when every enrolled word has an embedding. | Keep in mind when a user enrols a word with the encoder unavailable. |
| O3 | `Clf.kt:164-184` vs `loadAll` order | Prototype sums are float32 in exemplar order; reloading from the DB in a different order changes the prototype's last bits (~1e-7). Only a near-tie could flip. | None. |
| O4 | `eval.py:167` vs `Clf.kt:146` | Python float64 vs Kotlin float32 ranking scores. Exact ties are structural (e.g. identical LM probabilities) and are broken by `wordId` in both; non-exact near-ties may flip. | None. |
| O5 | `eval.py:184-185` | The subset "hybrid" re-z-scores over the selected subset and uses 0.65/0.35, so the "Core-25" row in `eval.py` output is not the same as `BUILD_LOG.md`'s 80/20 Core-25 row. | Resolve together with §3.3. |
| O6 | `Dtw.kt:70-82` | The coarse stage re-pools every template's mean on every query (0.77 M adds for 200 templates). It is correct and cheap, but if Engine B latency ever matters, cache it per template. | Optional. |

---

## 5. Prioritised fix list for the orchestrator

All items are suggestions. This audit changed no source file. Item 1 must be paired with item 3. Items 2 and 4 each need a re-run of the 321-clip evaluation.

| Pri | Fix | Where | Effort | Risk if skipped |
|---|---|---|---|---|
| **P0** | Score every active word with DTW: pass `shortlistK = active.size` | `PersonalClassifier.kt:110-113` (snippet in §3.1) | 1 line | The Python-measured accuracy/thresholds do not describe the phone; Engine B degenerates to a ±0.413 z-step on pooled-mean rank. |
| **P0** | Make preprocessing identical: add per-clip mean to `preprocess_a` and `chk.py` (§3.2), re-run eval, re-derive `tauSimEngineA`. If no time, revert `Enc.kt:47-63` to the fixed 0.421. | `ml-python/eval_suite.py:44-48`, `ml-python/check_android_parity.py:43-44` (or `Enc.kt`) | ~5 lines + 1 eval run | Engine A / Hybrid thresholds are calibrated on a different input than the phone sees. The parity checker passes while not testing the phone. |
| **P1** | Re-check `FLAT_MARGIN` (`tauMinMargin`, `tauTop3SoftmaxMass`) against full-DTW similarities on the 321 clips, in Hybrid and B-only | `OovRejectionGate.kt:12-14` | 1 replay | After P0-1, in-vocab clips may be rejected as `FLAT_MARGIN`. |
| **P1** | Fix `eval.py` hybrid to 0.80/0.20; add a raw `0.8A + 0.2B` series and calibrate `tauSimHybrid` on it | `eval_suite.py:142,158-160,185` | ~10 lines | `tauSimHybrid = 0.868` stays unverified. |
| **P2** | Align frame-index rounding: `floor(x + 0.5)` in Kotlin (or half-even in Python) | `OnnxVisualEncoder.kt:36` | 1 line | Up to 7 of 29 sampled frames differ for 17 of 34 clip lengths; `chk.py` checks the wrong indices. |
| P3 | Add a Kotlin unit test pinning `sampleFrameIndices` and the exact `packTensor` output against a small Python-generated golden vector (a non-constant input; the current test uses a constant image) | `OnnxVisualEncoderTest.kt` | small | Regressions in preprocessing stay invisible. |
| P3 | Items O1-O6 | see §4 | — | Minor. |

## 6. How this audit was done and what it does not cover

- Method: line-by-line read of the nine files above; cross-checks against `git log` timestamps and `BUILD_LOG.md`; arithmetic in an inline scratch Python snippet run outside the repo (tie enumeration for `n = 12..45`, DTW cell/MAC counts, the two-level z-score, the softmax-mass table). No repo file was written other than this document and the task report.
- Not covered: no Gradle or Python test suites were run; the 321-clip dataset and the ONNX models were not available (no model binaries are in git); no on-phone latency or accuracy was measured; nothing here has been checked against `RMX3392`. Anything stated as a rate (reject rate, accuracy change) is therefore deliberately left unquantified.
- Out of scope: the extractor that produces the 128-D articulatory sequence (`clip.articulatorySeq`) and the 96×96 mouth crops. Python reads those from the recorder's `art128.bin` / `crops96.bin`, which were written by the phone's own code, so they are not a Python-vs-Kotlin implementation pair.
