"""Measure personalization on held-out recorder clips at successive enrollment sizes."""
import argparse
from collections import defaultdict
import json
from pathlib import Path
import re

import numpy as np

from eval_suite import load_clips, preprocess_a, resample_b, dtw_similarity, normalize, zscore


def enroll(train, k):
    """Select up to k training clips per word, independently of held-out data."""
    grouped = defaultdict(list)
    for clip in train:
        grouped[clip["meta"]["word_id"]].append(clip)
    return {word: sorted(clips, key=lambda c: (c["meta"].get("rep", 0),
                                               c["meta"].get("clip_id", "")))[:k]
            for word, clips in sorted(grouped.items())}


def evaluate(recordings, max_k=5, onnx=None, user=None):
    if max_k < 1:
        raise ValueError("max-k must be positive")
    train, test = recordings["train"], recordings["test"]
    grouped = enroll(train, len(train))
    max_reps = max((len(clips) for clips in grouped.values()), default=0)
    report = {"user": user, "status": "insufficient_data", "max_train_reps_per_word": max_reps,
              "train_count": len(train), "test_count": len(test), "engines": {}}
    if not test or max_reps < 2:
        report["reason"] = "Held-out test clips and at least two training takes for a word are required."
        return report
    words = sorted(grouped)
    unknown = sorted({clip["meta"]["word_id"] for clip in test} - set(words))
    if unknown:
        raise ValueError("Test words missing from train: " + ", ".join(unknown))
    session = None
    if onnx is not None:
        import onnxruntime as ort
        session = ort.InferenceSession(str(onnx), providers=["CPUExecutionProvider"])

    def embedding(clip):
        value = np.asarray(session.run(["embedding"], {"video": preprocess_a(clip["crops"])})[0], dtype=np.float32)
        if value.shape != (1, 768) or not np.isfinite(value).all():
            raise ValueError("ONNX embedding must be finite with shape (1, 768)")
        return normalize(value)[0]

    limit = min(max_k, max_reps)
    templates = {w: [resample_b(c["art"]) for c in clips[:limit]] for w, clips in grouped.items()}
    test_b = [resample_b(c["art"]) for c in test]
    # Compute each pair once; [:k] keeps every word, using fewer takes when necessary.
    similarities = [{w: [dtw_similarity(query, t) for t in templates[w]] for w in words}
                    for query in test_b]
    if session is not None:
        exemplars = {w: np.stack([embedding(c) for c in clips[:limit]]) for w, clips in grouped.items()}
        test_a = [embedding(c) for c in test]
    names = ["engine_b"] if session is None else ["engine_a", "engine_b", "hybrid"]
    curves = {name: [] for name in names}
    ranks = {name: [[] for _ in test] for name in names}
    for k in range(1, limit + 1):
        if session is not None:
            enrolled_a = {w: exemplars[w][:k] for w in words}
            prototypes = {w: normalize(enrolled_a[w].mean(axis=0)) for w in words}
        for i, clip in enumerate(test):
            b_scores = np.array([max(similarities[i][w][:k]) for w in words])
            scores = {"engine_b": b_scores}
            if session is not None:
                a = test_a[i]
                a_scores = np.array([0.6 * float(prototypes[w] @ a) +
                                     0.4 * float(np.max(enrolled_a[w] @ a)) for w in words])
                scores.update(engine_a=a_scores, hybrid=0.80 * zscore(a_scores) + 0.20 * zscore(b_scores))
            target = words.index(clip["meta"]["word_id"])
            for name, values in scores.items():
                order = np.argsort(-values, kind="stable")
                ranks[name][i].append(int(np.flatnonzero(order == target)[0]) + 1)
        for name in names:
            current = [trajectory[-1] for trajectory in ranks[name]]
            curves[name].append({"k": k, "top1_accuracy": sum(r == 1 for r in current) / len(current),
                                 "top3_recall": sum(r <= 3 for r in current) / len(current),
                                 "mean_true_rank": sum(current) / len(current)})
    for name in names:
        hard_words = sorted({test[i]["meta"]["word_id"] for i, trajectory in enumerate(ranks[name])
                             if trajectory[0] > 1})
        recovery = []
        for word in hard_words:
            clips = []
            for i, clip in enumerate(test):
                if clip["meta"]["word_id"] != word:
                    continue
                trajectory = ranks[name][i]
                clips.append({"clip_id": clip["meta"].get("clip_id", str(i)), "ranks": trajectory,
                              "recovered_top1": trajectory[0] > 1 and 1 in trajectory[1:],
                              "recovered_top3": trajectory[0] > 3 and any(r <= 3 for r in trajectory[1:])})
            recovery.append({"word": word, "clips": clips})
        report["engines"][name] = {"curve": curves[name], "hard_words": recovery}
    report["status"] = "tested"
    return report


def markdown(report):
    lines = ["# Personalization learning curve", "", f"Status: {report['status']}"]
    if report["status"] != "tested":
        lines.append(report["reason"])
    for name, result in report["engines"].items():
        lines += ["", f"## {name}", "", "| Up to takes / word | Top-1 | Top-3 | Mean true rank |",
                  "|---:|---:|---:|---:|"]
        for row in result["curve"]:
            lines.append(f"| {row['k']} | {row['top1_accuracy']:.1%} | {row['top3_recall']:.1%} | {row['mean_true_rank']:.2f} |")
        lines += ["", "### Hard-word recovery", "", "| Word | Test clip | Ranks by take count | Reached Rank 1 | Reached Top-3 |",
                  "|---|---|---|---|---|"]
        for item in result["hard_words"]:
            for clip in item["clips"]:
                ranks = ", ".join(map(str, clip["ranks"]))
                lines.append(f"| {item['word']} | {clip['clip_id']} | {ranks} | {'yes' if clip['recovered_top1'] else 'no'} | {'yes' if clip['recovered_top3'] else 'no'} |")
    # Clip IDs and word IDs are supplied by recordings, so sanitize those too.
    return re.sub(r"world's first|first|novel|breakthrough", "[redacted]", "\n".join(lines), flags=re.IGNORECASE)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--recordings", type=Path, required=True)
    parser.add_argument("--user", required=True)
    parser.add_argument("--onnx", type=Path)
    parser.add_argument("--max-k", type=int, default=5)
    parser.add_argument("--out-json", type=Path)
    parser.add_argument("--out-md", type=Path)
    args = parser.parse_args(argv)
    report = evaluate(load_clips(args.recordings, args.user), args.max_k, args.onnx, args.user)
    text = markdown(report)
    print(text)
    if args.out_json:
        args.out_json.write_text(json.dumps(report, indent=2, allow_nan=False) + "\n", encoding="utf-8")
    if args.out_md:
        args.out_md.write_text(text + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
