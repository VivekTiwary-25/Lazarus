import contextlib
import importlib.util
import io
import json
from pathlib import Path
import struct
import tempfile
import unittest

spec = importlib.util.spec_from_file_location("recording_audit", Path(__file__).with_name("recording_audit.py"))
audit = importlib.util.module_from_spec(spec)
spec.loader.exec_module(audit)


class RecordingAuditTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        self.vocab = self.root / "vocab.json"
        self.vocab.write_text(json.dumps({"core_40_words": ["water", "help"]}), encoding="utf-8")

    def clip(self, split, word, name, n=10, motion=0.04, pixels=None, art=None):
        folder = self.root / "vivek" / split / name
        folder.mkdir(parents=True)
        meta = {"clip_id": name, "user_id": "vivek", "split": split, "word_id": word,
                "rep": 1, "frame_count": n, "roi_size": 96, "articulatory_dim": 128,
                "start_ms": 1, "end_ms": 2, "peak_motion_energy": motion,
                "eye_to_mouth_scale_ratio": 0.78}
        (folder / "meta.json").write_text(json.dumps(meta), encoding="utf-8")
        (folder / "crops96.bin").write_bytes((pixels or bytes([90, 110])) * (n * 96 * 96 // 2))
        (folder / "art128.bin").write_bytes((art or struct.pack("<128f", 1, *([0] * 127))) * n)
        return folder

    def test_complete_and_cli_json(self):
        for word in ("water", "help"):
            for split in ("train", "test"):
                self.clip(split, word, word)
        self.clip("oov", "elephant", "elephant")
        out = self.root / "out.json"
        with contextlib.redirect_stdout(io.StringIO()) as output:
            status = audit.main(["--recordings", str(self.root), "--user", "vivek", "--vocab", str(self.vocab),
                                 "--min-train", "1", "--min-test", "1", "--out-json", str(out)])
        report = json.loads(out.read_text(encoding="utf-8"))
        self.assertEqual(status, 0)
        self.assertEqual(report["invalid_clips"], 0)
        self.assertEqual(report["oov_clips"], 1)
        self.assertEqual((report["train_words_met"], report["test_words_met"]), (2, 2))
        self.assertEqual(report["checklist"], [])
        self.assertIn("PASS", output.getvalue())

    def test_omitted_metadata_defaults_are_healthy(self):
        folder = self.clip("train", "water", "omitted_defaults")
        path = folder / "meta.json"
        meta = json.loads(path.read_text(encoding="utf-8"))
        for field in ("roi_size", "articulatory_dim", "eye_to_mouth_scale_ratio"):
            del meta[field]
        path.write_text(json.dumps(meta), encoding="utf-8")

        report = audit.audit(self.root, "vivek", ["water"], min_train=1, min_test=0)
        self.assertTrue(report["ok"])
        self.assertEqual(report["invalid_clips"], 0)
        self.assertEqual(report["counts"]["water"], {"train": 1, "test": 0})
        self.assertEqual(report["checklist"], [])
        self.assertEqual(report["total_clips"], 1)
        self.assertEqual(report["clips"][0]["path"], str(folder))
        self.assertEqual(report["clips"][0]["flags"], [])
        self.assertEqual(report["clips"][0]["errors"], [])

    def test_bad_clips_do_not_abort_and_do_not_count(self):
        broken = self.clip("train", "water", "broken")
        (broken / "crops96.bin").write_bytes(b"broken")
        bad = self.clip("train", "water", "bad", n=9, motion=0.01, pixels=bytes([10, 10]),
                        art=struct.pack("<128f", 0.5, *([0] * 127)))
        self.clip("train", "water", "good")
        invalid_meta = self.clip("test", "water", "invalid_meta")
        (invalid_meta / "meta.json").write_text("{", encoding="utf-8")
        report = audit.audit(self.root, "vivek", ["water", "help"], 1, 1)
        by_name = {Path(c["path"]).name: c for c in report["clips"]}
        self.assertIn("CORRUPT_FILE", by_name[broken.name]["flags"])
        self.assertTrue({"TOO_SHORT", "LOW_MOTION", "FLAT_CROP", "DARK_CROP", "BAD_ART_NORM"}.issubset(by_name[bad.name]["flags"]))
        self.assertIn("CORRUPT_META", by_name["invalid_meta"]["flags"])
        self.assertEqual(by_name["good"]["flags"], [])
        self.assertEqual(report["invalid_clips"], 3)
        self.assertEqual(report["counts"]["water"], {"train": 1, "test": 0})
        self.assertEqual(report["checklist"], [{"word": "water", "train_needed": 0, "test_needed": 1},
                                                {"word": "help", "train_needed": 1, "test_needed": 1}])
        with contextlib.redirect_stdout(io.StringIO()) as output:
            status = audit.main(["--recordings", str(self.root), "--user", "vivek", "--vocab", str(self.vocab), "--min-train", "1", "--min-test", "1"])
        self.assertEqual(status, 1)
        self.assertIn("help: train +1, test +1", output.getvalue())

    def test_limits_and_nonfinite(self):
        self.clip("train", "water", "max", n=55, pixels=bytes([225, 235]))
        self.clip("train", "water", "long", n=56, pixels=bytes([235, 245]),
                  art=struct.pack("<128f", float('nan'), *([0] * 127)))
        report = audit.audit(self.root, "vivek", ["water"], 1, 0)
        clips = {Path(c["path"]).name: c["flags"] for c in report["clips"]}
        self.assertEqual(clips["max"], [])
        self.assertTrue({"TOO_LONG", "OVEREXPOSED_CROP", "NONFINITE_ART"}.issubset(clips["long"]))


if __name__ == "__main__":
    unittest.main()
