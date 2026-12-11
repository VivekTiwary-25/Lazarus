import contextlib
import importlib.util
import io
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

import numpy as np

HERE = Path(__file__).resolve().parent
spec = importlib.util.spec_from_file_location("advisor", HERE / "vocab_and_oov_advisor.py")
advisor = importlib.util.module_from_spec(spec)
spec.loader.exec_module(advisor)


class AdvisorTest(unittest.TestCase):
    def report(self, tail_recall):
        words = list(advisor.PRIORITY_25) + [f"tail{i}" for i in range(15)]
        stats = {w: {"count": 2, "top1_accuracy": 0.9 if i < 25 else tail_recall,
                     "top3_recall": 0.9 if i < 25 else tail_recall, "mean_margin": 0.1}
                 for i, w in enumerate(words)}
        result = {"status": "tested", "test_count": 80,
                  "top1_accuracy": (25 * .9 + 15 * tail_recall) / 40,
                  "top3_recall": (25 * .9 + 15 * tail_recall) / 40,
                  "per_word": stats,
                  "confusion_pairs": [{"actual": "tail0", "predicted": "i", "count": 3}],
                  "oov_calibration": {"status": "untested"}}
        return {"split_counts": {"oov": 0}, "engines": {"engine_b": result}}, {"core_40_words": words}

    def test_core_40(self):
        report, vocab = self.report(.8)
        summary = advisor.summarize(report, vocab)
        self.assertIn("CORE_40", summary)
        self.assertIn("86.2%", summary)
        self.assertIn("tail0 → i (3)", summary)

    def test_core_25(self):
        report, vocab = self.report(0)
        summary = advisor.summarize(report, vocab)
        self.assertIn("CORE_25", summary)
        self.assertIn("56.2%", summary)
        self.assertIn("90.0%", summary)

    def test_priority_words_match_canonical_core_40(self):
        vocab = json.loads(advisor.DEFAULT_VOCAB.read_text(encoding="utf-8"))
        self.assertEqual(len(advisor.PRIORITY_25), 25)
        self.assertTrue(set(advisor.PRIORITY_25).issubset(vocab["core_40_words"]))

    def test_hybrid_similarity_calibration_emits_threshold(self):
        report, _ = self.report(.8)
        report["engines"]["hybrid"] = {"oov_calibration": {
            "status": "tested", "score_scale": "similarity",
            "OovThresholds": {"tau_sim": .87}}}
        thresholds = advisor.kotlin_thresholds(report)
        self.assertIn("tauSimHybrid = 0.87f", thresholds)
        self.assertNotIn("hybrid threshold retained", thresholds)

    def test_oov_calibration_and_absent(self):
        report, vocab = self.report(.8)
        self.assertIn("OOV clips not provided; keeping default thresholds", advisor.summarize(report, vocab))
        report["split_counts"]["oov"] = 3
        report["engines"]["engine_b"]["oov_calibration"] = {
            "status": "tested", "score_scale": "similarity", "OovThresholds": {"tau_sim": .48}}
        report["engines"]["hybrid"] = {"status": "untested", "oov_calibration": {
            "status": "tested", "score_scale": "per-clip fused z-score", "OovThresholds": {"tau_sim": 3.0}}}
        summary = advisor.summarize(report, vocab)
        self.assertIn("tauSimEngineB = 0.48f", summary)
        self.assertNotIn("tauSimHybrid =", summary)
        self.assertIn("Margin, motion, duration", summary)

    def test_eval_suite_report_and_recordings_cli(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            for split, word, index in [("train", "i", 0), ("train", "need", 1),
                                       ("test", "i", 0), ("test", "need", 1),
                                       ("oov", "other", 2)]:
                folder = root / "vivek" / split / word
                folder.mkdir(parents=True)
                meta = {"user_id": "vivek", "split": split, "word_id": word,
                        "frame_count": 2, "roi_size": 96, "articulatory_dim": 128}
                (folder / "meta.json").write_text(json.dumps(meta), encoding="utf-8")
                np.zeros((2, 96, 96), dtype=np.uint8).tofile(folder / "crops96.bin")
                art = np.zeros((2, 128), dtype="<f4")
                art[:, index] = 1
                art.tofile(folder / "art128.bin")
            report = root / "report.json"
            output = root / "summary.md"
            subprocess.run([sys.executable, str(HERE / "eval_suite.py"), "--recordings", str(root),
                            "--user", "vivek", "--vocab", str(advisor.DEFAULT_VOCAB), "--out", str(report)],
                           check=True, capture_output=True, text=True)
            result = subprocess.run([sys.executable, str(HERE / "vocab_and_oov_advisor.py"),
                                     "--report", str(report), "--out-md", str(output)],
                                    check=True, capture_output=True, text=True, encoding="utf-8")
            self.assertEqual(result.stdout, output.read_text(encoding="utf-8"))
            self.assertIn("CORE_40", result.stdout)
            self.assertIn("2/25 priority words", result.stdout)
            self.assertIn("Recommendation is provisional", result.stdout)
            self.assertIn("tauSimEngineB", result.stdout)
            direct = subprocess.run([sys.executable, str(HERE / "vocab_and_oov_advisor.py"),
                                     "--recordings", str(root), "--user", "vivek"],
                                    check=True, capture_output=True, text=True, encoding="utf-8")
            self.assertEqual(result.stdout, direct.stdout)


if __name__ == "__main__":
    unittest.main()
