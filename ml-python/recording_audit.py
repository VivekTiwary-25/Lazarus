"""Audit Android recordings and identify takes needed before evaluation."""
import argparse
import json
import math
from pathlib import Path
import struct

DEFAULT_VOCAB = Path(__file__).resolve().parent.parent / "android/app/src/main/assets/icu_vocab_v1.json"
SPLITS = ("train", "test", "oov")


def audit_clip(folder, user, split):
    result = {"path": str(folder), "split": split, "word": None, "flags": [], "errors": []}
    flags = result["flags"]
    try:
        meta = json.loads((folder / "meta.json").read_text(encoding="utf-8"))
        if not isinstance(meta, dict):
            raise ValueError("metadata must be an object")
        word = meta["word_id"]
        n = meta["frame_count"]
        motion = meta["peak_motion_energy"]
        if (not isinstance(word, str) or not word or type(n) is not int or n < 1
                or meta["user_id"] != user or meta["split"] != split
                or meta.get("roi_size", 96) != 96 or meta.get("articulatory_dim", 128) != 128
                or isinstance(motion, bool) or not isinstance(motion, (int, float))
                or not math.isfinite(motion)):
            raise ValueError("invalid metadata fields")
        result["word"] = word
        if n < 10:
            flags.append("TOO_SHORT")
        if n > 55:
            flags.append("TOO_LONG")
        if motion < 0.04:
            flags.append("LOW_MOTION")
        for filename, size in (("crops96.bin", n * 96 * 96), ("art128.bin", n * 128 * 4)):
            try:
                data = (folder / filename).read_bytes()
                if len(data) != size:
                    raise ValueError(f"expected {size} bytes, found {len(data)}")
                if filename == "crops96.bin":
                    counts = [data.count(i) for i in range(256)]
                    mean = sum(i * count for i, count in enumerate(counts)) / size
                    variance = sum(count * (i - mean) ** 2 for i, count in enumerate(counts)) / size
                    if mean < 25:
                        flags.append("DARK_CROP")
                    if mean > 230:
                        flags.append("OVEREXPOSED_CROP")
                    if variance < 25:
                        flags.append("FLAT_CROP")
                else:
                    for frame in struct.iter_unpack("<128f", data):
                        if not all(math.isfinite(x) for x in frame):
                            if "NONFINITE_ART" not in flags:
                                flags.append("NONFINITE_ART")
                        elif not 0.98 <= math.sqrt(sum(x * x for x in frame)) <= 1.02:
                            if "BAD_ART_NORM" not in flags:
                                flags.append("BAD_ART_NORM")
            except (OSError, ValueError) as exc:
                flags.append("CORRUPT_FILE")
                result["errors"].append(f"{filename}: {exc}")
    except (OSError, ValueError, KeyError, TypeError) as exc:
        flags.append("CORRUPT_META")
        result["errors"].append(str(exc))
    return result


def audit(recordings, user, words, min_train=5, min_test=2):
    if min_train < 0 or min_test < 0:
        raise ValueError("minimum counts must be non-negative")
    root = Path(recordings) / user
    if not root.is_dir():
        raise ValueError(f"recording user directory not found: {root}")
    counts = {word: {"train": 0, "test": 0} for word in words}
    clips = []
    oov = 0
    for split in SPLITS:
        directory = root / split
        if not directory.exists():
            continue
        if not directory.is_dir():
            raise ValueError(f"split is not a directory: {directory}")
        for folder in sorted(p for p in directory.iterdir() if p.is_dir()):
            clip = audit_clip(folder, user, split)
            clips.append(clip)
            word = clip["word"]
            if split == "oov" or (word is not None and word not in counts):
                oov += 1
            if not clip["flags"] and word in counts and split in ("train", "test"):
                counts[word][split] += 1
    checklist = []
    for word, count in counts.items():
        train = max(0, min_train - count["train"])
        test = max(0, min_test - count["test"])
        if train or test:
            checklist.append({"word": word, "train_needed": train, "test_needed": test})
    invalid = sum(bool(clip["flags"]) for clip in clips)
    return {"user": user, "clips": clips, "total_clips": len(clips), "invalid_clips": invalid,
            "oov_clips": oov, "counts": counts, "min_train": min_train, "min_test": min_test,
            "train_words_met": sum(c["train"] >= min_train for c in counts.values()),
            "test_words_met": sum(c["test"] >= min_test for c in counts.values()),
            "checklist": checklist, "ok": not invalid and not checklist}


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--recordings", type=Path, required=True)
    parser.add_argument("--user", required=True)
    parser.add_argument("--vocab", type=Path, default=DEFAULT_VOCAB)
    parser.add_argument("--min-train", type=int, default=5)
    parser.add_argument("--min-test", type=int, default=2)
    parser.add_argument("--out-json", type=Path)
    args = parser.parse_args(argv)
    try:
        vocab = json.loads(args.vocab.read_text(encoding="utf-8"))["core_40_words"]
        if not isinstance(vocab, list) or not vocab or any(not isinstance(w, str) or not w for w in vocab) or len(set(vocab)) != len(vocab):
            raise ValueError("core_40_words must be a nonempty list of unique words")
        report = audit(args.recordings, args.user, vocab, args.min_train, args.min_test)
        if args.out_json:
            args.out_json.write_text(json.dumps(report, indent=2, allow_nan=False) + "\n", encoding="utf-8")
    except (OSError, ValueError, KeyError, TypeError) as exc:
        print(f"Audit error: {exc}")
        return 1
    print(f"Clips: {report['total_clips']}; invalid: {report['invalid_clips']}; OOV: {report['oov_clips']}")
    print(f"Coverage: train {report['train_words_met']}/{len(vocab)} (>= {args.min_train}); test {report['test_words_met']}/{len(vocab)} (>= {args.min_test})")
    for clip in report["clips"]:
        if clip["flags"]:
            print(f"  {clip['path']}: {', '.join(clip['flags'])}" + (f" ({'; '.join(clip['errors'])})" if clip['errors'] else ""))
    print("Re-record checklist (valid takes needed):")
    if not report["checklist"]:
        print("  None")
    for item in report["checklist"]:
        print(f"  {item['word']}: train +{item['train_needed']}, test +{item['test_needed']}")
    print("PASS" if report["ok"] else "FAIL")
    return 0 if report["ok"] else 1


if __name__ == "__main__":
    raise SystemExit(main())
