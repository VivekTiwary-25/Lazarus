"""Run the Engine A ONNX benchmark on an Android device and collect its logcat results."""
from __future__ import annotations

import argparse
import json
import math
import re
import subprocess
import sys
import time
from pathlib import Path
from typing import Any, Sequence

BENCH_RE = re.compile(
    r"^LAZARUS_BENCH model=(\S+) available=(true|false) runs=(\d+) "
    r"meanMs=([+-]?(?:\d+(?:\.\d*)?|\.\d+)(?:[eE][+-]?\d+)?) "
    r"medianMs=([+-]?(?:\d+(?:\.\d*)?|\.\d+)(?:[eE][+-]?\d+)?) "
    r"p90Ms=([+-]?(?:\d+(?:\.\d*)?|\.\d+)(?:[eE][+-]?\d+)?) "
    r"minMs=([+-]?(?:\d+(?:\.\d*)?|\.\d+)(?:[eE][+-]?\d+)?) "
    r"maxMs=([+-]?(?:\d+(?:\.\d*)?|\.\d+)(?:[eE][+-]?\d+)?) "
    r"dim=(\d+) norm=([+-]?(?:\d+(?:\.\d*)?|\.\d+)(?:[eE][+-]?\d+)?)$"
)
CRASH_RE = re.compile(r"FATAL EXCEPTION|AndroidRuntime", re.IGNORECASE)
WAIT_RE = re.compile(r"^WaitTime:\s*(\d+)\s*$", re.MULTILINE)
EP_RE = re.compile(
    r"\bVisual encoder ready model=(\S+) ep=(\S+) threads=(\d+)[ \t\r]*$",
    re.MULTILINE,
)


def build_adb_command(
    args: Sequence[str], *, adb_host: str | None = None, adb_port: int = 5037,
    serial: str | None = None,
) -> list[str]:
    """Build an adb invocation, using adb's global host/port options when requested."""
    command = ["adb"]
    if adb_host:
        command.extend(["-H", adb_host, "-P", str(adb_port)])
    if serial:
        command.extend(["-s", serial])
    command.extend(args)
    return command


def parse_ep_info(logcat: str) -> dict[str, Any] | None:
    """Return the latest complete visual encoder execution-provider information."""
    latest = None
    for match in EP_RE.finditer(logcat):
        latest = match
    if latest is None:
        return None
    model, ep, threads = latest.groups()
    return {"model": model, "ep": ep, "threads": int(threads)}


def parse_bench_lines(logcat: str) -> list[dict[str, Any]]:
    """Parse only complete benchmark payloads in the exact Kotlin summary format."""
    results = []
    for line in logcat.splitlines():
        marker = line.find("LAZARUS_BENCH ")
        if marker < 0:
            continue
        match = BENCH_RE.fullmatch(line[marker:].strip())
        if not match:
            continue
        model, available, runs, *values, dim, norm = match.groups()
        numbers = [float(value) for value in values]
        results.append({
            "model": model,
            "available": available == "true",
            "runs": int(runs),
            "meanMs": numbers[0],
            "medianMs": numbers[1],
            "p90Ms": numbers[2],
            "minMs": numbers[3],
            "maxMs": numbers[4],
            "dim": int(dim),
            "norm": float(norm),
        })
    return results


def validate_results(results: list[dict[str, Any]], logcat: str) -> list[str]:
    errors: list[str] = []
    if CRASH_RE.search(logcat):
        errors.append("Android crash/runtime error detected in logcat")
    if not results:
        errors.append("No strictly formatted LAZARUS_BENCH result found")
    for index, result in enumerate(results, start=1):
        prefix = f"result {index} ({result['model']})"
        if not result["available"]:
            errors.append(f"{prefix}: available is false")
        if result["dim"] != 768:
            errors.append(f"{prefix}: dim is {result['dim']}, expected 768")
        if not math.isfinite(result["norm"]) or not 0.98 <= result["norm"] <= 1.02:
            errors.append(f"{prefix}: norm is outside [0.98, 1.02]")
        if result["runs"] <= 0:
            errors.append(f"{prefix}: runs must be greater than zero")
        latencies = [result[key] for key in ("meanMs", "medianMs", "p90Ms", "minMs", "maxMs")]
        if not all(math.isfinite(value) for value in latencies):
            errors.append(f"{prefix}: latency values must be finite")
        if not (result["minMs"] <= result["medianMs"] <= result["p90Ms"] <= result["maxMs"]):
            errors.append(f"{prefix}: expected minMs <= medianMs <= p90Ms <= maxMs")
    return errors


def render_markdown(
    results: list[dict[str, Any]], *, device_model: str, android_version: str,
    wait_time_ms: int | None,
) -> str:
    lines = [
        "| Device | Android | Model | Available | Runs | Mean (ms) | Median (ms) | P90 (ms) | Min (ms) | Max (ms) | Dim | Norm | WaitTime (ms) |",
        "|---|---|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|",
    ]
    for result in results:
        values = [
            device_model, android_version, result["model"], str(result["available"]).lower(),
            str(result["runs"]), *(f"{result[key]:.6f}" for key in
                ("meanMs", "medianMs", "p90Ms", "minMs", "maxMs")),
            str(result["dim"]), f"{result['norm']:.6f}",
            "N/A" if wait_time_ms is None else str(wait_time_ms),
        ]
        lines.append("| " + " | ".join(values) + " |")
    return "\n".join(lines) + "\n"


def _run(command: Sequence[str], *, timeout: float | None = None) -> subprocess.CompletedProcess[str]:
    return subprocess.run(command, capture_output=True, text=True, timeout=timeout, check=False)


def _adb(args: Sequence[str], *, adb_host: str | None, adb_port: int, serial: str,
         timeout: float | None = None) -> subprocess.CompletedProcess[str]:
    return _run(build_adb_command(args, adb_host=adb_host, adb_port=adb_port, serial=serial), timeout=timeout)


def _payload(line: str) -> str | None:
    match = re.search(r"(?:^|\s)(?:[VDIWEF]/|[VDIWEF]\s+)?LAZARUS_BENCH:\s*", line)
    if match:
        return line[match.end():].strip()
    if line.startswith("LAZARUS_BENCH "):
        return line.strip()
    return None


def _collect_bench_payloads(logcat: str) -> str:
    return "\n".join(payload for line in logcat.splitlines()
                     if (payload := _payload(line)) is not None)


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--adb-host")
    parser.add_argument("--adb-port", type=int, default=5037)
    parser.add_argument("--timeout", type=float, default=90)
    parser.add_argument("--out-json", "--json-out", dest="out_json", type=Path)
    parser.add_argument("--out-md", type=Path)
    options = parser.parse_args(argv)
    if options.timeout <= 0:
        parser.error("--timeout must be greater than zero")

    try:
        cleared = _adb(["logcat", "-c"], adb_host=options.adb_host, adb_port=options.adb_port,
                       serial=options.serial, timeout=15)
        if cleared.returncode:
            raise RuntimeError(f"adb logcat -c failed: {cleared.stderr.strip()}")
        launched = _adb(["shell", "am", "start", "-W", "-n", "com.lazarus.app/.MainActivity",
                         "--ez", "run_onnx_bench", "true"], adb_host=options.adb_host,
                        adb_port=options.adb_port, serial=options.serial, timeout=30)
        if launched.returncode:
            raise RuntimeError(f"activity launch failed: {launched.stderr.strip()}")
        wait_match = WAIT_RE.search(launched.stdout)
        wait_time_ms = int(wait_match.group(1)) if wait_match else None

        deadline = time.monotonic() + options.timeout
        logcat = ""
        while time.monotonic() < deadline:
            captured = _adb(["logcat", "-d", "-s", "LAZARUS_BENCH:I", "LAZARUS_ONNX:I",
                             "AndroidRuntime:E"],
                            adb_host=options.adb_host, adb_port=options.adb_port,
                            serial=options.serial, timeout=min(15, max(1, deadline - time.monotonic())))
            if captured.returncode:
                raise RuntimeError(f"adb logcat collection failed: {captured.stderr.strip()}")
            logcat = captured.stdout
            if parse_bench_lines(_collect_bench_payloads(logcat)):
                break
            time.sleep(min(1, max(0, deadline - time.monotonic())))
        results = parse_bench_lines(_collect_bench_payloads(logcat))
        ep_info = parse_ep_info(logcat)
        errors = validate_results(results, logcat)
        if not results:
            errors.append("benchmark timed out before producing a result")

        def getprop(name: str) -> str:
            completed = _adb(["shell", "getprop", name], adb_host=options.adb_host,
                             adb_port=options.adb_port, serial=options.serial, timeout=15)
            return completed.stdout.strip() if completed.returncode == 0 else "unknown"

        device_model = getprop("ro.product.model")
        android_version = getprop("ro.build.version.release")
        markdown = render_markdown(results, device_model=device_model,
                                   android_version=android_version, wait_time_ms=wait_time_ms)
        print(markdown, end="")
        if ep_info is not None:
            print(f"# EP: {ep_info['ep']} (threads={ep_info['threads']})", file=sys.stderr)
        if errors:
            print("FAIL: " + "; ".join(errors), file=sys.stderr)
        if options.out_json:
            report = {
                "serial": options.serial, "deviceModel": device_model,
                "androidVersion": android_version, "waitTimeMs": wait_time_ms,
                "results": results, "errors": errors, "passed": not errors,
            }
            if ep_info is not None:
                report["executionProvider"] = ep_info
            options.out_json.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
        if options.out_md:
            options.out_md.write_text(markdown, encoding="utf-8")
        return 1 if errors else 0
    except (OSError, subprocess.TimeoutExpired, RuntimeError) as error:
        print(f"FAIL: {error}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
