import io
import unittest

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


if __name__ == "__main__":
    unittest.main()
