import contextlib
import io
import json
import math
from pathlib import Path
import sys
import tempfile
from types import SimpleNamespace
import unittest
from unittest.mock import patch

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parent))
import sentence_lm_eval as evaluator


def clip(word, marker=0):
    return {"meta": {"word_id": word, "marker": marker},
            "art": np.ones((1, 128), dtype=np.float32),
            "crops": np.zeros((1, 96, 96), dtype=np.uint8)}


class SentenceLmEvalTest(unittest.TestCase):
    def test_interpolation_and_out_of_vocab_context(self):
        lm = evaluator.IcuNgramLm(["i", "need", "water"],
                                  ["i need water", "i need water", "i need unknown", "unknown water"])
        # Unigram water=3/9, BOS i=3/3, bigram need->water=2/2,
        # trigram i|need->water=2/2 (all denominators include add-k).
        p1 = (3 + .1) / (9 + .3)
        self.assertAlmostEqual(math.exp(lm.scores([])[0]),
                               .8 * (3.1 / 3.3) + .2 * (3.1 / 9.3))
        self.assertAlmostEqual(math.exp(lm.scores(["i", "need"])[2]),
                               .65 * (2.1 / 2.3) + .25 * (2.1 / 2.3) + .10 * p1)
        self.assertAlmostEqual(math.exp(lm.scores(["unknown"])[2]),
                               .8 * (1.1 / 1.3) + .2 * p1)
        self.assertAlmostEqual(math.exp(lm.scores(["absent"])[2]), .8 / 3 + .2 * p1)

    def test_ambiguous_ties_improve_for_water_and_blanket(self):
        words = ["blanket", "i", "need", "water", "zebra"]
        seeds = ["i need water", "i need blanket"]
        records = {"train": [clip(w) for w in words], "test": [clip(w) for w in words], "oov": []}
        with patch.object(evaluator, "resample_b", return_value=np.ones((30, 128))), \
             patch.object(evaluator, "dtw_similarity", return_value=0.5):
            report = evaluator.evaluate(records, {"ngram_seed_sentences": seeds})
        self.assertEqual(report["covered_sentences"], ["i need blanket", "i need water"])
        self.assertGreater(report["delta_lift"]["word_top1_accuracy"], 0)
        self.assertGreater(report["delta_lift"]["sentence_top3_pass_rate"], 0)
        self.assertEqual(report["results"]["visual_lm"]["sentence_top3_passes"], 2)

    def test_onnx_hybrid_scores_before_lm_fusion(self):
        records = {"train": [clip("a"), clip("b")],
                   "test": [clip("a"), clip("b")], "oov": []}
        records["train"][1]["crops"].fill(1)
        records["train"][1]["art"].fill(2)

        class FakeSession:
            def run(self, outputs, inputs):
                vector = np.zeros((1, 768), dtype=np.float32)
                vector[0, int(inputs["video"])] = 1
                return [vector]

        ort = SimpleNamespace(InferenceSession=lambda *args, **kwargs: FakeSession())
        visual_scores = []
        original_rank = evaluator.rank

        def capture_rank(words, visual, lm_scores, alpha):
            if alpha == 0:
                visual_scores.append((words, visual.copy()))
            return original_rank(words, visual, lm_scores, alpha)

        with patch.dict(sys.modules, {"onnxruntime": ort}), \
             patch.object(evaluator, "preprocess_a", side_effect=lambda crops: crops[0, 0, 0]), \
             patch.object(evaluator, "resample_b", side_effect=lambda art: art), \
             patch.object(evaluator, "dtw_similarity", side_effect=lambda query, template: template[0, 0]), \
             patch.object(evaluator, "rank", side_effect=capture_rank):
            report = evaluator.evaluate(records, {"ngram_seed_sentences": ["a b"]}, onnx="fake.onnx")

        self.assertEqual(report["visual_engine"], "hybrid")
        self.assertTrue(visual_scores)
        for words, scores in visual_scores:
            self.assertEqual(words, ["a", "b"])
            np.testing.assert_allclose(scores, [0.6, -0.6])
            self.assertEqual(np.argmax(scores), 0)

    def test_only_test_clips_are_queries_and_combinations_count(self):
        records = {"train": [clip(w, 1) for w in ("i", "need", "water")],
                   "test": [clip("i", 2), clip("i", 3), clip("need", 2), clip("water", 2)], "oov": []}
        calls = []
        def resample(art):
            calls.append(id(art))
            return np.ones((30, 128))
        with patch.object(evaluator, "resample_b", side_effect=resample), \
             patch.object(evaluator, "dtw_similarity", return_value=0.5):
            report = evaluator.evaluate(records, {"ngram_seed_sentences": ["i need water", "i need blanket"]})
        self.assertEqual(report["covered_sentences"], ["i need water"])
        self.assertEqual(report["sentence_combinations"], 2)
        self.assertEqual(report["word_occurrences"], 6)
        self.assertEqual(len(calls), 7)
        for c in records["train"] + records["test"]:
            self.assertEqual(calls.count(id(c["art"])), 1)

    def test_insufficient_and_cli_output(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            vocab = root / "vocab.json"
            vocab.write_text(json.dumps({"ngram_seed_sentences": ["i need water"]}), encoding="utf-8")
            out_json, out_md = root / "out.json", root / "out.md"
            with contextlib.redirect_stdout(io.StringIO()):
                evaluator.main(["--recordings", str(root), "--user", "u", "--vocab", str(vocab),
                                "--out-json", str(out_json), "--out-md", str(out_md)])
            self.assertEqual(json.loads(out_json.read_text(encoding="utf-8"))["status"], "insufficient_data")
            self.assertIn("insufficient_data", out_md.read_text(encoding="utf-8"))

    def test_missing_enrollment_and_alpha_cap(self):
        records = {"train": [clip("i"), clip("need")],
                   "test": [clip("i"), clip("need"), clip("water")], "oov": []}
        with self.assertRaisesRegex(ValueError, "water"):
            evaluator.evaluate(records, {"ngram_seed_sentences": []})
        words = ["a", "b"]
        visual = np.array([1., -1.])
        lm = np.array([-1., 1.])
        self.assertEqual(evaluator.rank(words, visual, lm, 3), evaluator.rank(words, visual, lm, .25))
        self.assertEqual(evaluator.rank(words, visual, lm, -1), evaluator.rank(words, visual, lm, 0))


if __name__ == "__main__":
    unittest.main()
