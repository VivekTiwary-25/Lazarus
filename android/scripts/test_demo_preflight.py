import importlib.util
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest import mock
import zipfile

SCRIPT = Path(__file__).with_name("demo_preflight.py")
spec = importlib.util.spec_from_file_location("demo_preflight", SCRIPT)
preflight = importlib.util.module_from_spec(spec)
spec.loader.exec_module(preflight)


class ApkTests(unittest.TestCase):
    def make_apk(self, path, model_compression=zipfile.ZIP_STORED, omitted=None):
        with zipfile.ZipFile(path, "w") as apk:
            for name in preflight.MODELS + ["assets/icu_vocab_v1.json"] + ["assets/" + c for c in preflight.CLIPS]:
                if name != omitted:
                    apk.writestr(name, b"asset", compress_type=model_compression if name in preflight.MODELS else zipfile.ZIP_DEFLATED)

    def test_models_must_be_present_and_stored(self):
        with tempfile.TemporaryDirectory() as tmp:
            apk = Path(tmp) / "test.apk"
            self.make_apk(apk)
            self.assertEqual(preflight.apk_check(apk)[0], "PASS")
            self.make_apk(apk, zipfile.ZIP_DEFLATED)
            self.assertEqual(preflight.apk_check(apk)[0], "FAIL")
            for model in preflight.MODELS:
                with self.subTest(model=model):
                    self.make_apk(apk, omitted=model)
                    self.assertEqual(preflight.apk_check(apk)[0], "FAIL")
            self.make_apk(apk, omitted="assets/" + preflight.CLIPS[0])
            self.assertEqual(preflight.apk_check(apk)[0], "FAIL")

    def test_missing_apk_fails(self):
        with tempfile.TemporaryDirectory() as tmp:
            self.assertEqual(preflight.apk_check(Path(tmp) / "missing.apk")[0], "FAIL")


class HygieneTests(unittest.TestCase):
    def test_forbidden_paths(self):
        for name in ("x.onnx", "models/a.task", "foo/crops96.bin", "art128.bin", "a/recordings/user/clip.json"):
            with self.subTest(name=name):
                self.assertEqual(preflight.git_hygiene([name])[0], "FAIL")
        self.assertEqual(preflight.git_hygiene(["docs/recordings.md", "src/model.kt"])[0], "PASS")

    def test_pitch_hygiene(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            for name in preflight.PITCH_DOCS:
                path = root / name
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text("Clean pitch\n", encoding="utf-8")
            self.assertEqual(preflight.pitch_hygiene(root)[0], "PASS")
            path = root / preflight.PITCH_DOCS[0]
            for term in ("breakthrough", "world's first", "49 points"):
                with self.subTest(term=term):
                    path.write_text(f"Clean pitch\n{term}\n", encoding="utf-8")
                    status, _, detail = preflight.pitch_hygiene(root)
                    self.assertEqual(status, "FAIL")
                    self.assertIn(f"{preflight.PITCH_DOCS[0]}:2:", detail)
                    self.assertIn("first" if term == "world's first" else term, detail)
            path.unlink()
            self.assertEqual(preflight.pitch_hygiene(root)[0], "FAIL")

    def test_html_mockups_offline(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            self.assertEqual(preflight.html_mockups_offline(root)[0], "WARN")
            directory = root / "docs/ui-mockups"
            directory.mkdir(parents=True)
            for name in preflight.REQUIRED_MOCKUPS:
                (directory / name).write_text("<html>offline</html>", encoding="utf-8")
            self.assertEqual(preflight.html_mockups_offline(root)[0], "PASS")
            (directory / "extra.html").write_text('<script src="https://cdn.example.com/x.js"></script>', encoding="utf-8")
            status, _, detail = preflight.html_mockups_offline(root)
            self.assertEqual(status, "FAIL")
            self.assertIn("https://cdn.example.com", detail)
            (directory / "index.html").unlink()
            self.assertIn("missing index.html", preflight.html_mockups_offline(root)[2])


class PhoneTests(unittest.TestCase):
    def test_battery_boundaries(self):
        for level, status in ((0, "FAIL"), (14, "FAIL"), (15, "WARN"), (29, "WARN"), (30, "PASS"), (100, "PASS"), (101, "FAIL")):
            with self.subTest(level=level):
                self.assertEqual(preflight.parse_battery(f"Current Battery Service state:\n  level: {level}\n")[0], status)
        self.assertEqual(preflight.parse_battery("unknown")[0], "FAIL")

    def test_airplane(self):
        self.assertEqual(preflight.parse_airplane("1\n"), ("PASS", "Airplane mode", "airplane_mode=ON"))
        self.assertEqual(preflight.parse_airplane("0\n")[0], "WARN")
        self.assertEqual(preflight.parse_airplane("null")[0], "FAIL")

    def test_permission(self):
        for value, status in (("true", "PASS"), ("false", "FAIL")):
            self.assertEqual(preflight.parse_permission(f"runtime permissions:\n  android.permission.CAMERA: granted={value}, flags=[]")[0], status)
        self.assertEqual(preflight.parse_permission("android.permission.CAMERA")[0], "FAIL")

    def test_volume(self):
        self.assertEqual(preflight.parse_volume("[v] volume is 0 in range [0..15]")[0], "WARN")
        self.assertEqual(preflight.parse_volume("[v] volume is 7 in range [0..15]")[0], "PASS")
        self.assertEqual(preflight.parse_volume("unknown")[0], "FAIL")

    def test_phone_with_mocked_adb(self):
        outputs = iter(["device", "RMX3392", "14", "level: 30", "5", "1", "package:/data/app/base.apk", "android.permission.CAMERA: granted=true", "3"])
        with mock.patch.object(preflight.subprocess, "run", side_effect=lambda *a, **k: subprocess.CompletedProcess(a[0], 0, next(outputs), "")) as run:
            rows = preflight.phone_checks("serial", "host", 5038, "vivek")
        self.assertTrue(all(row[0] == "PASS" for row in rows), rows)
        self.assertEqual(rows[-1][2], "3 folders for vivek")
        self.assertEqual(run.call_args_list[0].args[0], ["adb", "-H", "host", "-P", "5038", "-s", "serial", "get-state"])
        self.assertIn(["adb", "-H", "host", "-P", "5038", "-s", "serial", "shell", "settings", "get", "system", "volume_music_speaker"],
                      [call.args[0] for call in run.call_args_list])

    def test_phone_audio_and_airplane_states(self):
        for volume, airplane, volume_status, airplane_status in (
                ("0", "1", "WARN", "PASS"), ("8", "0", "PASS", "WARN"),
                ("null", "1", "WARN", "PASS")):
            with self.subTest(volume=volume, airplane=airplane):
                outputs = iter(["device", "RMX3392", "14", "level: 30", volume, airplane,
                                "package:/data/app/base.apk", "android.permission.CAMERA: granted=true", "3"])
                with mock.patch.object(preflight.subprocess, "run", side_effect=lambda *a, **k: subprocess.CompletedProcess(a[0], 0, next(outputs), "")):
                    rows = {name: (status, detail) for status, name, detail in preflight.phone_checks("serial")}
                self.assertEqual(rows["Media volume"][0], volume_status)
                self.assertEqual(rows["Airplane mode"][0], airplane_status)
                if volume == "0":
                    self.assertIn("muted", rows["Media volume"][1])
                if volume == "null":
                    self.assertIn("manually", rows["Media volume"][1])
                if airplane == "0":
                    self.assertIn("airplane_mode=OFF", rows["Airplane mode"][1])


class CliTests(unittest.TestCase):
    def test_actual_repo_only(self):
        proc = subprocess.run([sys.executable, str(SCRIPT), "--repo-only"], cwd=preflight.ROOT, capture_output=True, text=True)
        self.assertEqual(proc.returncode, 0, proc.stdout + proc.stderr)
        self.assertNotIn("FAIL", proc.stdout)
        self.assertNotIn("WARN", proc.stdout)

    def test_explicit_missing_apk_fails(self):
        with tempfile.TemporaryDirectory() as tmp:
            proc = subprocess.run([sys.executable, str(SCRIPT), "--repo-only", "--apk", str(Path(tmp) / "missing.apk")], cwd=preflight.ROOT, capture_output=True, text=True)
            self.assertEqual(proc.returncode, 1, proc.stdout + proc.stderr)
            self.assertIn("FAIL", proc.stdout)


if __name__ == "__main__":
    unittest.main()
