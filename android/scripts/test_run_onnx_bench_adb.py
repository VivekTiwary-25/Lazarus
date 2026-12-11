import io
import json
import subprocess
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch
from android.scripts.run_onnx_bench_adb import (
    _collect_bench_payloads,
    _run,
    build_adb_command,
    main,
    parse_bench_lines,
    parse_ep_info,
    render_markdown,
    validate_results,
)


class OnnxBenchAdbTests(unittest.TestCase):
    INT8 = (
        "I/LAZARUS_BENCH: LAZARUS_BENCH model=int8 available=true runs=20 "
        "meanMs=4.250000 medianMs=4.100000 p90Ms=5.100000 minMs=3.800000 "
        "maxMs=5.600000 dim=768 norm=1.000000"
    )
    FP32 = (
        "LAZARUS_BENCH model=fp32 available=true runs=20 meanMs=6.250000 "
        "medianMs=6.100000 p90Ms=7.100000 minMs=5.800000 maxMs=7.600000 "
        "dim=768 norm=0.999900"
    )

    def test_parse_ep_info_cpu(self):
        logcat = (
            "12-11 19:20:00.000 123 456 I LAZARUS_ONNX: Visual encoder ready "
            "model=models/vsr_encoder_int8.onnx ep=CPU threads=4"
        )
        self.assertEqual(
            {"model": "models/vsr_encoder_int8.onnx", "ep": "CPU", "threads": 4},
            parse_ep_info(logcat),
        )

    def test_parse_ep_info_xnnpack(self):
        logcat = (
            "I/LAZARUS_ONNX: Visual encoder ready "
            "model=models/vsr_encoder_fp32.onnx ep=XNNPACK threads=2"
        )
        self.assertEqual(
            {"model": "models/vsr_encoder_fp32.onnx", "ep": "XNNPACK", "threads": 2},
            parse_ep_info(logcat),
        )

    def test_parse_ep_info_picks_latest(self):
        for first, last in (("CPU", "XNNPACK"), ("XNNPACK", "CPU")):
            with self.subTest(last=last):
                logcat = (
                    f"I LAZARUS_ONNX: Visual encoder ready model=old.onnx ep={first} threads=2\n"
                    f"I LAZARUS_ONNX: Visual encoder ready model=new.onnx ep={last} threads=4\n"
                    "I LAZARUS_ONNX: Visual encoder ready model=incomplete.onnx ep=CPU\n"
                )
                self.assertEqual(
                    {"model": "new.onnx", "ep": last, "threads": 4},
                    parse_ep_info(logcat),
                )

    def test_parse_ep_info_absent(self):
        for logcat in ("", self.INT8, "I LAZARUS_ONNX: initializing encoder"):
            with self.subTest(logcat=logcat):
                self.assertIsNone(parse_ep_info(logcat))

    def test_main_keeps_markdown_and_adds_only_optional_ep_metadata(self):
        for ep, json_flag in ((None, "--out-json"), ("CPU", "--out-json"),
                              ("XNNPACK", "--json-out")):
            with self.subTest(ep=ep), tempfile.TemporaryDirectory() as directory:
                json_path = Path(directory) / "benchmark.json"
                md_path = Path(directory) / "benchmark.md"
                ep_line = (
                    f"I LAZARUS_ONNX: Visual encoder ready model=models/encoder.onnx "
                    f"ep={ep} threads=4\n"
                ) if ep else ""

                def adb(args, **kwargs):
                    if args == ["logcat", "-c"]:
                        stdout = ""
                    elif args[:3] == ["shell", "am", "start"]:
                        stdout = "WaitTime: 1496\n"
                    elif args[:2] == ["logcat", "-d"]:
                        stdout = self.INT8
                        if "LAZARUS_ONNX:I" in args:
                            stdout = ep_line + stdout
                    elif args == ["shell", "getprop", "ro.product.model"]:
                        stdout = "RMX3392\n"
                    elif args == ["shell", "getprop", "ro.build.version.release"]:
                        stdout = "14\n"
                    else:
                        self.fail(f"Unexpected adb command: {args}")
                    return subprocess.CompletedProcess(args, 0, stdout, "")

                with patch("android.scripts.run_onnx_bench_adb._adb", side_effect=adb), \
                        patch("sys.stdout", new_callable=io.StringIO) as stdout, \
                        patch("sys.stderr", new_callable=io.StringIO) as stderr:
                    status = main(["--serial", "test-device", json_flag, str(json_path),
                                   "--out-md", str(md_path)])

                self.assertEqual(0, status)
                expected_markdown = render_markdown(
                    parse_bench_lines(self.INT8), device_model="RMX3392",
                    android_version="14", wait_time_ms=1496,
                )
                self.assertEqual(expected_markdown, stdout.getvalue())
                self.assertEqual(expected_markdown, md_path.read_text(encoding="utf-8"))
                report = json.loads(json_path.read_text(encoding="utf-8"))
                expected_report = {
                    "serial": "test-device", "deviceModel": "RMX3392",
                    "androidVersion": "14", "waitTimeMs": 1496,
                    "results": parse_bench_lines(self.INT8), "errors": [], "passed": True,
                }
                if ep:
                    expected_report["executionProvider"] = {
                        "model": "models/encoder.onnx", "ep": ep, "threads": 4,
                    }
                self.assertEqual(expected_report, report)
                self.assertEqual(f"# EP: {ep} (threads=4)\n" if ep else "", stderr.getvalue())

    def test_collects_default_threadtime_logcat_format(self):
        logcat = "12-11 19:20:00.000 123 456 I LAZARUS_BENCH: " + self.FP32
        results = parse_bench_lines(_collect_bench_payloads(logcat))
        self.assertEqual(["fp32"], [row["model"] for row in results])

    def test_parse_int8_and_fp32_and_validate(self):
        results = parse_bench_lines(self.INT8 + "\n" + self.FP32)
        self.assertEqual(["int8", "fp32"], [row["model"] for row in results])
        self.assertEqual(768, results[0]["dim"])
        self.assertEqual([], validate_results(results, ""))

    def test_validation_rejects_unavailable_wrong_dim_bad_norm_and_crash(self):
        cases = [
            (self.INT8.replace("available=true", "available=false"), "available is false"),
            (self.INT8.replace("dim=768", "dim=767"), "dim is 767"),
            (self.INT8.replace("norm=1.000000", "norm=1.030000"), "norm is outside"),
        ]
        for line, expected in cases:
            with self.subTest(expected=expected):
                result = parse_bench_lines(line)
                self.assertTrue(any(expected in error for error in validate_results(result, "")))
        results = parse_bench_lines(self.INT8)
        self.assertTrue(any("crash/runtime" in error for error in
                            validate_results(results, "E/AndroidRuntime: FATAL EXCEPTION")))

    def test_markdown_table_includes_device_and_android_details(self):
        result = parse_bench_lines(self.INT8)
        rendered = render_markdown(result, device_model="RMX3392", android_version="14",
                                   wait_time_ms=1496)
        self.assertIn("| RMX3392 | 14 | int8 | true | 20 |", rendered)
        self.assertIn("| 768 | 1.000000 | 1496 |", rendered)

    def test_adb_command_arguments_and_subprocess_invocation(self):
        args = ["shell", "getprop", "ro.product.model"]
        self.assertEqual(["adb", "-s", "serial", *args],
                         build_adb_command(args, serial="serial"))
        remote = ["adb", "-H", "100.68.32.39", "-P", "5038", "-s", "serial", *args]
        self.assertEqual(remote, build_adb_command(args, adb_host="100.68.32.39",
                                                   adb_port=5038, serial="serial"))
        with patch("android.scripts.run_onnx_bench_adb.subprocess.run") as run:
            _run(remote, timeout=3)
        run.assert_called_once_with(remote, capture_output=True, text=True, timeout=3,
                                    check=False)


if __name__ == "__main__":
    unittest.main()
