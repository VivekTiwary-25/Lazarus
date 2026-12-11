import io
import unittest
import tempfile
from argparse import Namespace
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import patch

from android.scripts import gaze_accuracy_test as gaze

from android.scripts.gaze_accuracy_test import (
    _LogcatReader,
    build_adb_command,
    generate_targets,
    parse_confirm_events,
    score_midas,
    score_picks,
)


class _FakeProc:
    def __init__(self, text: str):
        self.stdout = io.StringIO(text)


class GazeAccuracyTest(unittest.TestCase):
    def test_target_sequence_is_balanced_and_deterministic(self):
        first = generate_targets(30, 42)
        self.assertEqual(first, generate_targets(30, 42))
        self.assertEqual(set(first), {"LEFT", "CENTER", "RIGHT", "UP_RETRY"})
        counts = {zone: first.count(zone) for zone in set(first)}
        self.assertEqual({7, 8}, set(counts.values()))

    def test_offline_scoring_handles_hit_miss_timeout_rearm_and_latency(self):
        logs = """\
I/LAZARUS_GAZE_DIAG: calib valid=true center=-0.040 left=-0.170 right=0.090 upBase=0.080 thrL=-0.105 thrR=0.025 thrU=0.240 samples=35/34/36
I/LAZARUS_GAZE_DIAG: diag mode=EMERGENCY iris=0.110 lookL=0.040 lookR=0.220 lookUp=0.090 blink=0.02/0.02 yaw=-1.0 fused=0.156 zone=RIGHT dwell=0.40 armed=true thrL=-0.105 thrR=0.025 thrU=0.240
I/LAZARUS_GAZE: confirm zone=LEFT elapsedMs=100 centerArmed=true
I/LAZARUS_GAZE: confirm zone=CENTER elapsedMs=300 centerArmed=false
I/LAZARUS_GAZE: confirm zone=RIGHT elapsedMs=200 centerArmed=true
"""
        events = parse_confirm_events(logs)
        result = score_picks(["LEFT", "RIGHT", "CENTER", "UP_RETRY"], events)
        self.assertEqual(["HIT", "MISS", "MISS", "TIMEOUT"], [row["status"] for row in result["results"]])
        self.assertEqual(1, result["centerRearmViolationCount"])
        self.assertEqual(200, result["medianConfirmLatencyMs"])
        self.assertEqual(300, result["p90ConfirmLatencyMs"])
        self.assertEqual(1 / 4, result["hitRate"])
        self.assertEqual({"hits": 1, "trials": 1, "accuracy": 1.0}, result["zoneAccuracy"]["LEFT"])

    def test_midas_touch_counts_zero_as_pass_and_positive_as_fail(self):
        diag_only = (
            "I/LAZARUS_GAZE_DIAG: diag mode=EMERGENCY iris=0.010 lookL=0.050 lookR=0.060 "
            "lookUp=0.080 blink=0.02/0.03 yaw=0.0 fused=0.010 zone=CENTER dwell=0.00 armed=false "
            "thrL=-0.105 thrR=0.025 thrU=0.240\n"
        )
        self.assertTrue(score_midas(diag_only, 120)["pass"])
        self.assertTrue(score_midas("", 120)["pass"])
        result = score_midas("I/LAZARUS_GAZE: confirm zone=LEFT elapsedMs=800 centerArmed=true\n", 120)
        self.assertEqual(1, result["falsePositives"])
        self.assertEqual(0.5, result["falsePositivesPerMinute"])
        self.assertFalse(result["pass"])

    def test_logcat_reader_drain_discards_stale_lines_before_trial(self):
        reader = _LogcatReader(_FakeProc(""))
        reader.lines.get(timeout=2)  # consume EOF from empty stream
        reader.lines.put("I/LAZARUS_GAZE: confirm zone=CENTER elapsedMs=720 centerArmed=true\n")
        reader.lines.put("I/LAZARUS_GAZE: confirm zone=LEFT elapsedMs=740 centerArmed=true\n")
        drained = reader.drain()
        self.assertEqual(2, len(drained))
        self.assertIsNone(reader.read(0.01))
        reader.lines.put("I/LAZARUS_GAZE: confirm zone=RIGHT elapsedMs=750 centerArmed=true\n")
        fresh = reader.read(0.5)
        self.assertIn("zone=RIGHT", fresh)

    def test_adb_options_include_host_port_and_serial(self):
        self.assertEqual(["adb", "-H", "127.0.0.1", "-P", "5037", "-s", "device",
                          "logcat", "-c"],
                         build_adb_command("logcat", "-c", adb_host="127.0.0.1",
                                           adb_port=5037, serial="device"))

    def test_each_clear_dumps_and_appends_existing_diagnostics(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "diag.log"
            path.write_text("existing\n", encoding="utf-8")
            options = Namespace(adb_host="host", adb_port=5037, serial="device",
                                diag_log=str(path), trials=1, seed=42, duration_sec=1)
            commands = []
            def run(command, **kwargs):
                commands.append(command)
                if "-d" in command:
                    return SimpleNamespace(stdout="I/LAZARUS_GAZE_DIAG: calib center=0.1\n"
                                                 "I/LAZARUS_GAZE: earlier\n")
                self.assertIn("calib center=0.1", path.read_text(encoding="utf-8"))
                return SimpleNamespace()

            process = unittest.mock.Mock()
            with patch.object(gaze.subprocess, "run", side_effect=run), \
                 patch.object(gaze, "_start_logcat", return_value=process), \
                 patch.object(gaze, "generate_targets", return_value=[]), \
                 patch.object(gaze, "_LogcatReader"):
                gaze._run_picks(options)
                with patch.object(gaze.time, "monotonic", side_effect=[0, 2]):
                    gaze._run_midas(options)

            prefix = ["adb", "-H", "host", "-P", "5037", "-s", "device", "logcat"]
            self.assertEqual([
                prefix + ["-d", "-s", "LAZARUS_GAZE_DIAG:I", "LAZARUS_GAZE:I"],
                prefix + ["-c"],
                prefix + ["-d", "-s", "LAZARUS_GAZE_DIAG:I", "LAZARUS_GAZE:I"],
                prefix + ["-c"],
            ], commands)
            self.assertEqual("existing\n" + (
                "I/LAZARUS_GAZE_DIAG: calib center=0.1\nI/LAZARUS_GAZE: earlier\n"
            ) * 2, path.read_text(encoding="utf-8"))

    def test_live_modes_launch_emergency_after_calibration_or_skip_when_disabled(self):
        for mode in ("picks", "both", "midas"):
            for auto in (True, False):
                with self.subTest(mode=mode, auto=auto):
                    calls = []
                    def run(command, **kwargs):
                        calls.append(command)
                        return SimpleNamespace(stdout="RMX3392")
                    def calibration(options):
                        calls.append("calibration")
                    def dump(options):
                        calls.append("dump")
                    def picks(options):
                        calls.append("picks")
                        return {}
                    def midas(options):
                        calls.append("midas")
                        return {}
                    args = ["--mode", mode, "--force-calib",
                            "--auto-emergency" if auto else "--no-auto-emergency"]
                    with patch.object(gaze.subprocess, "run", side_effect=run), \
                         patch.object(gaze, "_trigger_force_calibration", side_effect=calibration), \
                         patch.object(gaze, "_dump_diag", side_effect=dump), \
                         patch.object(gaze, "_run_picks", side_effect=picks), \
                         patch.object(gaze, "_run_midas", side_effect=midas), \
                         patch("builtins.print") as printed:
                        self.assertEqual(0, gaze.main(args))
                    launch = ["adb", "shell", "am", "start", "-W", "-S", "-n",
                              "com.lazarus.app/.MainActivity", "--es", "start_mode", "emergency"]
                    self.assertLess(calls.index("calibration"), calls.index("dump"))
                    first_test = "midas" if mode == "midas" else "picks"
                    if auto:
                        self.assertLess(calls.index("dump"), calls.index(launch))
                        self.assertLess(calls.index(launch), calls.index(first_test))
                    else:
                        self.assertNotIn(launch, calls)
                    self.assertIn("Hands-Free Gaze bar", str(printed.call_args_list))

    def test_emergency_launch_is_default_and_offline_never_launches(self):
        with patch.object(gaze.subprocess, "run", return_value=SimpleNamespace(stdout="RMX3392")) as run, \
             patch.object(gaze, "_run_picks", return_value={}):
            self.assertEqual(0, gaze.main(["--mode", "picks"]))
        self.assertTrue(any("--es" in call.args[0] and "emergency" in call.args[0]
                            for call in run.call_args_list))
        with tempfile.TemporaryDirectory() as directory:
            log = Path(directory) / "log.txt"
            log.write_text("", encoding="utf-8")
            with patch.object(gaze.subprocess, "run") as run:
                self.assertEqual(0, gaze.main(["--mode", "offline-parse", "--logcat", str(log),
                                              "--targets", "LEFT"]))
                run.assert_not_called()


if __name__ == "__main__":
    unittest.main()
