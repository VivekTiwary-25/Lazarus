import contextlib
import importlib.util
import io
import json
from pathlib import Path
import sys
import tempfile
import types
import unittest
from unittest.mock import patch

import numpy as np

spec = importlib.util.spec_from_file_location("eval_suite", Path(__file__).with_name("eval_suite.py"))
suite = importlib.util.module_from_spec(spec)
spec.loader.exec_module(suite)


class EvalSuiteTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        self.vocab = {"viseme_collision_pairs_core_40": [["need", "less"]]}
        self.add_clip("train", "need", 0)
        self.add_clip("train", "less", 1)
        self.add_clip("train", "water", 2)
        self.add_clip("test", "need", 1)  # deliberate need -> less confusion
        self.add_clip("test", "less", 1)
        self.add_clip("test", "water", 2)
        self.add_clip("oov", "elephant", 3)

    def add_clip(self, split, word, feature):
        folder = self.root / "vivek" / split / (word + "_rep01_123")
        folder.mkdir(parents=True)
        meta = {"clip_id": folder.name, "user_id": "vivek", "split": split,
                "word_id": word, "rep": 1, "frame_count": 4, "roi_size": 96,
                "articulatory_dim": 128, "start_ms": 123, "end_ms": 456,
                "peak_motion_energy": 0.2, "eye_to_mouth_scale_ratio": 0.78}
        (folder / "meta.json").write_text(json.dumps(meta), encoding="utf-8")
        np.full((4, 96, 96), feature * 50, dtype=np.uint8).tofile(folder / "crops96.bin")
        art = np.zeros((4, 128), dtype="<f4")
        art[:, feature] = 1
        art.tofile(folder / "art128.bin")

    def test_loader_and_engine_b(self):
        clips = suite.load_clips(self.root, "vivek")
        self.assertEqual([len(clips[x]) for x in suite.SPLITS], [3, 3, 1])
        report = suite.evaluate(clips, self.vocab, subset_size=2)
        result = report["engines"]["engine_b"]
        self.assertAlmostEqual(result["top1_accuracy"], 2 / 3)
        self.assertEqual(result["top3_recall"], 1)
        self.assertEqual(result["per_word"]["need"]["top1_accuracy"], 0)
        self.assertEqual(result["confusion_pairs"], [{"actual": "need", "predicted": "less", "count": 1, "viseme_collision": True}])
        self.assertEqual(len(result["subset"]["words"]), 2)
        self.assertEqual(result["subset"]["test_count"], 2)
        self.assertGreaterEqual(result["subset"]["top3_recall"], result["subset"]["top1_accuracy"])
        cal = result["oov_calibration"]
        self.assertEqual(cal["status"], "tested")
        self.assertEqual(cal["oov_rejection_rate"], 1)
        self.assertLessEqual(cal["in_vocab_false_reject_rate"], 0.10)
        self.assertIn("tau_sim", cal["OovThresholds"])
        self.assertGreaterEqual(result["mean_inference_latency_ms"], 0)

    def test_omitted_metadata_defaults_load_and_evaluate(self):
        for path in self.root.rglob("meta.json"):
            meta = json.loads(path.read_text(encoding="utf-8"))
            for field in ("roi_size", "articulatory_dim", "eye_to_mouth_scale_ratio"):
                del meta[field]
            path.write_text(json.dumps(meta), encoding="utf-8")

        clips = suite.load_clips(self.root, "vivek")
        for split in suite.SPLITS:
            for clip in clips[split]:
                self.assertEqual(clip["crops"].shape, (4, 96, 96))
                self.assertEqual(clip["art"].shape, (4, 128))
        water = next(clip for clip in clips["test"] if clip["meta"]["word_id"] == "water")
        np.testing.assert_array_equal(water["crops"], np.full((4, 96, 96), 100, dtype=np.uint8))
        expected_art = np.zeros((4, 128), dtype=np.float32)
        expected_art[:, 2] = 1
        np.testing.assert_array_equal(water["art"], expected_art)
        self.assertEqual(suite.preprocess_a(water["crops"]).shape, (1, 1, 29, 88, 88))
        np.testing.assert_array_equal(suite.resample_b(water["art"]), np.repeat(expected_art[:1], 30, axis=0))

        report = suite.evaluate(clips, self.vocab)
        self.assertEqual(report["split_counts"], {"train": 3, "test": 3, "oov": 1})
        result = report["engines"]["engine_b"]
        self.assertAlmostEqual(result["top1_accuracy"], 2 / 3)
        self.assertEqual(result["top3_recall"], 1)
        self.assertEqual(result["oov_calibration"]["oov_rejection_rate"], 1)

    def test_preprocessing_sampling_crop_and_values(self):
        crops = np.arange(57, dtype=np.uint8)[:, None, None] * np.ones((1, 96, 96), dtype=np.uint8)
        crops[:, :4, :] = 255
        result = suite.preprocess_a(crops)
        self.assertEqual(result.shape, (1, 1, 29, 88, 88))
        self.assertEqual(result.dtype, np.float32)
        expected = (np.arange(0, 57, 2, dtype=np.float32) / 255 - np.float32(0.421)) / np.float32(0.165)
        np.testing.assert_array_equal(result[0, 0, :, 0, 0], expected)
        # 29 samples from 15 frames include half-integer positions.
        half = np.arange(15, dtype=np.uint8)[:, None, None] * np.ones((1, 96, 96), dtype=np.uint8)
        self.assertAlmostEqual(float(suite.preprocess_a(half)[0, 0, 1, 0, 0]), float((np.float32(1) / 255 - np.float32(.421)) / np.float32(.165)), places=6)

    def test_optional_onnx_and_hybrid(self):
        class Session:
            def __init__(self, path, providers):
                self.assert_provider = providers
                if providers != ["CPUExecutionProvider"]:
                    raise AssertionError(providers)
            def run(self, outputs, inputs):
                self_outer.assertEqual(outputs, ["embedding"])
                self_outer.assertEqual(inputs["video"].shape, (1, 1, 29, 88, 88))
                vector = np.zeros((1, 768), dtype=np.float32)
                pixel = float(inputs["video"][0, 0, 0, 0, 0])
                feature = int(round((pixel * .165 + .421) * 255 / 50))
                vector[0, feature] = 1
                return [vector]
        self_outer = self
        with patch.dict(sys.modules, {"onnxruntime": types.SimpleNamespace(InferenceSession=Session)}):
            report = suite.evaluate(suite.load_clips(self.root, "vivek"), self.vocab, onnx="model.onnx")
        self.assertEqual(set(report["engines"]), {"engine_a", "engine_b", "hybrid"})
        for engine in report["engines"].values():
            self.assertEqual(engine["top1_accuracy"], 2 / 3)
            self.assertEqual(engine["oov_calibration"]["status"], "tested")
        self.assertEqual(report["engines"]["hybrid"]["oov_calibration"]["score_scale"], "per-clip fused z-score")

    def test_missing_splits_and_cli_json(self):
        clips = suite.load_clips(self.root, "vivek")
        for missing in ("test", "oov"):
            modified = dict(clips, **{missing: []})
            result = suite.evaluate(modified, self.vocab)["engines"]["engine_b"]
            self.assertEqual(result["oov_calibration"]["status"], "untested")
            if missing == "test":
                self.assertEqual(result["status"], "untested")
        vocab = self.root / "vocab.json"
        vocab.write_text(json.dumps(self.vocab), encoding="utf-8")
        out = self.root / "report.json"
        stdout = io.StringIO()
        with contextlib.redirect_stdout(stdout):
            suite.main(["--recordings", str(self.root), "--user", "vivek", "--vocab", str(vocab), "--out", str(out), "--subset-size", "2"])
        self.assertIn("| engine_b |", stdout.getvalue())
        self.assertEqual(json.loads(out.read_text(encoding="utf-8"))["split_counts"]["test"], 3)

    def test_calibration_ties_and_invalid_data(self):
        cal = suite.calibrate([0.5] * 10, [0.5, 0.4])
        self.assertEqual(cal["oov_rejection_rate"], 0.5)
        self.assertEqual(cal["in_vocab_false_reject_rate"], 0)
        clips = suite.load_clips(self.root, "vivek")
        with self.assertRaisesRegex(ValueError, "subset-size"):
            suite.evaluate(clips, self.vocab, subset_size=0)
        with self.assertRaisesRegex(ValueError, "No train"):
            suite.evaluate(dict(clips, train=[]), self.vocab)
        with self.assertRaisesRegex(ValueError, "missing from train"):
            suite.evaluate(dict(clips, train=clips["train"][:1]), self.vocab)
        folder = self.root / "vivek" / "oov" / "elephant_rep01_123"
        (folder / "art128.bin").write_bytes(b"bad")
        with self.assertRaisesRegex(ValueError, "byte count"):
            suite.load_clips(self.root, "vivek")


if __name__ == "__main__":
    unittest.main()
