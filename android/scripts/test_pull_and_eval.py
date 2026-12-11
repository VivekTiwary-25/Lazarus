import base64
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import textwrap
import unittest


SCRIPT = Path(__file__).resolve().with_name("pull_and_eval.ps1")
REPO = SCRIPT.parents[2]


@unittest.skipUnless(os.name == "nt", "Requires Windows PowerShell and .cmd shims")
class PullAndEvalTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.powershell = shutil.which("powershell.exe")
        if cls.powershell is None:
            raise RuntimeError("Windows PowerShell (powershell.exe) is required")

    def setUp(self):
        temporary = tempfile.TemporaryDirectory(prefix="lazarus-pull-test-")
        self.addCleanup(temporary.cleanup)
        self.temp = Path(temporary.name).resolve()
        self.assertFalse(self.temp.is_relative_to(REPO), "Test temp must be outside the repo")
        self.shims = self.temp / "fake tools"
        self.shims.mkdir()
        self.log = self.temp / "calls.jsonl"
        self.out = self.temp / "evaluation output"
        self.user = "test-user_42"
        self.serial = "MOCK-NO-DEVICE"
        # Only this recorder runs: no evaluation modules, recordings, or models are loaded.
        (self.shims / "capture.py").write_text(textwrap.dedent("""\
            import json
            import os
            from pathlib import Path
            import sys

            tool, *args = sys.argv[1:]
            with open(os.environ["PULL_EVAL_TEST_LOG"], "a", encoding="utf-8") as log:
                log.write(json.dumps({"tool": tool, "args": args}) + "\\n")
            if tool == "adb":
                Path(args[-1]).mkdir(parents=True)
            """), encoding="utf-8")
        for tool in ("adb", "python"):
            (self.shims / (tool + ".cmd")).write_text(
                '@echo off\n"%PULL_EVAL_TEST_PYTHON%" "%~dp0capture.py" '
                + tool + ' %*\nexit /b %errorlevel%\n', encoding="utf-8")
        self.env = os.environ.copy()
        self.env.update({
            # Do not inherit PATH: even a regressed guard cannot reach a real adb.
            "PATH": str(self.shims),
            "PATHEXT": ".COM;.EXE;.BAT;.CMD",
            "PULL_EVAL_TEST_LOG": str(self.log),
            "PULL_EVAL_TEST_PYTHON": sys.executable,
        })

    def powershell_run(self, *args):
        return subprocess.run(
            [self.powershell, "-NoLogo", "-NoProfile", "-NonInteractive",
             "-ExecutionPolicy", "Bypass", *map(str, args)],
            cwd=self.shims, env=self.env, capture_output=True, text=True,
            errors="replace", timeout=30,
        )

    def run_pipeline(self, *, out=None, user=None, extra=()):
        return self.powershell_run(
            "-File", SCRIPT, "-Serial", self.serial,
            "-User", self.user if user is None else user,
            "-OutDir", self.out if out is None else out, *extra,
        )

    def calls(self):
        if not self.log.exists():
            return []
        return [json.loads(line) for line in self.log.read_text(encoding="utf-8").splitlines()]

    def assert_rejected_before_tools(self, result, message):
        output = result.stdout + result.stderr
        self.assertNotEqual(0, result.returncode, output)
        self.assertIn(message, output)
        self.assertEqual([], self.calls(), "Validation must precede adb and python")

    def test_powershell_ast_parses_and_declares_cli(self):
        # EncodedCommand avoids PowerShell source quoting of the checkout path.
        command = """
            $tokens = $null
            $errors = $null
            $ast = [System.Management.Automation.Language.Parser]::ParseFile(
                $env:PULL_EVAL_TEST_SCRIPT, [ref]$tokens, [ref]$errors)
            @{
                errors = @($errors | ForEach-Object { $_.Message })
                parameters = @($ast.ParamBlock.Parameters | ForEach-Object {
                    @{ name = $_.Name.VariablePath.UserPath; type = $_.StaticType.Name }
                })
            } | ConvertTo-Json -Depth 4 -Compress
        """
        self.env["PULL_EVAL_TEST_SCRIPT"] = str(SCRIPT)
        encoded = base64.b64encode(command.encode("utf-16-le")).decode("ascii")
        result = self.powershell_run("-EncodedCommand", encoded)
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        parsed = json.loads(result.stdout)
        self.assertEqual([], parsed["errors"])
        parameters = {item["name"]: item["type"] for item in parsed["parameters"]}
        for name in ("Serial", "User", "OnnxPath", "OutDir"):
            with self.subTest(parameter=name):
                self.assertEqual("String", parameters.get(name))
        self.assertEqual("SwitchParameter", parameters.get("RunMagnetEval"))
        self.assertEqual([], self.calls())

    def test_rejects_inside_repo_outdir_before_adb(self):
        for out in (REPO, REPO / "unsafe-evaluation-output"):
            with self.subTest(out=out):
                result = self.run_pipeline(out=out)
                self.assert_rejected_before_tools(result, "outside the git repository")

    def test_rejects_invalid_user_before_adb(self):
        for user in ("../bad", "bad user"):
            with self.subTest(user=user):
                result = self.run_pipeline(user=user)
                self.assert_rejected_before_tools(result, "User must contain only")
        self.assertFalse(self.out.exists(), "Invalid users must not create output directories")

    def test_rejects_existing_destination_before_adb(self):
        destination = self.out / self.user
        destination.mkdir(parents=True)
        sentinel = destination / "keep.txt"
        sentinel.write_text("existing data", encoding="utf-8")
        result = self.run_pipeline()
        self.assert_rejected_before_tools(result, "Destination already exists")
        self.assertEqual("existing data", sentinel.read_text(encoding="utf-8"))

    def assert_pipeline_calls(self, *, onnx=None, magnet=False):
        expected = [{
            "tool": "adb",
            "args": ["-s", self.serial, "pull",
                     f"/sdcard/Android/data/com.lazarus.app/files/recordings/{self.user}",
                     str(self.out / self.user)],
        }]
        common = ["--recordings", str(self.out), "--user", self.user]
        # The audit has no model argument; only model-backed evaluations receive --onnx.
        evaluations = [
            ("recording_audit.py", ["--out-json", str(self.out / "audit.json")]),
            ("eval_suite.py", ["--out", str(self.out / "eval_report.json")]),
            ("sentence_lm_eval.py", ["--out-json", str(self.out / "sentence_lm_eval.json"),
                                     "--out-md", str(self.out / "sentence_lm_eval.md")]),
        ]
        if magnet:
            evaluations.append(("magnet_word_eval.py", [
                "--out-json", str(self.out / "magnet_eval.json"),
                "--out-md", str(self.out / "magnet_eval.md"),
            ]))
        for script, outputs in evaluations:
            args = [str(REPO / "ml-python" / script), *common, *outputs]
            if onnx is not None and script != "recording_audit.py":
                args.extend(["--onnx", str(onnx)])
            expected.append({"tool": "python", "args": args})
        self.assertEqual(expected, self.calls())

    def test_pipeline_forwards_model_and_runs_requested_evaluations(self):
        # A nonexistent path containing spaces checks argv boundaries without a model file.
        onnx = self.temp / "model inputs" / "not a real model.onnx"
        result = self.run_pipeline(extra=("-RunMagnetEval", "-OnnxPath", onnx))
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        magnet_present = (REPO / "ml-python" / "magnet_word_eval.py").is_file()
        self.assert_pipeline_calls(onnx=onnx, magnet=magnet_present)
        if not magnet_present:
            self.assertIn("Magnet evaluation requested but script not found", result.stdout)
        self.assertIn(str(self.out / "eval_report.json"), result.stdout)
        self.assertFalse(onnx.exists())

    def test_pipeline_without_optional_model_or_magnet(self):
        result = self.run_pipeline()
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        self.assert_pipeline_calls()


if __name__ == "__main__":
    unittest.main()
