"""Evaluate recorder clips without using enrollment clips as test data."""
import argparse
from collections import Counter, defaultdict
import json
from pathlib import Path
from time import perf_counter

import numpy as np

DEFAULT_VOCAB = Path(__file__).resolve().parent.parent / "docs/engineering/scripts/icu_vocab_v1.json"
SPLITS = ("train", "test", "oov")
PHOTOMETRIC_MODES = ("clip_meanshift", "fixed_0421")
# Shipped PersonalClassifier fusion: 0.80 * z(A) + 0.20 * z(B) for ranking, and
# 0.80 * A + 0.20 * B on raw similarities for OOV rejection.
HYBRID_WEIGHTS = (0.80, 0.20)


def load_clips(root, user):
    """Load and validate the recorder's two raw files for each clip."""
    result = {split: [] for split in SPLITS}
    for split in SPLITS:
        directory = Path(root) / user / split
        if not directory.exists():
            continue
        for folder in sorted(p for p in directory.iterdir() if p.is_dir()):
            with (folder / "meta.json").open(encoding="utf-8") as f:
                meta = json.load(f)
            n = meta["frame_count"]
            if (meta["user_id"] != user or meta["split"] != split or n < 1
                    or meta.get("roi_size", 96) != 96 or meta.get("articulatory_dim", 128) != 128):
                raise ValueError(f"Invalid recording metadata: {folder}")
            crops = np.fromfile(folder / "crops96.bin", dtype=np.uint8)
            art = np.fromfile(folder / "art128.bin", dtype="<f4")
            if crops.size != n * 96 * 96 or art.size != n * 128:
                raise ValueError(f"Invalid recording byte count: {folder}")
            if not np.isfinite(art).all():
                raise ValueError(f"Non-finite articulatory features: {folder}")
            result[split].append({"meta": meta, "crops": crops.reshape(n, 96, 96),
                                  "art": art.reshape(n, 128)})
    return result


def normalize(x, axis=-1):
    norm = np.linalg.norm(x, axis=axis, keepdims=True)
    return np.divide(x, norm, out=np.zeros_like(x), where=norm > 0)


def preprocess_a(crops, photometric_mode="clip_meanshift"):
    """Mirror OnnxVisualPreprocessor.packTensor.

    clip_meanshift (shipped): subtract the per-clip mean of the 29 sampled 88x88
    crops (float64 accumulation, rounded to float32 like Kotlin), divide by 0.165.
    fixed_0421: legacy fixed-mean baseline, kept only to reproduce older results.
    """
    if photometric_mode not in PHOTOMETRIC_MODES:
        raise ValueError(f"photometric_mode must be one of {PHOTOMETRIC_MODES}")
    # Android's roundToInt rounds nonnegative half-integers toward +infinity.
    if len(crops) == 1:
        indices = np.zeros(29, dtype=int)
    else:
        indices = np.floor(np.arange(29) * (len(crops) - 1) / 28.0 + 0.5).astype(int)
    cropped = crops[indices, 4:92, 4:92].astype(np.float32)
    if photometric_mode == "fixed_0421":
        mean = np.float32(0.421)
    else:
        mean = np.float32(cropped.astype(np.float64).sum() / (29.0 * 88.0 * 88.0 * 255.0))
    return ((cropped / np.float32(255.0) - mean) / np.float32(0.165))[None, None]


def resample_b(art):
    positions = np.linspace(0, len(art) - 1, 30)
    lo = np.floor(positions).astype(int)
    hi = np.minimum(lo + 1, len(art) - 1)
    fraction = (positions - lo).astype(np.float32)[:, None]
    return normalize(art[lo] * (1 - fraction) + art[hi] * fraction)


def dtw_similarity(a, b):
    distances = 1.0 - np.clip(a @ b.T, -1.0, 1.0)
    previous = np.full(31, np.inf)
    previous[0] = 0.0
    for i in range(1, 31):
        current = np.full(31, np.inf)
        for j in range(max(1, i - 5), min(30, i + 5) + 1):
            current[j] = distances[i - 1, j - 1] + min(previous[j], current[j - 1], previous[j - 1])
        previous = current
    return float(1.0 - previous[30] / 60.0)


def zscore(scores):
    std = scores.std()
    return (scores - scores.mean()) / std if std > 1e-12 else np.zeros_like(scores)


def calibrate(test_scores, oov_scores):
    if not test_scores or not oov_scores:
        return {"status": "untested", "reason": "Both test and oov clips are required."}
    # Reject iff max score < tau. nextafter includes the possibility of rejecting
    # samples equal to a measured score without changing the comparison rule.
    values = sorted(set(test_scores + oov_scores))
    candidates = values + [float(np.nextafter(v, np.inf)) for v in values]
    feasible = []
    for tau in candidates:
        false_reject = sum(s < tau for s in test_scores) / len(test_scores)
        reject = sum(s < tau for s in oov_scores) / len(oov_scores)
        if false_reject <= 0.10:
            feasible.append((reject, -false_reject, -tau, tau))
    reject, neg_false, _, tau = max(feasible)
    return {"status": "tested", "OovThresholds": {"tau_sim": tau},
            "comparison": "reject when max score < tau_sim",
            "in_vocab_false_reject_rate": -neg_false, "oov_rejection_rate": reject,
            "test_count": len(test_scores), "oov_count": len(oov_scores),
            "note": "Only tau_sim is calibrated; no margin or duration threshold was measured."}


def hybrid_fuse(a_scores, b_scores):
    """Ranking fusion used by PersonalClassifier: 0.80 * z(A) + 0.20 * z(B)."""
    return HYBRID_WEIGHTS[0] * zscore(a_scores) + HYBRID_WEIGHTS[1] * zscore(b_scores)


def evaluate(recordings, vocab, subset_size=25, onnx=None, photometric_mode="clip_meanshift"):
    if subset_size < 1:
        raise ValueError("subset-size must be positive")
    if photometric_mode not in PHOTOMETRIC_MODES:
        raise ValueError(f"photometric_mode must be one of {PHOTOMETRIC_MODES}")
    train = recordings["train"]
    if not train:
        raise ValueError("No train clips found; enrollment is required.")
    words = sorted({c["meta"]["word_id"] for c in train})
    unknown = sorted({c["meta"]["word_id"] for c in recordings["test"]} - set(words))
    if unknown:
        raise ValueError("Test words missing from train: " + ", ".join(unknown))
    session = None
    if onnx is not None:
        import onnxruntime as ort
        session = ort.InferenceSession(str(onnx), providers=["CPUExecutionProvider"])

    def embedding(clip):
        value = np.asarray(session.run(["embedding"], {"video": preprocess_a(clip["crops"], photometric_mode)})[0], dtype=np.float32)
        if value.shape != (1, 768) or not np.isfinite(value).all():
            raise ValueError("ONNX embedding must be finite with shape (1, 768)")
        return normalize(value)[0]

    templates = defaultdict(list)
    embeddings = defaultdict(list)
    for clip in train:
        word = clip["meta"]["word_id"]
        templates[word].append(resample_b(clip["art"]))
        if session is not None:
            embeddings[word].append(embedding(clip))
    if session is not None:
        exemplars = {w: np.stack(embeddings[w]) for w in words}
        prototypes = {w: normalize(exemplars[w].mean(axis=0)) for w in words}
    names = ["engine_b"] if session is None else ["engine_a", "engine_b", "hybrid"]
    rows = {name: {"test": [], "oov": []} for name in names}
    for split in ("test", "oov"):
        for clip in recordings[split]:
            start = perf_counter()
            b = resample_b(clip["art"])
            b_scores = np.array([max(dtw_similarity(b, t) for t in templates[w]) for w in words])
            b_ms = (perf_counter() - start) * 1000
            if session is not None:
                start = perf_counter()
                a = embedding(clip)
                a_scores = np.array([0.6 * float(prototypes[w] @ a) + 0.4 * float(np.max(exemplars[w] @ a)) for w in words])
                a_ms = (perf_counter() - start) * 1000
                start = perf_counter()
                fused = hybrid_fuse(a_scores, b_scores)
                raw_hybrid = HYBRID_WEIGHTS[0] * a_scores + HYBRID_WEIGHTS[1] * b_scores
                fusion_ms = (perf_counter() - start) * 1000
                scores_by_name = {"engine_a": (a_scores, a_ms), "engine_b": (b_scores, b_ms),
                                  "hybrid": (fused, a_ms + b_ms + fusion_ms)}
            else:
                scores_by_name = {"engine_b": (b_scores, b_ms)}
            for name, (scores, latency) in scores_by_name.items():
                row = {"word": clip["meta"]["word_id"], "scores": scores, "latency_ms": latency}
                if name == "hybrid":
                    row["components"] = (a_scores, b_scores)
                    row["raw_similarity"] = raw_hybrid
                rows[name][split].append(row)
    pairs = {frozenset(pair) for pair in vocab.get("viseme_collision_pairs_core_40", [])}
    results = {}
    for name in names:
        test = rows[name]["test"]
        oov = rows[name]["oov"]
        # Kotlin rejects on the max raw visual similarity; for the hybrid that is
        # 0.80 * A + 0.20 * B, not the per-clip fused z-score used for ranking.
        key = "raw_similarity" if name == "hybrid" else "scores"
        calibration = calibrate([float(np.max(r[key])) for r in test],
                                [float(np.max(r[key])) for r in oov])
        calibration["score_scale"] = "similarity"
        if name == "hybrid":
            calibration["hybrid_weights"] = list(HYBRID_WEIGHTS)
        if not test:
            results[name] = {"status": "untested", "reason": "No fresh test clips.", "oov_calibration": calibration}
            continue
        per_word = defaultdict(list)
        confusions = Counter()
        for row in test:
            order = np.argsort(-row["scores"], kind="stable")
            ranking = [words[i] for i in order]
            target = row["word"]
            own = row["scores"][words.index(target)]
            other = max((row["scores"][i] for i, w in enumerate(words) if w != target), default=own)
            per_word[target].append((int(ranking[0] == target), int(target in ranking[:3]), float(own - other)))
            if ranking[0] != target:
                confusions[(target, ranking[0])] += 1
        stats = {w: {"count": len(v), "top1_accuracy": float(np.mean([x[0] for x in v])),
                     "top3_recall": float(np.mean([x[1] for x in v])),
                     "mean_margin": float(np.mean([x[2] for x in v]))} for w, v in per_word.items()}
        selected = sorted(stats, key=lambda w: (-stats[w]["top3_recall"], -stats[w]["mean_margin"], w))[:subset_size]
        selected_indices = [words.index(w) for w in selected]
        subset_rows = [r for r in test if r["word"] in selected]
        subset_top1 = subset_top3 = 0
        for row in subset_rows:
            if name == "hybrid":
                a_subset, b_subset = (component[selected_indices] for component in row["components"])
                subset_scores = hybrid_fuse(a_subset, b_subset)
            else:
                subset_scores = row["scores"][selected_indices]
            order = sorted(range(len(selected)), key=lambda i: (-subset_scores[i], selected[i]))
            ranking = [selected[i] for i in order]
            subset_top1 += ranking[0] == row["word"]
            subset_top3 += row["word"] in ranking[:3]
        results[name] = {
            "status": "tested", "test_count": len(test),
            "top1_accuracy": sum(x[0] for v in per_word.values() for x in v) / len(test),
            "top3_recall": sum(x[1] for v in per_word.values() for x in v) / len(test),
            "mean_inference_latency_ms": float(np.mean([r["latency_ms"] for r in test])),
            "per_word": stats,
            "confusion_pairs": [{"actual": a, "predicted": b, "count": count,
                                 "viseme_collision": frozenset((a, b)) in pairs}
                                for (a, b), count in sorted(confusions.items(), key=lambda x: (-x[1], x[0]))],
            "subset": {"words": selected, "test_count": len(subset_rows),
                       "top1_accuracy": subset_top1 / len(subset_rows), "top3_recall": subset_top3 / len(subset_rows),
                       "note": "Selected and evaluated on the same test clips; optimistic exploratory estimate, not independent validation."},
            "oov_calibration": calibration}
    return {"user": train[0]["meta"]["user_id"], "enrolled_words": words,
            "photometric_mode": photometric_mode, "hybrid_weights": list(HYBRID_WEIGHTS),
            "split_counts": {s: len(recordings[s]) for s in SPLITS}, "engines": results}


def markdown(report):
    lines = ["| Engine | Test | Top-1 | Top-3 | Mean latency (ms) | OOV calibration |",
             "|---|---|---:|---:|---:|---|"]
    for name, result in report["engines"].items():
        cal = result["oov_calibration"]
        oov = (f"rejection {cal['oov_rejection_rate']:.1%}, false reject {cal['in_vocab_false_reject_rate']:.1%}, tau {cal['OovThresholds']['tau_sim']:.6g}"
               if cal["status"] == "tested" else "untested")
        if result["status"] == "tested":
            lines.append(f"| {name} | {result['test_count']} | {result['top1_accuracy']:.1%} | {result['top3_recall']:.1%} | {result['mean_inference_latency_ms']:.2f} | {oov} |")
        else:
            lines.append(f"| {name} | untested | untested | untested | untested | {oov} |")
    for name, result in report["engines"].items():
        if result["status"] == "tested":
            sub = result["subset"]
            lines.append(f"\n{name} exploratory subset ({', '.join(sub['words'])}): Top-1 {sub['top1_accuracy']:.1%}, Top-3 {sub['top3_recall']:.1%}. {sub['note']}")
    return "\n".join(lines)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--recordings", required=True, type=Path)
    parser.add_argument("--user", required=True)
    parser.add_argument("--onnx", type=Path)
    parser.add_argument("--vocab", type=Path, default=DEFAULT_VOCAB)
    parser.add_argument("--out", type=Path)
    parser.add_argument("--subset-size", type=int, default=25)
    parser.add_argument("--photometric-mode", choices=PHOTOMETRIC_MODES, default="clip_meanshift",
                        help="clip_meanshift matches shipped Android; fixed_0421 reproduces the old baseline")
    args = parser.parse_args(argv)
    with args.vocab.open(encoding="utf-8") as f:
        vocab = json.load(f)
    report = evaluate(load_clips(args.recordings, args.user), vocab, args.subset_size, args.onnx, args.photometric_mode)
    print(markdown(report))
    if args.out:
        args.out.write_text(json.dumps(report, indent=2, allow_nan=False) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
