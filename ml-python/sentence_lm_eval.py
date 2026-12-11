"""Measure teacher-forced ICU sentence ranking on held-out recorder clips.

Sentence results aggregate every Cartesian combination of test clips, without
materializing those combinations. Context is the intended, confirmed prefix;
this measures candidate availability, not autonomous sentence generation.
"""
import argparse
from collections import Counter, defaultdict
import json
import math
from pathlib import Path

import numpy as np

from eval_suite import dtw_similarity, load_clips, normalize, preprocess_a, resample_b

DEFAULT_VOCAB = Path(__file__).resolve().parent.parent / "android/app/src/main/assets/icu_vocab_v1.json"
EXAMPLES = ("i need blanket", "i need water", "i have pain", "call nurse please")


class IcuNgramLm:
    """Offline seed-only counterpart of Android's IcuNgramLm."""

    def __init__(self, active_vocab, sentences, smoothing_k=0.1):
        self.vocab = list(dict.fromkeys(word.lower() for word in active_vocab))
        self.k = max(0.0, smoothing_k)
        self.counts = defaultdict(Counter)
        allowed = set(self.vocab)
        for sentence in sentences:
            words = sentence.lower().split()
            for index, word in enumerate(words):
                if word not in allowed:
                    continue
                self.counts["<UNI>"][word] += 1
                self.counts[words[index - 1] if index else "<BOS>"][word] += 1
                if index >= 2:
                    self.counts[words[index - 2] + "|" + words[index - 1]][word] += 1

    def scores(self, previous):
        if not self.vocab:
            return np.array([], dtype=float)
        previous = [word.lower() for word in previous]
        contexts = ["<UNI>", previous[-1] if previous else "<BOS>"]
        if len(previous) >= 2:
            contexts.append(previous[-2] + "|" + previous[-1])
        weights = (0.10, 0.25, 0.65) if len(contexts) == 3 else (0.20, 0.80)
        result = []
        for word in self.vocab:
            probability = 0.0
            for context, weight in zip(contexts, weights):
                counts = self.counts.get(context, {})
                denominator = sum(counts.values()) + self.k * len(self.vocab)
                probability += weight * ((counts.get(word, 0) + self.k) / denominator
                                         if denominator > 0 else 1 / len(self.vocab))
            result.append(math.log(max(probability, 1e-9)))
        return np.asarray(result)


def zscore(values):
    values = np.asarray(values, dtype=float)
    deviation = values.std()
    return (values - values.mean()) / deviation if deviation > 1e-8 else np.zeros_like(values)


def rank(words, visual_z, lm_scores, alpha):
    alpha = min(0.25, max(0.0, alpha))
    scores = (1 - alpha) * visual_z + alpha * zscore(lm_scores)
    return sorted(range(len(words)), key=lambda i: (-scores[i], words[i]))


def evaluate(recordings, vocab, onnx=None, lm_alpha=0.20):
    if not math.isfinite(lm_alpha):
        raise ValueError("lm-alpha must be finite")
    seeds = vocab.get("ngram_seed_sentences", [])
    sentences = list(dict.fromkeys(" ".join(s.lower().split()) for s in (*EXAMPLES, *seeds) if s.split()))
    tests = defaultdict(list)
    for clip in recordings["test"]:
        tests[clip["meta"]["word_id"]].append(clip)
    covered = [s for s in sentences if all(word in tests for word in s.split())]
    base = {"status": "insufficient_data", "lm_alpha": min(0.25, max(0.0, lm_alpha)),
            "covered_sentences": covered, "seed_sentence_count": len(sentences),
            "test_clip_count": len(recordings["test"]),
            "method": "Confirmed target prefix; all combinations of held-out test clips, equally weighted. Seed sentences also train the LM; this is not unseen-text evaluation."}
    if not covered:
        return base
    train = recordings["train"]
    words = sorted({c["meta"]["word_id"] for c in train})
    missing = sorted({word for s in covered for word in s.split()} - set(words))
    if missing:
        raise ValueError("Covered test words missing train enrollment: " + ", ".join(missing))
    lm = IcuNgramLm(words, seeds)
    templates = defaultdict(list)
    embeddings = defaultdict(list)
    session = None
    if onnx is not None:
        import onnxruntime as ort
        session = ort.InferenceSession(str(onnx), providers=["CPUExecutionProvider"])

    def embedding(clip):
        value = np.asarray(session.run(["embedding"], {"video": preprocess_a(clip["crops"])} )[0], dtype=np.float32)
        if value.shape != (1, 768) or not np.isfinite(value).all():
            raise ValueError("ONNX embedding must be finite with shape (1, 768)")
        return normalize(value)[0]

    for clip in train:
        word = clip["meta"]["word_id"]
        templates[word].append(resample_b(clip["art"]))
        if session is not None:
            embeddings[word].append(embedding(clip))
    if session is not None:
        exemplars = {w: np.stack(embeddings[w]) for w in words}
        prototypes = {w: normalize(exemplars[w].mean(axis=0)) for w in words}

    visual = {}
    for word in {w for s in covered for w in s.split()}:
        visual[word] = []
        for clip in tests[word]:
            query = resample_b(clip["art"])
            b = np.array([max(dtw_similarity(query, t) for t in templates[w]) for w in words])
            if session is None:
                scores = zscore(b)
            else:
                a = embedding(clip)
                a_scores = np.array([0.6 * float(prototypes[w] @ a) + 0.4 * float(np.max(exemplars[w] @ a)) for w in words])
                scores = 0.65 * zscore(a_scores) + 0.35 * zscore(b)
            visual[word].append(scores)

    totals = {name: {"top1": 0, "top3": 0, "sentence_top3": 0} for name in ("visual_only", "visual_lm")}
    total_words = total_sentences = 0
    details = []
    for sentence in covered:
        tokens = sentence.split()
        combinations = math.prod(len(tests[w]) for w in tokens)
        total_sentences += combinations
        total_words += combinations * len(tokens)
        entry = {"sentence": sentence, "combinations": combinations}
        for name, alpha in (("visual_only", 0.0), ("visual_lm", base["lm_alpha"])):
            pass_counts = []
            for i, word in enumerate(tokens):
                lm_scores = lm.scores(tokens[:i])
                rankings = [rank(words, v, lm_scores, alpha) for v in visual[word]]
                target = words.index(word)
                top1 = sum(r[0] == target for r in rankings)
                top3 = sum(target in r[:3] for r in rankings)
                multiplicity = combinations // len(rankings)
                totals[name]["top1"] += top1 * multiplicity
                totals[name]["top3"] += top3 * multiplicity
                pass_counts.append(top3)
            passed = math.prod(pass_counts)
            totals[name]["sentence_top3"] += passed
            entry[name + "_sentence_top3_passes"] = passed
        details.append(entry)
    metrics = {}
    for name, counts in totals.items():
        metrics[name] = {"word_top1_accuracy": counts["top1"] / total_words,
                         "word_top3_accuracy": counts["top3"] / total_words,
                         "sentence_top3_pass_rate": counts["sentence_top3"] / total_sentences,
                         "word_top1_correct": counts["top1"], "word_top3_correct": counts["top3"],
                         "sentence_top3_passes": counts["sentence_top3"]}
    keys = ("word_top1_accuracy", "word_top3_accuracy", "sentence_top3_pass_rate")
    base.update(status="ok", visual_engine="hybrid" if session else "engine_b",
                sentence_combinations=total_sentences, word_occurrences=total_words,
                results=metrics, delta_lift={k: metrics["visual_lm"][k] - metrics["visual_only"][k] for k in keys},
                sentences=details)
    return base


def markdown(report):
    lines = ["# Sentence LM lift", "", "Status: " + report["status"], "", report["method"]]
    if report["status"] == "ok":
        lines += ["", f"Sentence combinations: {report['sentence_combinations']}; word occurrences: {report['word_occurrences']}",
                  "", "| Metric | Visual only | Visual + LM | Delta |", "| --- | ---: | ---: | ---: |"]
        for key in ("word_top1_accuracy", "word_top3_accuracy", "sentence_top3_pass_rate"):
            lines.append(f"| {key} | {report['results']['visual_only'][key]:.6f} | {report['results']['visual_lm'][key]:.6f} | {report['delta_lift'][key]:+.6f} |")
    return "\n".join(lines) + "\n"


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--recordings", type=Path, required=True)
    parser.add_argument("--user", required=True)
    parser.add_argument("--onnx", type=Path)
    parser.add_argument("--vocab", type=Path, default=DEFAULT_VOCAB)
    parser.add_argument("--lm-alpha", type=float, default=0.20)
    parser.add_argument("--out-json", type=Path)
    parser.add_argument("--out-md", type=Path)
    args = parser.parse_args(argv)
    vocab = json.loads(args.vocab.read_text(encoding="utf-8"))
    report = evaluate(load_clips(args.recordings, args.user), vocab, args.onnx, args.lm_alpha)
    text = json.dumps(report, indent=2, allow_nan=False) + "\n"
    if args.out_json:
        args.out_json.write_text(text, encoding="utf-8")
    if args.out_md:
        args.out_md.write_text(markdown(report), encoding="utf-8")
    print(text, end="")


if __name__ == "__main__":
    main()
