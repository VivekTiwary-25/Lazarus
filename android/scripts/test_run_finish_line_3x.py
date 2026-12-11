import json
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch

from android.scripts import run_finish_line_3x


PREFLIGHT = """STATUS  CHECK                DETAILS
------  -----                -------
PASS    Phone                RMX3392, Android 14
PASS    Airplane mode        Enabled
"""


class RunFinishLine3xTest(unittest.TestCase):
    def run_mocked(self, out_dir, *, smoke_code=0, logcat=""):
        responses = [
            subprocess.CompletedProcess([], 0, PREFLIGHT, ""),
            subprocess.CompletedProcess([], 0, "", ""),
            subprocess.CompletedProcess([], smoke_code, "smoke output", "smoke error" if smoke_code else ""),
            subprocess.CompletedProcess([], 0, logcat, ""),
        ]
        with patch.object(run_finish_line_3x.subprocess, "run", side_effect=responses) as run:
            code = run_finish_line_3x.main([
                "--serial", "EILZRCFQLZIZ6H6P", "--out-dir", str(out_dir), "--runs", "3"
            ])
        return code, run

    def test_rejects_output_directory_inside_repository(self):
        with self.assertRaises(SystemExit) as error:
            run_finish_line_3x.main(["--out-dir", str(run_finish_line_3x.REPO_ROOT / "unsafe")])
        self.assertEqual(2, error.exception.code)

    def test_clean_three_run_pass_writes_truthful_reports(self):
        with tempfile.TemporaryDirectory() as temp:
            out_dir = Path(temp) / "finish-line"
            code, run = self.run_mocked(out_dir, logcat="I/LAZARUS_GAZE: confirm zone=CENTER elapsedMs=900 centerArmed=true\n")
            self.assertEqual(0, code)
            self.assertEqual(4, run.call_count)
            report = json.loads((out_dir / "finish_line_report.json").read_text(encoding="utf-8"))
            self.assertEqual("PASS", report["overall"])
            self.assertEqual("PASS", report["gates"]["Smoke runs"]["status"])
            self.assertEqual(0, report["metrics"]["crashes"]["crash_count"])
            self.assertIn("Manual/separate gate", (out_dir / "finish_line_report.md").read_text(encoding="utf-8"))
            self.assertTrue((out_dir / "finish_line_logcat.txt").exists())

    def test_crash_detected_fails_with_nonzero_exit(self):
        with tempfile.TemporaryDirectory() as temp:
            out_dir = Path(temp) / "finish-line"
            code, _ = self.run_mocked(out_dir, logcat="E/AndroidRuntime: FATAL EXCEPTION: main\n")
            report = json.loads((out_dir / "finish_line_report.json").read_text(encoding="utf-8"))
            self.assertEqual(1, code)
            self.assertEqual("FAIL", report["overall"])
            self.assertEqual("FAIL", report["gates"]["Zero crashes"]["status"])
            self.assertEqual(1, report["metrics"]["crashes"]["crash_count"])

    def test_failed_smoke_fails_and_is_reported(self):
        with tempfile.TemporaryDirectory() as temp:
            out_dir = Path(temp) / "finish-line"
            code, _ = self.run_mocked(out_dir, smoke_code=1)
            report = json.loads((out_dir / "finish_line_report.json").read_text(encoding="utf-8"))
            self.assertEqual(1, code)
            self.assertEqual("FAIL", report["overall"])
            self.assertEqual("FAIL", report["gates"]["Smoke runs"]["status"])
            markdown = (out_dir / "finish_line_report.md").read_text(encoding="utf-8")
            self.assertIn("Smoke runs | FAIL", markdown)
            self.assertIn("smoke output", markdown)


if __name__ == "__main__":
    unittest.main()
