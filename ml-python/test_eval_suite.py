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


def marker_crops(feature, frames=4):
    """Flat 100-level crops with one marker pixel inside the 88x88 centre crop.

    Per-clip mean subtraction removes absolute brightness, so the feature is
    encoded as spatial contrast: the marker sits 50 * feature levels above flat."""
    crops = np.full((frames, 96, 96), 100, dtype=np.uint8)
    crops[:, 4, 4] = 100 + 50 * feature
    return crops


def reference_tensor(crops):
    """Straight-loop mirror of OnnxVisualPreprocessor.packTensor."""
    n = len(crops)
    indices = [0] * 29 if n == 1 else [int(np.floor(i * (n - 1) / 28.0 + 0.5)) for i in range(29)]
    total = 0.0
    for index in indices:
        for y in range(4, 92):
            for x in range(4, 92):
                total += int(crops[index, y, x])
    mean = np.float32(total / (29.0 * 88.0 * 88.0 * 255.0))
    out = np.zeros((1, 1, 29, 88, 88), dtype=np.float32)
    for i, index in enumerate(indices):
        out[0, 0, i] = (crops[index, 4:92, 4:92].astype(np.float32) / np.float32(255.0) - mean) / np.float32(0.165)
    return out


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
        marker_crops(feature).tofile(folder / "crops96.bin")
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
        np.testing.assert_array_equal(water["crops"], marker_crops(2))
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

    def test_preprocessing_matches_pack_tensor_bit_for_bit(self):
        rng = np.random.default_rng(7)
        for frames in (1, 2, 15, 29, 57):
            with self.subTest(frames=frames):
                crops = rng.integers(0, 256, size=(frames, 96, 96), dtype=np.uint8)
                result = suite.preprocess_a(crops)
                self.assertEqual(result.shape, (1, 1, 29, 88, 88))
                self.assertEqual(result.dtype, np.float32)
                np.testing.assert_array_equal(result, reference_tensor(crops))
                self.assertLess(abs(float(result.astype(np.float64).mean())), 1e-5)

    def test_half_up_frame_sampling_and_center_crop(self):
        # Frame k is uniformly k, plus one marker pixel in the 88x88 area so it is non-flat.
        crops = np.arange(15, dtype=np.uint8)[:, None, None] * np.ones((1, 96, 96), dtype=np.uint8)
        result = suite.preprocess_a(crops)
        indices = [(2 * i * 14 + 28) // 56 for i in range(29)]
        self.assertEqual(indices[1:3], [1, 1])  # half-integer positions round up
        mean = np.float32(sum(indices) * 88 * 88 / (29.0 * 88 * 88 * 255.0))
        expected = (np.array(indices, dtype=np.float32) / np.float32(255) - mean) / np.float32(0.165)
        np.testing.assert_array_equal(result[0, 0, :, 0, 0], expected)
        np.testing.assert_array_equal(result[0, 0, :, 87, 87], expected)
        # Frames never sampled (e.g. 15 -> 29 never skips, so use 57 -> odd frames skipped).
        long_clip = np.random.default_rng(3).integers(0, 256, size=(57, 96, 96), dtype=np.uint8)
        altered = long_clip.copy()
        altered[1::2] = 0
        np.testing.assert_array_equal(suite.preprocess_a(long_clip), suite.preprocess_a(altered))

    def test_border_pixels_do_not_affect_tensor_or_mean(self):
        crops = np.random.default_rng(11).integers(0, 256, size=(20, 96, 96), dtype=np.uint8)
        baseline = suite.preprocess_a(crops)
        altered = crops.copy()
        altered[:, :4, :] = 255
        altered[:, 92:, :] = 0
        altered[:, :, :4] = 255
        altered[:, :, 92:] = 0
        np.testing.assert_array_equal(suite.preprocess_a(altered), baseline)

    def test_brightness_shift_invariance(self):
        crops = np.random.default_rng(5).integers(0, 200, size=(30, 96, 96), dtype=np.uint8)
        for shift in (20, 55):
            with self.subTest(shift=shift):
                np.testing.assert_allclose(suite.preprocess_a(crops + np.uint8(shift)),
                                           suite.preprocess_a(crops), atol=1e-5, rtol=0)
        # The legacy fixed-mean baseline is NOT invariant, which is why it is kept only as a flag.
        fixed = suite.preprocess_a(crops, "fixed_0421")
        shifted = suite.preprocess_a(crops + np.uint8(20), "fixed_0421")
        self.assertGreater(float(np.max(np.abs(fixed - shifted))), 0.1)

    def test_flat_clip_is_zero_and_single_frame_clip_works(self):
        for level in (0, 1, 100, 255):
            with self.subTest(level=level):
                flat = np.full((6, 96, 96), level, dtype=np.uint8)
                np.testing.assert_allclose(suite.preprocess_a(flat), 0, atol=1e-6)
        np.testing.assert_array_equal(suite.preprocess_a(np.zeros((6, 96, 96), dtype=np.uint8)),
                                      np.zeros((1, 1, 29, 88, 88), dtype=np.float32))
        single = np.random.default_rng(1).integers(0, 256, size=(1, 96, 96), dtype=np.uint8)
        np.testing.assert_array_equal(suite.preprocess_a(single), reference_tensor(single))

    def test_fixed_0421_fallback_and_invalid_mode(self):
        crops = np.random.default_rng(2).integers(0, 256, size=(40, 96, 96), dtype=np.uint8)
        indices = np.floor(np.arange(29) * 39 / 28.0 + 0.5).astype(int)
        legacy = ((crops[indices, 4:92, 4:92].astype(np.float32) / np.float32(255)
                   - np.float32(0.421)) / np.float32(0.165))[None, None]
        np.testing.assert_array_equal(suite.preprocess_a(crops, "fixed_0421"), legacy)
        self.assertGreater(float(np.max(np.abs(suite.preprocess_a(crops) - legacy))), 0.1)
        with self.assertRaisesRegex(ValueError, "photometric_mode"):
            suite.preprocess_a(crops, "bogus")
        with self.assertRaisesRegex(ValueError, "photometric_mode"):
            suite.evaluate(suite.load_clips(self.root, "vivek"), self.vocab, photometric_mode="bogus")

    def run_with_session(self, **kwargs):
        seen = []
        self_outer = self

        class Session:
            def __init__(self, path, providers):
                if providers != ["CPUExecutionProvider"]:
                    raise AssertionError(providers)

            def run(self, outputs, inputs):
                self_outer.assertEqual(outputs, ["embedding"])
                self_outer.assertEqual(inputs["video"].shape, (1, 1, 29, 88, 88))
                seen.append(inputs["video"])
                vector = np.zeros((1, 768), dtype=np.float32)
                # Marker pixel offset above the clip mean is 50 * feature levels.
                offset = float(inputs["video"][0, 0, 0, 0, 0]) * .165 * 255
                vector[0, int(round(offset / 50))] = 1
                return [vector]

        with patch.dict(sys.modules, {"onnxruntime": types.SimpleNamespace(InferenceSession=Session)}):
            report = suite.evaluate(suite.load_clips(self.root, "vivek"), self.vocab, onnx="model.onnx", **kwargs)
        return report, seen

    def test_optional_onnx_and_hybrid(self):
        report, seen = self.run_with_session()
        self.assertEqual(set(report["engines"]), {"engine_a", "engine_b", "hybrid"})
        for engine in report["engines"].values():
            self.assertEqual(engine["top1_accuracy"], 2 / 3)
            self.assertEqual(engine["oov_calibration"]["status"], "tested")
            self.assertEqual(engine["oov_calibration"]["score_scale"], "similarity")
        self.assertEqual(report["engines"]["hybrid"]["oov_calibration"]["hybrid_weights"], [0.80, 0.20])
        self.assertEqual(report["photometric_mode"], "clip_meanshift")
        self.assertEqual(report["hybrid_weights"], [0.80, 0.20])
        json.dumps(report, allow_nan=False)
        # Every encoder input is the per-clip mean-shifted tensor of the 4-frame marker clips.
        for tensor in seen:
            self.assertAlmostEqual(float(tensor.astype(np.float64).mean()), 0, delta=1e-5)

    def test_photometric_mode_reaches_encoder_and_report(self):
        for mode, legacy in (("clip_meanshift", False), ("fixed_0421", True)):
            with self.subTest(mode=mode):
                report, seen = self.run_with_session(photometric_mode=mode)
                self.assertEqual(report["photometric_mode"], mode)
                expected = {tuple(suite.preprocess_a(marker_crops(f), mode).ravel()[:5]) for f in range(4)}
                self.assertTrue({tuple(t.ravel()[:5]) for t in seen} <= expected)
                if legacy:
                    # fixed mean keeps the absolute brightness: flat pixels are not 0.
                    self.assertTrue(any(abs(float(t[0, 0, 0, 10, 10])) > 0.1 for t in seen))
                else:
                    self.assertTrue(all(abs(float(t[0, 0, 0, 10, 10])) < 0.01 for t in seen))

    def test_hybrid_uses_80_20_fusion_and_raw_similarity_calibration(self):
        a = np.array([1.0, 2.0, 4.0])
        b = np.array([0.5, 0.1, 0.3])
        z = lambda v: (v - v.mean()) / v.std()
        np.testing.assert_allclose(suite.hybrid_fuse(a, b), 0.80 * z(a) + 0.20 * z(b))
        self.assertEqual(suite.HYBRID_WEIGHTS, (0.80, 0.20))
        with patch.object(suite, "calibrate", wraps=suite.calibrate) as calibrate, \
                patch.object(suite, "hybrid_fuse", wraps=suite.hybrid_fuse) as fuse:
            report, _ = self.run_with_session(subset_size=2)
        hybrid = report["engines"]["hybrid"]
        # 4 per-clip rankings (3 test + 1 oov) plus one per subset test clip.
        self.assertEqual(fuse.call_count, 4 + hybrid["subset"]["test_count"])
        by_call = [(call.args[0], call.args[1]) for call in calibrate.call_args_list]
        self.assertEqual(len(by_call), 3)
        (a_test, a_oov), (b_test, b_oov), (h_test, h_oov) = by_call
        # Test/OOV clips have the same top word for A and B (or ties at zero), so the max
        # raw hybrid similarity is exactly 0.80 * maxA + 0.20 * maxB, never a z-score.
        np.testing.assert_allclose(h_test, 0.80 * np.array(a_test) + 0.20 * np.array(b_test))
        np.testing.assert_allclose(h_oov, 0.80 * np.array(a_oov) + 0.20 * np.array(b_oov))
        self.assertLessEqual(max(h_test + h_oov), 1.0 + 1e-9)
        cal = hybrid["oov_calibration"]
        self.assertEqual(cal["score_scale"], "similarity")
        self.assertIn(cal["OovThresholds"]["tau_sim"], [float(x) for x in
                      sorted(set(h_test + h_oov)) + [float(np.nextafter(v, np.inf)) for v in sorted(set(h_test + h_oov))]])

    def test_hybrid_calibration_feeds_advisor_tau_sim_hybrid(self):
        report, _ = self.run_with_session()
        spec = importlib.util.spec_from_file_location("advisor", Path(__file__).with_name("vocab_and_oov_advisor.py"))
        advisor = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(advisor)
        report["split_counts"]["oov"] = 1
        summary = advisor.summarize(report, json.loads(advisor.DEFAULT_VOCAB.read_text(encoding="utf-8")))
        self.assertIn("tauSimHybrid", summary)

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
        saved = json.loads(out.read_text(encoding="utf-8"))
        self.assertEqual(saved["split_counts"]["test"], 3)
        self.assertEqual(saved["photometric_mode"], "clip_meanshift")
        self.assertEqual(saved["hybrid_weights"], [0.80, 0.20])
        with contextlib.redirect_stdout(io.StringIO()):
            suite.main(["--recordings", str(self.root), "--user", "vivek", "--vocab", str(vocab), "--out", str(out),
                        "--photometric-mode", "fixed_0421"])
        self.assertEqual(json.loads(out.read_text(encoding="utf-8"))["photometric_mode"], "fixed_0421")
        with contextlib.redirect_stderr(io.StringIO()), self.assertRaises(SystemExit):
            suite.main(["--recordings", str(self.root), "--user", "vivek", "--photometric-mode", "nope"])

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
