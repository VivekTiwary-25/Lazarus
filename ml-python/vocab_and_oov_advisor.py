"""Summarize held-out evaluation results for vocabulary and OOV decisions."""
import argparse
import json
import math
import sys
from pathlib import Path

DEFAULT_VOCAB = Path(__file__).resolve().parent.parent / "android/app/src/main/assets/icu_vocab_v1.json"
PRIORITY_25 = ("i", "need", "want", "please", "yes", "no", "help", "pain", "water",
               "nurse", "doctor", "family", "medicine", "blanket", "cold", "hot",
               "breath", "cough", "tired", "toilet", "pillow", "more", "stop",
               "sleep", "head")


def percentage(value):
    return "unavailable" if value is None else f"{value:.1%}"


def weighted(stats, words, key):
    count = sum(stats[word]["count"] for word in words)
    return (sum(stats[word]["count"] * stats[word][key] for word in words) / count
            if count else None)


def kotlin_thresholds(report):
    lines = []
    fields = {"engine_a": "tauSimEngineA", "engine_b": "tauSimEngineB",
              "hybrid": "tauSimHybrid"}
    for engine, field in fields.items():
        calibration = report["engines"].get(engine, {}).get("oov_calibration", {})
        if calibration.get("status") == "tested" and calibration.get("score_scale") == "similarity":
            tau = calibration["OovThresholds"]["tau_sim"]
            if math.isfinite(tau) and -1 <= tau <= 1:
                lines.append(f"    {field} = {tau:.9g}f,")
    note = []
    if not report.get("split_counts", {}).get("oov", 0):
        note.append("OOV clips not provided; keeping default thresholds")
    elif not lines:
        note.append("No compatible similarity calibration available; keeping default thresholds")
    note.append("Margin, motion, duration, and top-3 mass distributions are not supplied; defaults retained.")
    hybrid_calibration = report["engines"].get("hybrid", {}).get("oov_calibration", {})
    if "hybrid" in report["engines"] and hybrid_calibration.get("score_scale") != "similarity":
        note.append("Hybrid fused z-scores are not Kotlin visual similarities; hybrid threshold retained.")
    return "\n".join(note + ["```kotlin", "OovThresholds("] + lines + [")", "```"])


def summarize(report, vocab):
    tested = [(name, result) for name, result in report["engines"].items()
              if result.get("status") == "tested" and result.get("test_count", 0)]
    lines = ["| Engine | Held-out clips | All Top-1 | All Top-3 | Priority 25 Top-1 | Priority 25 Top-3 | Decision |",
             "|---|---:|---:|---:|---:|---:|---|"]
    for name, result in tested:
        stats = result["per_word"]
        present = [word for word in PRIORITY_25 if word in stats]
        top1 = weighted(stats, present, "top1_accuracy")
        top3 = weighted(stats, present, "top3_recall")
        decision = "CORE_40" if result["top3_recall"] >= .8 else "CORE_25"
        lines.append(f"| {name} | {result['test_count']} | {percentage(result['top1_accuracy'])} | "
                     f"{percentage(result['top3_recall'])} | {percentage(top1)} | {percentage(top3)} | {decision} |")
    if not tested:
        lines.append("| No held-out results | 0 | unavailable | unavailable | unavailable | unavailable | untested |")
    lines.append("\nPriority metrics are clip-weighted over priority words, using rankings against all enrolled words; "
                 "they do not measure a separately restricted 25-word classifier. Decisions use all evaluated held-out clips.")
    outside = [word for word in PRIORITY_25 if word not in vocab["core_40_words"]]
    if outside:
        lines.append("Priority words outside canonical core 40: " + ", ".join(outside) + ".")
    for name, result in tested:
        stats = result["per_word"]
        missing = [word for word in PRIORITY_25 if word not in stats]
        missing_core = [word for word in vocab["core_40_words"] if word not in stats]
        lines.append(f"\n**{name} coverage:** {len(PRIORITY_25) - len(missing)}/25 priority words; "
                     f"{len(vocab['core_40_words']) - len(missing_core)}/{len(vocab['core_40_words'])} canonical core words tested.")
        if missing:
            lines.append("Missing priority words: " + ", ".join(missing) + ".")
        if missing_core:
            lines.append("Missing canonical core words: " + ", ".join(missing_core) + ". Recommendation is provisional.")
        hardest = sorted(stats, key=lambda word: (stats[word]["top3_recall"], stats[word]["top1_accuracy"], word))[:10]
        lines.append("Hardest words (Top-3 recall; clip count): " + ", ".join(
            f"{word} {percentage(stats[word]['top3_recall'])} (n={stats[word]['count']})" for word in hardest) + ".")
        pairs = sorted(result.get("confusion_pairs", []), key=lambda p: (-p["count"], p["actual"], p["predicted"]))[:10]
        lines.append("Top confusions (actual → predicted): " + (", ".join(
            f"{p['actual']} → {p['predicted']} ({p['count']})" for p in pairs) if pairs else "none") + ".")
    lines.append("\n**OOV threshold suggestion**\n\n" + kotlin_thresholds(report))
    return "\n".join(lines) + "\n"


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    source = parser.add_mutually_exclusive_group(required=True)
    source.add_argument("--report", type=Path)
    source.add_argument("--recordings", type=Path, help="Recorder root containing user directories")
    parser.add_argument("--user", help="User directory under --recordings")
    parser.add_argument("--onnx", type=Path, help="Optional encoder when evaluating recordings")
    parser.add_argument("--vocab", type=Path, default=DEFAULT_VOCAB)
    parser.add_argument("--out-md", type=Path)
    args = parser.parse_args(argv)
    if args.recordings and not args.user:
        parser.error("--recordings requires --user")
    if args.report and (args.user or args.onnx):
        parser.error("--user and --onnx require --recordings")
    vocab = json.loads(args.vocab.read_text(encoding="utf-8"))
    if args.report:
        report = json.loads(args.report.read_text(encoding="utf-8"))
    else:
        import eval_suite
        report = eval_suite.evaluate(eval_suite.load_clips(args.recordings, args.user), vocab, onnx=args.onnx)
    summary = summarize(report, vocab)
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    print(summary, end="")
    if args.out_md:
        args.out_md.write_text(summary, encoding="utf-8")


if __name__ == "__main__":
    main()
