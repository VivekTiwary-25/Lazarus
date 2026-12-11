import contextlib
import io
import json
from pathlib import Path
import sys
import tempfile
import types
import unittest
from unittest.mock import patch

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parent))
import learning_curve_eval as curve


def synthetic_crops(feature):
    """Flat 100-level crops with one marker pixel (inside the 88x88 centre crop)
    whose offset encodes `feature`. Preprocessing subtracts the per-clip mean, so
    the feature must live in the spatial contrast, not in the absolute brightness."""
    crops = np.full((1, 96, 96), 100, dtype=np.uint8)
    crops[0, 4, 4] = 100 + 10 * feature
    return crops


def clip(split, word, rep, feature):
    art = np.zeros((1, 128), dtype=np.float32)
    art[0, feature] = 1
    return {"meta": {"user_id": "vivek", "split": split, "word_id": word, "rep": rep,
                     "clip_id": f"{word}_rep{rep:02d}"},
            "art": art, "crops": synthetic_crops(feature)}


def dataset():
    return {"train": [clip("train", "alpha", 1, 0), clip("train", "beta", 3, 1),
                      clip("train", "beta", 1, 0), clip("train", "beta", 2, 0)],
            "test": [clip("test", "alpha", 1, 0), clip("test", "beta", 1, 1)], "oov": []}


class FakeSession:
    """Synthetic embeddings only; no model inference or phone measurements."""

    def __init__(self, *args, **kwargs):
        pass

    def run(self, outputs, inputs):
        # flat[0] is the marker pixel: (offset / 255) / 0.165 after per-clip mean subtraction.
        offset = float(inputs["video"].flat[0]) * 0.165 * 255
        value = np.zeros((1, 768), dtype=np.float32)
        value[0, round(offset / 10)] = 1
        return [value]


class LearningCurveTest(unittest.TestCase):
    def test_curve_and_recovery(self):
        report = curve.evaluate(dataset(), 5)
        self.assertEqual(report["status"], "tested")
        result = report["engines"]["engine_b"]
        self.assertEqual([r["k"] for r in result["curve"]], [1, 2, 3])
        self.assertEqual([r["top1_accuracy"] for r in result["curve"]], [.5, .5, 1.0])
        self.assertEqual([r["top3_recall"] for r in result["curve"]], [1.0, 1.0, 1.0])
        self.assertEqual([r["mean_true_rank"] for r in result["curve"]], [1.5, 1.5, 1.0])
        hard = result["hard_words"]
        self.assertEqual([w["word"] for w in hard], ["beta"])
        self.assertEqual(hard[0]["clips"][0]["ranks"], [2, 2, 1])
        self.assertTrue(hard[0]["clips"][0]["recovered_top1"])
        self.assertFalse(hard[0]["clips"][0]["recovered_top3"])

    def test_top3_recovery_for_individual_held_out_clips(self):
        data = {"train": [clip("train", word, 1, 0) for word in ("alpha", "beta", "gamma", "zeta")],
                "test": [clip("test", "zeta", 1, 1), clip("test", "zeta", 2, 0)], "oov": []}
        data["train"].append(clip("train", "zeta", 2, 1))
        hard = curve.evaluate(data)["engines"]["engine_b"]["hard_words"]
        self.assertEqual([c["ranks"] for c in hard[0]["clips"]], [[4, 1], [4, 4]])
        self.assertTrue(hard[0]["clips"][0]["recovered_top3"])
        self.assertTrue(hard[0]["clips"][0]["recovered_top1"])
        self.assertFalse(hard[0]["clips"][1]["recovered_top3"])
    def test_no_test_leakage(self):

        data = dataset()
        before = curve.enroll(data["train"], 2)
        data["test"][0]["art"][:] = 99
        after = curve.enroll(data["train"], 2)
        self.assertEqual([c["meta"]["rep"] for c in after["beta"]], [1, 2])
        for word in before:
            for old, new in zip(before[word], after[word]):
                self.assertIs(old, new)
                self.assertEqual(new["meta"]["split"], "train")

    def test_insufficient_data_and_invalid_inputs(self):
        data = dataset()
        data["test"] = []
        result = curve.evaluate(data)
        self.assertEqual(result["status"], "insufficient_data")
        self.assertEqual(result["engines"], {})
        data = dataset()
        data["train"] = data["train"][:1]
        self.assertEqual(curve.evaluate(data)["status"], "insufficient_data")
        with self.assertRaises(ValueError):
            curve.evaluate(dataset(), 0)
        data = dataset()
        data["test"].append(clip("test", "unknown", 1, 1))
        with self.assertRaisesRegex(ValueError, "missing from train"):
            curve.evaluate(data)

    def test_markdown_removes_forbidden_words_from_recording_ids(self):
        data = dataset()
        data["test"][1]["meta"]["clip_id"] = "First_novel_breakthrough_world's first"
        text = curve.markdown(curve.evaluate(data)).lower()
        for word in ("first", "world's first", "novel", "breakthrough"):
            self.assertNotIn(word, text)

    def test_onnx_and_hybrid(self):
        class Session:
            def __init__(self, *args, **kwargs):
                pass

            def run(self, outputs, inputs):
                feature = int(inputs["video"][0, 0, 0, 0, 0] > 0.1)
                value = np.zeros((1, 768), dtype=np.float32)
                value[0, feature] = 1
                return [value]

        with patch.dict(sys.modules, {"onnxruntime": types.SimpleNamespace(InferenceSession=Session)}):
            result = curve.evaluate(dataset(), onnx="model.onnx")
        self.assertEqual(set(result["engines"]), {"engine_a", "engine_b", "hybrid"})
        self.assertEqual(len(result["engines"]["hybrid"]["curve"]), 3)
        self.assertEqual(result["engines"]["engine_a"]["hard_words"][0]["clips"][0]["ranks"], [2, 2, 1])

    def test_hybrid_uses_80_20_weights(self):
        class ConflictingSession(FakeSession):
            def run(self, outputs, inputs):
                value = super().run(outputs, inputs)[0]
                if value[0, 1]:
                    value[0, :2] = [0.7, np.sqrt(1 - 0.7 ** 2)]
                return [value]

        data = {
            "train": [clip("train", word, rep, feature)
                      for word, feature in (("alpha", 0), ("beta", 1), ("gamma", 2))
                      for rep in (1, 2)],
            "test": [clip("test", "alpha", 1, 0)],
            "oov": [],
        }
        # Engine A favors alpha; Engine B favors beta. 65/35 would pick beta.
        data["test"][0]["art"][:] = data["train"][2]["art"]
        with patch.dict(sys.modules, {"onnxruntime": types.SimpleNamespace(InferenceSession=ConflictingSession)}):
            result = curve.evaluate(data, onnx="synthetic.onnx")
        for engine, top1, rank in (("engine_a", 1.0, 1.0), ("engine_b", 0.0, 2.0),
                                   ("hybrid", 1.0, 1.0)):
            with self.subTest(engine=engine):
                rows = result["engines"][engine]["curve"]
                self.assertEqual([row["top1_accuracy"] for row in rows], [top1, top1])
                self.assertEqual([row["mean_true_rank"] for row in rows], [rank, rank])

    def test_unequal_take_counts_through_ten_shots(self):
        counts = {"alpha": 5, "beta": 10, "gamma": 5, "delta": 10}
        features = {"alpha": 0, "beta": 1, "gamma": 2, "delta": 3}
        data = {
            "train": [clip("train", word, rep, 0 if word == "beta" and rep <= 5 else features[word])
                      for word, count in counts.items() for rep in range(1, count + 1)],
            "test": [clip("test", word, 1, feature) for word, feature in features.items()],
            "oov": [],
        }
        with patch.dict(sys.modules, {"onnxruntime": types.SimpleNamespace(InferenceSession=FakeSession)}):
            for onnx in (None, "synthetic.onnx"):
                with self.subTest(onnx=onnx):
                    result = curve.evaluate(data, max_k=10, onnx=onnx)
                    self.assertEqual(result["status"], "tested")
                    self.assertEqual(result["max_train_reps_per_word"], 10)
                    for k in range(1, 11):
                        enrolled = curve.enroll(data["train"], k)
                        self.assertEqual({word: len(takes) for word, takes in enrolled.items()},
                                         {word: min(k, count) for word, count in counts.items()})
                    for engine, report in result["engines"].items():
                        with self.subTest(engine=engine):
                            self.assertEqual([row["k"] for row in report["curve"]], list(range(1, 11)))
                            for row in report["curve"]:
                                metrics = [row["top1_accuracy"], row["top3_recall"], row["mean_true_rank"]]
                                self.assertTrue(np.isfinite(metrics).all())
                                expected = [0.75, 1.0, 1.25] if row["k"] <= 5 else [1.0, 1.0, 1.0]
                                self.assertEqual(metrics, expected)
                    reversed_data = dict(data, train=list(reversed(data["train"])))
                    self.assertEqual(curve.evaluate(reversed_data, max_k=10, onnx=onnx), result)

    def test_cli_load_and_outputs(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            for split, clips in dataset().items():
                for item in clips:
                    meta = dict(item["meta"], frame_count=1, roi_size=96, articulatory_dim=128)
                    folder = root / "vivek" / split / meta["clip_id"]
                    folder.mkdir(parents=True)
                    (folder / "meta.json").write_text(json.dumps(meta), encoding="utf-8")
                    item["crops"].tofile(folder / "crops96.bin")
                    item["art"].astype("<f4").tofile(folder / "art128.bin")
            out_json, out_md = root / "curve.json", root / "curve.md"
            with contextlib.redirect_stdout(io.StringIO()):
                curve.main(["--recordings", str(root), "--user", "vivek", "--max-k", "2",
                            "--out-json", str(out_json), "--out-md", str(out_md)])
            report = json.loads(out_json.read_text(encoding="utf-8"))
            self.assertEqual([r["k"] for r in report["engines"]["engine_b"]["curve"]], [1, 2])
            self.assertIn("Hard-word recovery", out_md.read_text(encoding="utf-8"))


if __name__ == "__main__":
    unittest.main()
