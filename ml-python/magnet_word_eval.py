"""Compare fixed-mean, brightness-only, and ridge/T-Norm recorder recognition.

No LM or vocabulary selection is applied. Ridge and T-Norm fit Train only;
OOV thresholds are retrospective operating points, not independent validation.
"""
import argparse
from collections import Counter
import json
from pathlib import Path

import numpy as np

from eval_suite import dtw_similarity, load_clips, normalize, preprocess_a, resample_b, zscore

VARIANTS = ("baseline_fixed_0421", "brightness_only", "brightness_plus_ridge_b_tnorm",
            "engine_a_brightness", "engine_b_raw", "engine_b_tnorm")
LAMBDAS = (0.02, 0.05, 0.10, 0.25, 0.50)
TRACKED_ATTRACTORS = ("pain", "family", "throat")


def preprocess_brightness(crops):
    """Android's sampled 29-frame, centre-88 crop mean (not the 96px border)."""
    indices = np.floor(np.arange(29) * (len(crops) - 1) / 28.0 + 0.5).astype(int)
    sampled = crops[indices, 4:92, 4:92]
    mean = np.float32(sampled.mean(dtype=np.float64) / 255.0)
    data = sampled.astype(np.float32)
    data /= np.float32(255)
    data -= mean
    data /= np.float32(0.165)
    return data[None, None]


def embed(session, crops, brightness):
    tensor = preprocess_brightness(crops) if brightness else preprocess_a(crops, photometric_mode="fixed_0421")
    value = np.asarray(session.run(["embedding"], {"video": tensor})[0], dtype=np.float32)
    if value.shape != (1, 768) or not np.isfinite(value).all():
        raise ValueError("ONNX embedding must be finite with shape (1, 768)")
    return normalize(value)[0]


def fit_ridge(train_embeddings, train_labels, words):
    """Cosine-kernel ridge; exact LOOCV without N separate matrix inversions.

    Maximize Train LOO Top-1, then minimize LOO squared error, then lambda.
    A singleton class stays in the output vocabulary when its only take is left
    out; it has no positive examples in that fold. No held-out labels enter here.
    """
    x = np.asarray(train_embeddings, dtype=np.float64)
    y = np.asarray([[float(label == word) for word in words] for label in train_labels])
    kernel = x @ x.T
    eigenvalues, vectors = np.linalg.eigh(kernel)
    projected = vectors.T @ y
    trials = []
    coefficients = []
    for lam in LAMBDAS:
        inverse_eigenvalues = 1.0 / (eigenvalues + lam)
        alpha = (vectors * inverse_eigenvalues) @ projected
        inverse_diagonal = (vectors * vectors) @ inverse_eigenvalues
        loo = y - alpha / inverse_diagonal[:, None]
        correct = int(np.sum(np.argmax(loo, axis=1) == np.argmax(y, axis=1)))
        mse = float(np.mean((loo - y) ** 2))
        trials.append({"lambda": lam, "top1_correct": correct, "train_clips": len(x),
                       "top1_accuracy": correct / len(x), "mean_squared_error": mse})
        coefficients.append(alpha)
    best = min(range(len(trials)), key=lambda i: (-trials[i]["top1_correct"],
                                                trials[i]["mean_squared_error"], LAMBDAS[i]))
    return coefficients[best], LAMBDAS[best], trials


def fit_b_tnorm(templates, train_labels, words):
    """Per-word max-impostor mean/std from other-word Train queries only.

    Each impostor query contributes its maximum DTW similarity over ALL Train
    takes of the target word, so unequal take counts need no rectangular reshape.
    Zero-variance cohorts use a 1e-8 standard-deviation floor.
    """
    pairwise = np.zeros((len(templates), len(templates)), dtype=np.float64)
    for i, query in enumerate(templates):
        for j in range(i):
            if train_labels[i] != train_labels[j]:
                pairwise[i, j] = pairwise[j, i] = dtw_similarity(query, templates[j])
    labels = np.asarray(train_labels)
    means, deviations, details = [], [], {}
    for word in words:
        impostors = pairwise[labels != word][:, labels == word].max(axis=1)
        mean = float(impostors.mean())
        std = float(impostors.std())
        means.append(mean)
        deviations.append(max(std, 1e-8))
        details[word] = {"impostor_clips": len(impostors), "mean": mean,
                         "std": std, "effective_std": max(std, 1e-8)}
    return np.asarray(means), np.asarray(deviations), details


def oov_operating_point(test_maxima, oov_maxima):
    """Best rejection with Test FR <= 10.5%; reject iff max(score) < tau."""
    if not len(test_maxima) or not len(oov_maxima):
        return None
    test = np.sort(test_maxima)
    oov = np.sort(oov_maxima)
    values = np.unique(np.concatenate((test, oov)))
    candidates = np.unique(np.concatenate((values, np.nextafter(values, np.inf))))
    fr = np.searchsorted(test, candidates, side="left") / len(test)
    rejected = np.searchsorted(oov, candidates, side="left") / len(oov)
    feasible = np.flatnonzero(fr <= 0.105)
    best = min(feasible, key=lambda i: (-rejected[i], fr[i], candidates[i]))
    return {"reject_rate": float(rejected[best]), "tau": float(candidates[best]),
            "test_fr": float(fr[best]), "oov_clips": len(oov), "test_clips": len(test),
            "comparison": "reject when max ranking score < tau"}


def brightness_stats(recordings, words):
    stats = {word: {} for word in words}
    for split in ("train", "test"):
        means = {word: [] for word in words}
        for clip in recordings[split]:
            means[clip["meta"]["word_id"]].append(float(clip["crops"][:, 4:92, 4:92].mean()))
        for word in words:
            stats[word][split + "_clips"] = len(means[word])
            stats[word][split + "_mean_brightness"] = float(np.mean(means[word])) if means[word] else None
    for item in stats.values():
        item["brightness_shift"] = (item["test_mean_brightness"] - item["train_mean_brightness"]
                                    if item["test_clips"] else None)
    return stats


def summarize(words, test_labels, test_scores, oov_scores, stats, status="tested", best_lambda=None):
    available = test_scores is not None
    per_word = {word: dict(item, top1_correct=0 if available else None,
                           top3_correct=0 if available else None,
                           top1_accuracy=None, top3_accuracy=None) for word, item in stats.items()}
    attractors = Counter()
    top1 = top3 = 0
    if available:
        for label, scores in zip(test_labels, test_scores):
            order = np.argsort(-scores, kind="stable")
            predicted = words[order[0]]
            hit1 = int(predicted == label)
            hit3 = int(label in [words[i] for i in order[:3]])
            top1 += hit1
            top3 += hit3
            per_word[label]["top1_correct"] += hit1
            per_word[label]["top3_correct"] += hit3
            if not hit1:
                attractors[predicted] += 1
        for item in per_word.values():
            if item["test_clips"]:
                item["top1_accuracy"] = item["top1_correct"] / item["test_clips"]
                item["top3_accuracy"] = item["top3_correct"] / item["test_clips"]
    n = len(test_labels)
    return {"status": status if not available or n else "no_test_clips",
            "test_clips": n, "top1_correct": top1 if available else None,
            "top3_correct": top3 if available else None,
            "top1_accuracy": top1 / n if available and n else None,
            "top3_accuracy": top3 / n if available and n else None,
            "oov_reject_at_10pct_fr": (oov_operating_point(
                [float(np.max(s)) for s in test_scores],
                [float(np.max(s)) for s in oov_scores]) if available else None),
            "top_false_positive_attractors": [
                {"word": word, "count": count} for word, count in
                sorted(attractors.items(), key=lambda item: (-item[1], item[0]))[:10]],
            "tracked_attractors": {word: attractors[word] if available else None
                                   for word in TRACKED_ATTRACTORS if word in words},
            "per_word_accuracy": per_word, "ridge_loocv_best_lambda": best_lambda,
            "deltas_vs_baseline": None}


def add_deltas(results):
    baseline = results[VARIANTS[0]]
    for result in results.values():
        if result["top1_accuracy"] is None or baseline["top1_accuracy"] is None:
            continue
        delta = {}
        for metric in ("top1", "top3"):
            points = 100 * (result[metric + "_accuracy"] - baseline[metric + "_accuracy"])
            delta[metric + "_delta_pts"] = points
            delta[metric + "_delta_display"] = f"{points:+.1f} pts"
        result["deltas_vs_baseline"] = delta


def evaluate(recordings, onnx=None, *, session=None):
    train = recordings["train"]
    if not train:
        raise ValueError("No train clips found; enrollment is required.")
    labels = [clip["meta"]["word_id"] for clip in train]
    words = sorted(set(labels))
    missing = sorted({clip["meta"]["word_id"] for clip in recordings["test"]} - set(words))
    if missing:
        raise ValueError("Test words missing from train: " + ", ".join(missing))
    if session is None and onnx is not None:
        import onnxruntime as ort
        session = ort.InferenceSession(str(onnx), providers=["CPUExecutionProvider"])
    groups = [np.flatnonzero(np.asarray(labels) == word) for word in words]
    templates = [resample_b(clip["art"]) for clip in train]
    b_norm = fit_b_tnorm(templates, labels, words) if len(words) > 1 else None
    fixed = bright = prototypes_fixed = prototypes_bright = alpha = None
    best_lambda = None
    ridge_weights = None
    trials = []
    if session is not None:
        fixed = np.stack([embed(session, clip["crops"], False) for clip in train])
        bright = np.stack([embed(session, clip["crops"], True) for clip in train])
        prototypes_fixed = np.stack([normalize(fixed[g].mean(axis=0)) for g in groups])
        prototypes_bright = np.stack([normalize(bright[g].mean(axis=0)) for g in groups])
        if len(train) > 1:
            alpha, best_lambda, trials = fit_ridge(bright, labels, words)
            ridge_weights = bright.astype(np.float64).T @ alpha

    # Fit is complete before querying any Test/OOV clip. Labels below affect metrics only.
    rows = {name: {"test": [], "oov": []} for name in VARIANTS}
    for split in ("test", "oov"):
        for clip in recordings[split]:
            query_b = resample_b(clip["art"])
            similarities = np.asarray([dtw_similarity(query_b, t) for t in templates])
            b = np.asarray([similarities[g].max() for g in groups])
            scores = {"engine_b_raw": b}
            if b_norm is not None:
                bt = (b - b_norm[0]) / b_norm[1]
                scores["engine_b_tnorm"] = bt
            if session is not None:
                q_fixed = embed(session, clip["crops"], False)
                q_bright = embed(session, clip["crops"], True)
                a_fixed = 0.6 * np.clip(prototypes_fixed @ q_fixed, -1, 1) + 0.4 * np.asarray([
                    np.clip(fixed[g] @ q_fixed, -1, 1).max() for g in groups])
                a = 0.6 * np.clip(prototypes_bright @ q_bright, -1, 1) + 0.4 * np.asarray([
                    np.clip(bright[g] @ q_bright, -1, 1).max() for g in groups])
                scores["engine_a_brightness"] = a
                scores[VARIANTS[0]] = 0.8 * zscore(a_fixed) + 0.2 * zscore(b)
                scores[VARIANTS[1]] = 0.8 * zscore(a) + 0.2 * zscore(b)
                if alpha is not None and b_norm is not None:
                    ridge = q_bright @ ridge_weights
                    scores[VARIANTS[2]] = 0.4 * zscore(a) + 0.4 * zscore(ridge) + 0.2 * zscore(bt)
            for name, value in scores.items():
                rows[name][split].append(value)

    stats = brightness_stats(recordings, words)
    test_labels = [clip["meta"]["word_id"] for clip in recordings["test"]]
    results = {}
    for name in VARIANTS:
        status = "tested"
        if session is None and name not in ("engine_b_raw", "engine_b_tnorm"):
            status = "skipped_no_onnx"
        elif b_norm is None and name in ("engine_b_tnorm", VARIANTS[2]):
            status = "skipped_insufficient_train_impostors"
        elif name == VARIANTS[2] and alpha is None:
            status = "skipped_insufficient_train_for_loocv"
        results[name] = summarize(words, test_labels,
                                  rows[name]["test"] if status == "tested" else None,
                                  rows[name]["oov"], stats, status,
                                  best_lambda if name == VARIANTS[2] else None)
    add_deltas(results)
    return {"status": "tested" if session is not None else "skipped_no_onnx",
            "user": train[0]["meta"]["user_id"], "enrolled_words": words,
            "split_counts": {split: len(recordings[split]) for split in ("train", "test", "oov")},
            "engine_a_status": "tested" if session is not None else "skipped_no_onnx",
            "ridge_loocv_best_lambda": best_lambda, "ridge_loocv": trials,
            "engine_b_tnorm_train_cohorts": b_norm[2] if b_norm is not None else None,
            "method": {"ridge": "Cosine kernel K=X X^T on L2 embeddings; (K+lambda I)^-1 Y. Train-only exact LOOCV: max Top-1, then min MSE, then min lambda.",
                       "b_tnorm": "Per-word Train other-word query maxima over target exemplars; population std floor 1e-8.",
                       "brightness": "Engine A uses sampled centre-88 clip mean; reported brightness is equal-clip mean of all centre-88 frames, uint8 units (0..255).",
                       "oov": "Retrospective best reject rate at Test FR <= 10.5%, on max ranking scores (fused per-query z scores for hybrids). Test/OOV never tune ridge or T-Norm.",
                       "ranking": "All enrolled words, no LM; alphabetical tie break; accuracies are fractions, deltas are percentage points."},
            "results": results}


def markdown(report):
    lines = ["# Magnet-word comparison", "", "Status: " + report["status"], "",
             "| Configuration | Status | Test | Top-1 | Top-3 | Delta Top-1 / Top-3 | OOV reject / Test FR / tau | Ridge lambda |",
             "|---|---|---:|---:|---:|---|---|---:|"]
    for name, result in report["results"].items():
        n = result["test_clips"]
        accuracy = [f"{result[key + '_correct']}/{n} ({result[key + '_accuracy']:.1%})"
                    if result[key + '_accuracy'] is not None else "n/a" for key in ("top1", "top3")]
        delta = result["deltas_vs_baseline"]
        delta_text = " / ".join(delta[key + "_delta_display"] for key in ("top1", "top3")) if delta else "n/a"
        cal = result["oov_reject_at_10pct_fr"]
        oov = (f"{cal['reject_rate']:.1%} / {cal['test_fr']:.1%} / {cal['tau']:.17g} (n={cal['oov_clips']})"
               if cal else "n/a")
        lines.append(f"| {name} | {result['status']} | {n} | {accuracy[0]} | {accuracy[1]} | {delta_text} | {oov} | {result['ridge_loocv_best_lambda'] or 'n/a'} |")
    lines += ["", "## False-positive attractors (wrong Test Top-1 only)"]
    for name, result in report["results"].items():
        counts = ", ".join(f"{item['word']}: {item['count']}" for item in result["top_false_positive_attractors"]) or "none"
        tracked = ", ".join(f"{word}: {count}" for word, count in result["tracked_attractors"].items()) or "not enrolled"
        lines.append(f"- {name}: {counts}; tracked: {tracked}.")
    lines += ["", "## Per-word accuracy and brightness shift",
              "Brightness units: uint8 (0..255); shift = Test mean - Train mean.", "",
              "| Configuration | Word | Train takes | Test | Top-1 | Top-3 | Train mean | Test mean | Shift |",
              "|---|---|---:|---:|---|---|---:|---:|---:|"]
    for name, result in report["results"].items():
        for word, item in result["per_word_accuracy"].items():
            accuracy = [f"{item[key + '_correct']}/{item['test_clips']} ({item[key + '_accuracy']:.1%})"
                        if item[key + '_accuracy'] is not None else "n/a" for key in ("top1", "top3")]
            brightness = [f"{item[key]:+.3f}" if item[key] is not None else "n/a"
                          for key in ("train_mean_brightness", "test_mean_brightness", "brightness_shift")]
            lines.append(f"| {name} | {word} | {item['train_clips']} | {item['test_clips']} | {accuracy[0]} | {accuracy[1]} | {' | '.join(brightness)} |")
    lines += ["", "## Method"]
    lines.extend("- " + note for note in report["method"].values())
    return "\n".join(lines) + "\n"


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--recordings", required=True, type=Path)
    parser.add_argument("--user", required=True)
    parser.add_argument("--out-json", required=True, type=Path)
    parser.add_argument("--out-md", required=True, type=Path)
    parser.add_argument("--onnx", type=Path)
    args = parser.parse_args(argv)
    report = evaluate(load_clips(args.recordings, args.user), onnx=args.onnx)
    for path in (args.out_json, args.out_md):
        path.parent.mkdir(parents=True, exist_ok=True)
    args.out_json.write_text(json.dumps(report, indent=2, allow_nan=False) + "\n", encoding="utf-8")
    text = markdown(report)
    args.out_md.write_text(text, encoding="utf-8")
    print(text, end="")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
