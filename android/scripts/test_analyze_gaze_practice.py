import contextlib
import io
import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import analyze_gaze_practice as analyzer


CALIB = ("I/LAZARUS_GAZE_DIAG: calib valid=true center=-0.040 left=-0.170 right=0.090 "
         "upBase=0.080 thrL=-0.105 thrR=0.025 thrU=0.240 samples=35/34/36")
DIAG = ("I/LAZARUS_GAZE_DIAG: diag mode=EMERGENCY iris=0.110 lookL=0.040 lookR=0.220 "
        "lookUp=0.090 blink=0.02/0.02 yaw=-1.0 fused=0.156 zone=RIGHT dwell=0.40 "
        "armed=true thrL=-0.105 thrR=0.025 thrU=0.240")


class GazeAnalyzerTest(unittest.TestCase):
    def test_real_log_and_calibration(self):
        frames, calibs = analyzer.parse_log(CALIB + "\n" + DIAG)
        self.assertEqual(len(frames), 1)
        self.assertAlmostEqual(frames[0]["blend"], .18)
        self.assertAlmostEqual(frames[0]["eye_only"], .1415)
        self.assertAlmostEqual(frames[0]["used"], .1565)
        self.assertAlmostEqual(frames[0]["fused"], .156)
        report = analyzer.summarize(frames, calibs, {})
        self.assertEqual(calibs[0]["samples"], "35/34/36")
        self.assertAlmostEqual(report["recommendations"]["leftThreshold"], -.105)
        self.assertAlmostEqual(report["recommendations"]["rightThreshold"], .025)
        self.assertAlmostEqual(report["recommendations"]["upThreshold"], .24)
        self.assertIsNone(report["recommendations"]["headYawWeight"])

    def test_empty_log_outputs(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            log, out_json, out_md = root / "empty.log", root / "report.json", root / "report.md"
            log.write_text("", encoding="utf-8")
            with contextlib.redirect_stdout(io.StringIO()):
                result = analyzer.main(["--diag-log", str(log), "--out-json", str(out_json), "--out-md", str(out_md)])
            self.assertEqual(result, 0)
            data = json.loads(out_json.read_text(encoding="utf-8"))
            self.assertEqual(data["frameCount"], 0)
            self.assertTrue(all(v is None for v in data["recommendations"].values()))
            self.assertIn("Insufficient samples", out_md.read_text(encoding="utf-8"))

    def test_out_dir_inside_repo_rejected_before_pull(self):
        with patch.object(analyzer.subprocess, "run") as run, contextlib.redirect_stderr(io.StringIO()) as err:
            code = analyzer.main(["--pull-serial", "serial", "--remote-practice-dir", "/sdcard/test",
                                  "--out-dir", str(analyzer.REPO / "private")])
        self.assertEqual(code, 2)
        self.assertIn("outside", err.getvalue())
        run.assert_not_called()

    def test_practice_aggregation_and_stats(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            for n, hits in enumerate((2, 1)):
                (root / f"practice_{n}.json").write_text(json.dumps({"picks": {"zoneAccuracy": {
                    "LEFT": {"hits": hits, "trials": 3}}}}), encoding="utf-8")
            (root / "a_diag.log").write_text(DIAG + "\n" + DIAG.replace("yaw=-1.0", "yaw=4.0"), encoding="utf-8")
            output = root / "result.json"
            with contextlib.redirect_stdout(io.StringIO()):
                code = analyzer.main(["--practice-dir", temp, "--out-json", str(output)])
            self.assertEqual(code, 0)
            report = json.loads(output.read_text(encoding="utf-8"))
            self.assertEqual(report["zoneAccuracy"]["LEFT"], {"hits": 3, "trials": 6, "accuracy": .5})
            self.assertEqual(report["yawOpposedCount"], 1)
            self.assertAlmostEqual(report["stats"]["yaw"]["p10"], -.5)

    def test_invalid_calibration_and_nonfinite_frames(self):
        frames, calibs = analyzer.parse_log(CALIB.replace("valid=true", "valid=false") + "\n" +
                                            DIAG.replace("iris=0.110", "iris=NaN"))
        report = analyzer.summarize(frames, calibs, {})
        self.assertFalse(frames)
        self.assertTrue(all(v is None for v in report["recommendations"].values()))

    def test_explicit_used_and_unknown_practice_schema(self):
        frames, _ = analyzer.parse_log(DIAG + " used=0.123")
        self.assertEqual(frames[0]["used"], .123)
        with tempfile.TemporaryDirectory() as temp:
            (Path(temp) / "practice_1.json").write_text('{}', encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "Unsupported practice JSON"):
                analyzer.read_practice(Path(temp))

    def test_pull_requires_remote_path_without_contacting_device(self):
        with tempfile.TemporaryDirectory() as temp, patch.object(analyzer.subprocess, "run") as run:
            with contextlib.redirect_stderr(io.StringIO()):
                code = analyzer.main(["--pull-serial", "serial", "--out-dir", str(Path(temp) / "new")])
            self.assertEqual(code, 2)
            run.assert_not_called()


if __name__ == "__main__":
    unittest.main()
