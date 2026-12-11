"""Deterministic synthetic recorder/ONNX tests; no model or phone required."""
import contextlib
import copy
import io
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import types
import unittest
from unittest.mock import patch

import numpy as np

import magnet_word_eval as magnet


class SyntheticSession:
    """Deliberately brightness-sensitive encoder, not real recognition."""
    def run(self, outputs, inputs):
        if outputs != ["embedding"] or set(inputs) != {"video"}:
            raise AssertionError("Incorrect ONNX input/output names")
        video = inputs["video"]
        if video.shape != (1, 1, 29, 88, 88) or video.dtype != np.float32:
            raise AssertionError("Incorrect encoder tensor")
        frame = video[0, 0].mean(axis=0)
        horizontal = float(frame[:, :44].mean() - frame[:, 44:].mean())
        vertical = float(frame[:44].mean() - frame[44:].mean())
        result = np.zeros((1, 768), dtype=np.float32)
        result[0, :3] = [horizontal + 8 * float(video.mean()), vertical, 0.25]
        return [result]


def clip(word, feature, *, shift=0, rep=0):
    crops = np.full((2, 96, 96), 108 + shift, dtype=np.uint8)
    # Balanced spatial contrast survives mean subtraction without saturation.
    if feature % 4 < 2:
        crops[:, :, :48] -= 15
        crops[:, :, 48:] += 15
    else:
        crops[:, :48, :] -= 15
        crops[:, 48:, :] += 15
    if feature % 2:
        crops = np.flip(crops, axis=2 if feature % 4 < 2 else 1).copy()
    art = np.zeros((2, 128), dtype=np.float32)
    art[:, feature] = 1
    return {"meta": {"user_id": "synthetic", "split": "train", "word_id": word,
                     "frame_count": 2, "clip_id": f"{word}_{rep}"}, "crops": crops, "art": art}


def recordings(*, shifted=True, oov=True):
    words = ("pain", "family", "throat", "water")
    data = {"train": [clip(word, i) for i, word in enumerate(words)],
            "test": [clip(word, i, shift=30 if shifted else 0) for i, word in enumerate(words)],
            "oov": [clip("unseen", 4)] if oov else []}
    for split, clips in data.items():
        for item in clips:
            item["meta"]["split"] = split
    return data


def save_recordings(root, data):
    for split, clips in data.items():
        for i, item in enumerate(clips):
            folder = root / "synthetic" / split / f"clip_{i:03d}"
            folder.mkdir(parents=True)
            (folder / "meta.json").write_text(json.dumps(item["meta"]), encoding="utf-8")
            item["crops"].tofile(folder / "crops96.bin")
            item["art"].astype("<f4").tofile(folder / "art128.bin")


class MagnetEvaluationTests(unittest.TestCase):
    def test_brightness_shift_recovers_accuracy(self):
        unshifted = magnet.evaluate(recordings(shifted=False), session=SyntheticSession())
        shifted = magnet.evaluate(recordings(), session=SyntheticSession())
        self.assertEqual(unshifted["results"]["baseline_fixed_0421"]["top1_correct"], 4)
        baseline = shifted["results"]["baseline_fixed_0421"]
        bright = shifted["results"]["brightness_only"]
        self.assertLess(baseline["top1_correct"], 4)
        self.assertEqual(bright["top1_correct"], 4)
        self.assertEqual(shifted["results"]["engine_a_brightness"]["top1_correct"], 4)
        self.assertEqual(shifted["results"]["brightness_plus_ridge_b_tnorm"]["top1_correct"], 4)
        for item in bright["per_word_accuracy"].values():
            self.assertEqual(item["train_clips"], 1)
            self.assertEqual(item["test_clips"], 1)
            self.assertEqual(item["brightness_shift"], 30)
        for variant in magnet.VARIANTS:
            result = shifted["results"][variant]
            self.assertGreaterEqual(result["top3_correct"], result["top1_correct"])
            self.assertEqual(result["test_clips"], 4)
            self.assertEqual(result["oov_reject_at_10pct_fr"]["oov_clips"], 1)

    def test_preprocessing_matches_sampled_centre_mean_and_half_rounding(self):
        crops = np.broadcast_to(np.arange(15, dtype=np.uint8)[:, None, None], (15, 96, 96)).copy()
        crops[:, :4] = 255
        tensor = magnet.preprocess_brightness(crops)
        indices = np.floor(np.arange(29) * 14 / 28 + 0.5).astype(int)
        expected = (indices.astype(np.float32) / np.float32(255) -
                    np.float32(indices.mean() / 255)) / np.float32(.165)
        np.testing.assert_allclose(tensor[0, 0, :, 0, 0], expected, atol=1e-7)
        shifted = crops.copy()
        shifted[:, 4:92, 4:92] += 30
        np.testing.assert_allclose(tensor, magnet.preprocess_brightness(shifted), atol=2e-7)
        self.assertGreater(float(np.max(np.abs(magnet.preprocess_a(crops, photometric_mode="fixed_0421") -
                                               magnet.preprocess_a(shifted, photometric_mode="fixed_0421")))), .7)

    def test_train_only_fit_ignores_relabelled_and_changed_heldout_clips(self):
        original = recordings()
        first = magnet.evaluate(original, session=SyntheticSession())
        modified = copy.deepcopy(original)
        labels = [c["meta"]["word_id"] for c in modified["test"]]
        for i, item in enumerate(modified["test"]):
            item["meta"]["word_id"] = labels[(i + 1) % len(labels)]
            item["crops"][:] = 22 + i
            item["art"][:] = 0
        modified["oov"][0]["meta"]["word_id"] = "different_oov_label"
        modified["oov"][0]["crops"][:] = 250
        with patch.object(magnet, "fit_ridge", wraps=magnet.fit_ridge) as fit:
            second = magnet.evaluate(modified, session=SyntheticSession())
        self.assertEqual(fit.call_args.args[1], [c["meta"]["word_id"] for c in original["train"]])
        self.assertEqual(first["ridge_loocv"], second["ridge_loocv"])
        self.assertEqual(first["ridge_loocv_best_lambda"], second["ridge_loocv_best_lambda"])
        self.assertEqual(first["engine_b_tnorm_train_cohorts"], second["engine_b_tnorm_train_cohorts"])
        self.assertNotEqual(first["results"]["brightness_only"]["top1_correct"],
                            second["results"]["brightness_only"]["top1_correct"])

    def test_ridge_exact_loocv_matches_explicit_refits(self):
        rng = np.random.default_rng(10421)
        x = magnet.normalize(rng.normal(size=(8, 5)))
        labels = ["family", "pain", "pain", "throat", "family", "pain", "throat", "water"]
        words = sorted(set(labels))
        y = np.asarray([[float(label == word) for word in words] for label in labels])
        alpha, selected, trials = magnet.fit_ridge(x, labels, words)
        expected = []
        for lam, trial in zip(magnet.LAMBDAS, trials):
            loo = []
            for i in range(len(x)):
                keep = np.arange(len(x)) != i
                coefficients = np.linalg.solve(x[keep] @ x[keep].T + lam * np.eye(sum(keep)), y[keep])
                loo.append((x[i] @ x[keep].T) @ coefficients)
            loo = np.asarray(loo)
            correct = int(sum(np.argmax(loo, axis=1) == np.argmax(y, axis=1)))
            mse = float(np.mean((loo - y) ** 2))
            self.assertEqual(trial["top1_correct"], correct)
            self.assertAlmostEqual(trial["mean_squared_error"], mse, places=12)
            expected.append((-correct, mse, lam))
        self.assertEqual(selected, min(expected)[2])
        np.testing.assert_allclose(alpha, np.linalg.solve(x @ x.T + selected * np.eye(len(x)), y), atol=1e-12)

    def test_unequal_one_through_ten_takes_ridge_and_tnorm(self):
        words = [f"word_{i:02d}" for i in range(10)]
        labels = [word for i, word in enumerate(words) for _ in range(i + 1)]
        vectors = np.eye(10)[[words.index(label) for label in labels]]
        alpha, selected, trials = magnet.fit_ridge(vectors, labels, words)
        scores = np.eye(10) @ vectors.T @ alpha
        np.testing.assert_array_equal(np.argmax(scores, axis=1), np.arange(10))
        self.assertIn(selected, magnet.LAMBDAS)
        self.assertEqual([trial["train_clips"] for trial in trials], [55] * 5)
        templates = [np.tile(np.eye(128)[words.index(label)], (30, 1)) for label in labels]
        means, stds, cohorts = magnet.fit_b_tnorm(templates, labels, words)
        np.testing.assert_allclose(means, .5)
        np.testing.assert_allclose(stds, 1e-8)
        for i, word in enumerate(words):
            self.assertEqual(cohorts[word]["impostor_clips"], 55 - (i + 1))
        b = .5 + .5 * np.eye(10)
        np.testing.assert_array_equal(np.argmax((b - means) / stds, axis=1), np.arange(10))

    def test_tnorm_cohort_uses_max_not_mean_of_target_takes(self):
        labels = ["family", "family", "pain", "throat"]
        vectors = magnet.normalize(np.asarray([[1., 0., 0.], [0., 1., 0.],
                                                [.8, .6, 0.], [.1, .2, .97]]))
        templates = [np.tile(v, (30, 1)) for v in vectors]
        means, stds, cohorts = magnet.fit_b_tnorm(templates, labels, sorted(set(labels)))
        maxima = [max(magnet.dtw_similarity(templates[i], templates[j]) for j in (0, 1)) for i in (2, 3)]
        self.assertAlmostEqual(means[0], float(np.mean(maxima)))
        self.assertAlmostEqual(stds[0], float(np.std(maxima)))
        self.assertEqual(cohorts["family"]["impostor_clips"], 2)
        self.assertGreater(stds[0], 0)

    def test_attractors_count_only_wrong_test_top1_and_top_ten(self):
        words = [f"a{i:02d}" for i in range(12)] + ["family", "pain", "throat", "water"]
        labels = ["water"] * 18 + ["pain"]
        predictions = list(range(12)) + [12, 13, 13, 13, 14, 14, 13]
        scores = np.zeros((len(labels), len(words)))
        scores[np.arange(len(labels)), predictions] = 1
        stats = {word: {"train_clips": 1, "test_clips": labels.count(word),
                        "train_mean_brightness": 100, "test_mean_brightness": 130,
                        "brightness_shift": 30} for word in words}
        result = magnet.summarize(words, labels, scores, [], stats)
        self.assertEqual(result["top1_correct"], 1)
        self.assertEqual(result["top3_correct"], 1)
        self.assertEqual(result["tracked_attractors"], {"pain": 3, "family": 1, "throat": 2})
        self.assertEqual(result["top_false_positive_attractors"][:2],
                         [{"word": "pain", "count": 3}, {"word": "throat", "count": 2}])
        self.assertEqual(len(result["top_false_positive_attractors"]), 10)
        self.assertEqual(result["per_word_accuracy"]["water"]["top1_correct"], 0)

    def test_delta_49_tenths_is_not_multiplied_twice(self):
        results = {magnet.VARIANTS[0]: {"top1_accuracy": 32 / 81, "top3_accuracy": 60 / 81},
                   "brightness_only": {"top1_accuracy": 36 / 81, "top3_accuracy": 64 / 81}}
        magnet.add_deltas(results)
        delta = results["brightness_only"]["deltas_vs_baseline"]
        self.assertAlmostEqual(delta["top1_delta_pts"], 400 / 81)
        self.assertEqual(delta["top1_delta_display"], "+4.9 pts")
        self.assertEqual(delta["top3_delta_display"], "+4.9 pts")
        self.assertEqual(results[magnet.VARIANTS[0]]["deltas_vs_baseline"]["top1_delta_display"], "+0.0 pts")

    def test_oov_operating_point_exact_limit_and_ties(self):
        test = list(np.arange(81, dtype=float))
        oov = [0., 3., 7., 7.5, 8., 30., 100.]
        result = magnet.oov_operating_point(test, oov)
        self.assertEqual(result["reject_rate"], 4 / 7)
        self.assertEqual(result["test_fr"], 8 / 81)
        self.assertEqual(sum(s < result["tau"] for s in oov), 4)
        self.assertLessEqual(result["test_fr"], .105)
        tied = magnet.oov_operating_point([.5] * 10, [.5, .4])
        self.assertEqual(tied["reject_rate"], .5)
        self.assertEqual(tied["test_fr"], 0)
        self.assertIsNone(magnet.oov_operating_point([], [.4]))
        self.assertIsNone(magnet.oov_operating_point([.4], []))

    def test_oov_allows_105pct_and_threshold_between_equal_scores(self):
        result = magnet.oov_operating_point(list(range(200)), [20.])
        self.assertEqual(result["reject_rate"], 1)
        self.assertEqual(result["test_fr"], .105)
        self.assertEqual(result["tau"], float(np.nextafter(20., np.inf)))

    def test_empty_oov_and_empty_test_are_explicit(self):
        data = recordings(oov=False)
        result = magnet.evaluate(data, session=SyntheticSession())
        for variant in result["results"].values():
            self.assertIsNone(variant["oov_reject_at_10pct_fr"])
        data["test"] = []
        result = magnet.evaluate(data, session=SyntheticSession())
        for variant in result["results"].values():
            self.assertEqual(variant["status"], "no_test_clips")
            self.assertIsNone(variant["top1_accuracy"])
            self.assertEqual(variant["top1_correct"], 0)
            self.assertIsNone(variant["deltas_vs_baseline"])
        json.dumps(result, allow_nan=False)

    def test_no_onnx_evaluates_b_without_fabricating_a_metrics(self):
        with patch.dict(sys.modules, {"onnxruntime": None}):
            report = magnet.evaluate(recordings())
        self.assertEqual(report["status"], "skipped_no_onnx")
        for name in magnet.VARIANTS[:4]:
            self.assertEqual(report["results"][name]["status"], "skipped_no_onnx")
            self.assertIsNone(report["results"][name]["top1_accuracy"])
            self.assertIsNone(report["results"][name]["top1_correct"])
        for name in magnet.VARIANTS[4:]:
            self.assertEqual(report["results"][name]["top1_correct"], 4)
            self.assertIsNone(report["results"][name]["deltas_vs_baseline"])
        self.assertIsNone(report["ridge_loocv_best_lambda"])
        self.assertIn("skipped_no_onnx", magnet.markdown(report))

    def test_singleton_vocab_skips_unavailable_impostor_normalization(self):
        data = recordings(oov=False)
        data["train"] = data["train"][:1]
        data["test"] = data["test"][:1]
        report = magnet.evaluate(data, session=SyntheticSession())
        self.assertEqual(report["results"]["engine_b_raw"]["top1_correct"], 1)
        for name in ("engine_b_tnorm", "brightness_plus_ridge_b_tnorm"):
            self.assertEqual(report["results"][name]["status"], "skipped_insufficient_train_impostors")
        json.dumps(report, allow_nan=False)

    def test_invalid_enrollment_and_onnx_output_are_rejected(self):
        data = recordings()
        with self.assertRaisesRegex(ValueError, "No train"):
            magnet.evaluate(dict(data, train=[]))
        with self.assertRaisesRegex(ValueError, "missing from train"):
            magnet.evaluate(dict(data, train=data["train"][:1]))
        for value in (np.zeros((1, 10)), np.full((1, 768), np.nan)):
            with self.subTest(shape=value.shape):
                session = types.SimpleNamespace(run=lambda *args: [value])
                with self.assertRaisesRegex(ValueError, "finite with shape"):
                    magnet.evaluate(data, session=session)

    def test_cli_flags_with_and_without_mocked_onnx_and_reports(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            save_recordings(root, recordings(oov=False))
            for use_onnx in (False, True):
                with self.subTest(onnx=use_onnx):
                    output = root / ("with model" if use_onnx else "without model")
                    out_json, out_md = output / "magnet_eval.json", output / "magnet_eval.md"
                    args = ["--recordings", str(root), "--user", "synthetic",
                            "--out-json", str(out_json), "--out-md", str(out_md)]
                    calls = []
                    def session_factory(path, providers):
                        calls.append((path, providers))
                        return SyntheticSession()
                    model_path = root / "model inputs" / "mock.onnx"
                    if use_onnx:
                        args.extend(["--onnx", str(model_path)])
                    with patch.dict(sys.modules, {"onnxruntime": types.SimpleNamespace(InferenceSession=session_factory)}):
                        with contextlib.redirect_stdout(io.StringIO()):
                            self.assertEqual(magnet.main(args), 0)
                    report = json.loads(out_json.read_text(encoding="utf-8"))
                    text = out_md.read_text(encoding="utf-8")
                    self.assertEqual(report["results"]["engine_b_raw"]["top1_correct"], 4)
                    self.assertEqual(report["split_counts"], {"train": 4, "test": 4, "oov": 0})
                    self.assertEqual(report["status"], "tested" if use_onnx else "skipped_no_onnx")
                    self.assertIn("## Per-word accuracy", text)
                    self.assertIn("False-positive attractors", text)
                    self.assertIn("30.000", text)
                    self.assertIn("Test FR <= 10.5%", text)
                    for name in magnet.VARIANTS:
                        self.assertIn(name, text)
                    if use_onnx:
                        self.assertEqual(calls, [(str(model_path), ["CPUExecutionProvider"])])
                        self.assertIn(report["results"]["brightness_only"]["deltas_vs_baseline"]["top1_delta_display"], text)
                    else:
                        self.assertEqual(calls, [])

    def test_cli_real_entrypoint_without_model(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            save_recordings(root, recordings())
            result = subprocess.run([sys.executable, "-B", str(Path(magnet.__file__)),
                                     "--recordings", str(root), "--user", "synthetic",
                                     "--out-json", str(root / "report.json"),
                                     "--out-md", str(root / "report.md")],
                                    capture_output=True, text=True, timeout=10)
            self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
            report = json.loads((root / "report.json").read_text(encoding="utf-8"))
            self.assertEqual(report["results"]["engine_b_raw"]["top1_accuracy"], 1)
            self.assertIn("skipped_no_onnx", result.stdout)

    def test_required_cli_flags(self):
        for missing in ("--recordings", "--user", "--out-json", "--out-md"):
            args = ["--recordings", ".", "--user", "synthetic", "--out-json", "x.json", "--out-md", "x.md"]
            index = args.index(missing)
            del args[index:index + 2]
            with self.subTest(missing=missing), contextlib.redirect_stderr(io.StringIO()):
                with self.assertRaises(SystemExit) as error:
                    magnet.main(args)
                self.assertEqual(error.exception.code, 2)


if __name__ == "__main__":
    unittest.main()
