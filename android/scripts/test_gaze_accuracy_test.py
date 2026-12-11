import unittest

from android.scripts.gaze_accuracy_test import (
    build_adb_command,
    generate_targets,
    parse_confirm_events,
    score_midas,
    score_picks,
)


class GazeAccuracyTest(unittest.TestCase):
    def test_target_sequence_is_balanced_and_deterministic(self):
        first = generate_targets(30, 42)
        self.assertEqual(first, generate_targets(30, 42))
        self.assertEqual(set(first), {"LEFT", "CENTER", "RIGHT", "UP_RETRY"})
        counts = {zone: first.count(zone) for zone in set(first)}
        self.assertEqual({7, 8}, set(counts.values()))

    def test_offline_scoring_handles_hit_miss_timeout_rearm_and_latency(self):
        logs = """\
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
        self.assertTrue(score_midas("", 120)["pass"])
        result = score_midas("I/LAZARUS_GAZE: confirm zone=LEFT elapsedMs=800 centerArmed=true\n", 120)
        self.assertEqual(1, result["falsePositives"])
        self.assertEqual(0.5, result["falsePositivesPerMinute"])
        self.assertFalse(result["pass"])

    def test_adb_options_include_host_port_and_serial(self):
        self.assertEqual(["adb", "-H", "127.0.0.1", "-P", "5037", "-s", "device",
                          "logcat", "-c"],
                         build_adb_command("logcat", "-c", adb_host="127.0.0.1",
                                           adb_port=5037, serial="device"))


if __name__ == "__main__":
    unittest.main()
