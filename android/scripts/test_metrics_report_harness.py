import unittest

from android.scripts.metrics_report_harness import parse_logcat, render_markdown


class MetricsReportHarnessTest(unittest.TestCase):
    def test_parses_realistic_multicategory_logcat(self):
        logcat = """\
12-11 10:00:00.000 I/LAZARUS_VISION: face delegate=GPU results_per_s=24.9 latency_median_ms=24 latency_p90_ms=35 frame_gap_ms=0
12-11 10:00:01.000 I/LAZARUS_ONNX: Visual encoder elapsed 12 ms
12-11 10:00:02.000 I/LAZARUS_ONNX: Visual encoder elapsed 18 ms
12-11 10:00:03.000 I/LAZARUS_BENCH: model=vsr_encoder_int8.onnx available=true runs=20 meanMs=14.2 medianMs=13 p90Ms=19 minMs=10 maxMs=24 dim=768 norm=true
12-11 10:00:04.000 I/LAZARUS_TTS: Playing bundled offline WAV clip clips/en/water.wav (24000 Hz, 100 B)
12-11 10:00:05.000 I/LAZARUS_TTS: Playing bundled offline WAV clip clips/hi/water.wav (24000 Hz, 100 B)
12-11 10:00:06.000 I/LAZARUS_TTS: Playing bundled offline WAV clip clips/kn/water.wav (24000 Hz, 100 B)
12-11 10:00:07.000 I/LAZARUS_TTS: TTS utterance start id=abc
12-11 10:00:08.000 I/LAZARUS_TTS: TTS utterance done id=abc
12-11 10:00:09.000 I/LAZARUS_GAZE: LAZARUS_GAZE confirm zone=LEFT elapsedMs=700 centerArmed=true
12-11 10:00:10.000 I/LAZARUS_GAZE: LAZARUS_GAZE confirm zone=CENTER elapsedMs=900 centerArmed=true
"""
        result = parse_logcat(logcat)
        self.assertEqual("GPU", result["vision"]["delegate"])
        self.assertEqual(24.9, result["vision"]["fps"])
        self.assertEqual(24, result["vision"]["medianLatencyMs"])
        self.assertEqual(35, result["vision"]["p90LatencyMs"])
        self.assertEqual({"count": 2, "meanMs": 15, "medianMs": 15, "p90Ms": 18, "minMs": 12, "maxMs": 18}, result["onnx"])
        self.assertEqual("vsr_encoder_int8.onnx", result["bench"][0]["model"])
        self.assertEqual({"EN": 1, "HI": 1, "KN": 1}, result["tts"]["clipPlaybacks"])
        self.assertEqual(1, result["tts"]["utteranceStarts"])
        self.assertEqual(1, result["tts"]["utteranceCompletions"])
        self.assertEqual(0, result["tts"]["errors"])
        self.assertEqual(2, result["gaze"]["confirmCount"])
        self.assertEqual(800, result["gaze"]["medianConfirmLatencyMs"])
        self.assertFalse(result["gaze"]["centerRearmViolation"])
        self.assertEqual(0, result["crashes"]["crash_count"])

    def test_detects_crashes_and_center_rearm_violation(self):
        result = parse_logcat("""\
E/AndroidRuntime: FATAL EXCEPTION: main
signal SIGSEGV (11)
I/LAZARUS_GAZE: confirm zone=CENTER elapsedMs=812 centerArmed=false
""")
        self.assertEqual(2, result["crashes"]["crash_count"])
        self.assertEqual(2, len(result["crashes"]["excerpts"]))
        self.assertTrue(result["gaze"]["centerRearmViolation"])

    def test_empty_logcat_marks_unmeasured_categories_without_fabrication(self):
        result = parse_logcat("")
        self.assertIsNone(result["vision"])
        self.assertIsNone(result["onnx"])
        self.assertIsNone(result["bench"])
        self.assertIsNone(result["tts"])
        self.assertIsNone(result["gaze"])
        self.assertIn("Untested (no log entries)", render_markdown(result))
        self.assertEqual(0, result["crashes"]["crash_count"])


if __name__ == "__main__":
    unittest.main()
