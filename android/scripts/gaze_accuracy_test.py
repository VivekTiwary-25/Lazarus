"""Interactive on-device gaze accuracy and Midas-touch false-positive runner."""
from __future__ import annotations

import argparse
import json
import math
import random
import re
import queue
import statistics
import subprocess
import sys
import time
from pathlib import Path
from typing import Any, Iterable

ZONES = ("LEFT", "CENTER", "RIGHT", "UP_RETRY")
GAZE_RE = re.compile(
    r"\bconfirm\s+zone=(LEFT|CENTER|RIGHT|UP_RETRY)\s+elapsedMs=(\d+)\s+"
    r"centerArmed=(true|false)\b", re.I
)


def build_adb_command(*args: str, adb: str = "adb", adb_host: str | None = None,
                      adb_port: int | None = None, serial: str | None = None) -> list[str]:
    """Build an adb command, placing server options before the subcommand."""
    command = [adb]
    if adb_host:
        command.extend(("-H", adb_host))
    if adb_port is not None:
        command.extend(("-P", str(adb_port)))
    if serial:
        command.extend(("-s", serial))
    return [*command, *args]


def generate_targets(trials: int = 30, seed: int = 42) -> list[str]:
    """Return a deterministic balanced sequence (zone counts differ by at most one)."""
    if trials < 1:
        raise ValueError("trials must be at least 1")
    targets = [ZONES[i % len(ZONES)] for i in range(trials)]
    random.Random(seed).shuffle(targets)
    return targets


def parse_confirm_events(text: str) -> list[dict[str, Any]]:
    events = []
    for line in text.splitlines():
        match = GAZE_RE.search(line)
        if match:
            events.append({"zone": match.group(1).upper(), "elapsedMs": int(match.group(2)),
                           "centerArmed": match.group(3).lower() == "true"})
    return events


def score_picks(targets: Iterable[str], events: Iterable[dict[str, Any] | None]) -> dict[str, Any]:
    targets, events = list(targets), list(events)
    if len(events) > len(targets):
        raise ValueError("cannot score more confirm events than targets")
    if any(target not in ZONES for target in targets):
        raise ValueError("targets must be one of " + ", ".join(ZONES))
    rows: list[dict[str, Any]] = []
    for index, target in enumerate(targets):
        event = events[index] if index < len(events) else None
        status = "TIMEOUT" if event is None else ("HIT" if event["zone"] == target else "MISS")
        rows.append({"trial": index + 1, "target": target,
                     "status": status, "zone": None if event is None else event["zone"],
                     "elapsedMs": None if event is None else event["elapsedMs"],
                     "centerArmed": None if event is None else event["centerArmed"]})
    hits = sum(row["status"] == "HIT" for row in rows)
    zone_accuracy = {}
    for zone in ZONES:
        zone_rows = [row for row in rows if row["target"] == zone]
        zone_hits = sum(row["status"] == "HIT" for row in zone_rows)
        zone_accuracy[zone] = {"hits": zone_hits, "trials": len(zone_rows),
                               "accuracy": None if not zone_rows else zone_hits / len(zone_rows)}
    latencies = [row["elapsedMs"] for row in rows if row["elapsedMs"] is not None]
    return {
        "trials": len(rows), "hits": hits,
        "hitRate": None if not rows else hits / len(rows),
        "zoneAccuracy": zone_accuracy,
        "medianConfirmLatencyMs": None if not latencies else statistics.median(latencies),
        "p90ConfirmLatencyMs": None if not latencies else _nearest_rank(latencies, .9),
        "centerRearmViolationCount": sum(row["zone"] == "CENTER" and row["centerArmed"] is False for row in rows),
        "results": rows,
    }


def score_midas(text: str, duration_sec: float = 120) -> dict[str, Any]:
    if duration_sec <= 0:
        raise ValueError("duration_sec must be positive")
    count = len(parse_confirm_events(text))
    return {"falsePositives": count, "durationSec": duration_sec,
            "falsePositivesPerMinute": count * 60 / duration_sec,
            "pass": count == 0}


def _nearest_rank(values: list[int], percentile: float) -> int:
    ordered = sorted(values)
    return ordered[max(0, math.ceil(percentile * len(ordered)) - 1)]


def _parse_targets(value: str) -> list[str]:
    candidate = Path(value)
    raw = candidate.read_text(encoding="utf-8") if candidate.is_file() else value
    targets = [piece.strip().upper() for piece in raw.split(",") if piece.strip()]
    if not targets or any(target not in ZONES for target in targets):
        raise ValueError("--targets must be a comma-separated list of " + ", ".join(ZONES))
    return targets


class _LogcatReader:
    def __init__(self, process: subprocess.Popen[str]):
        self.lines: queue.Queue[str | None] = queue.Queue()
        assert process.stdout is not None

        def read_lines() -> None:
            for line in process.stdout:
                self.lines.put(line)
            self.lines.put(None)

        import threading
        threading.Thread(target=read_lines, daemon=True).start()

    def read(self, timeout: float) -> str | None:
        try:
            return self.lines.get(timeout=max(0, timeout))
        except queue.Empty:
            return None

    def drain(self) -> list[str]:
        """Discard any lines queued while waiting for the operator to press Enter."""
        drained: list[str] = []
        while True:
            try:
                item = self.lines.get_nowait()
            except queue.Empty:
                break
            if item is None:
                self.lines.put(None)
                break
            drained.append(item)
        return drained


def _start_logcat(options: argparse.Namespace) -> subprocess.Popen[str]:
    return subprocess.Popen(
        build_adb_command("logcat", "-s", "LAZARUS_GAZE:I", "LAZARUS_GAZE_DIAG:I", **_adb_options(options)),
        stdout=subprocess.PIPE, stderr=subprocess.DEVNULL,
        text=True, encoding="utf-8", errors="replace", bufsize=1,
    )


def _adb_options(options: argparse.Namespace) -> dict[str, Any]:
    return {"adb_host": options.adb_host, "adb_port": options.adb_port, "serial": options.serial}


def _append_diag(diag_path: str | None, lines: Iterable[str]) -> None:
    if not diag_path:
        return
    with Path(diag_path).open("a", encoding="utf-8") as handle:
        for line in lines:
            handle.write(line if line.endswith("\n") else line + "\n")


def _dump_diag(options: argparse.Namespace) -> None:
    result = subprocess.run(
        build_adb_command("logcat", "-d", "-s", "LAZARUS_GAZE_DIAG:I",
                          "LAZARUS_GAZE:I", **_adb_options(options)),
        check=True, capture_output=True, text=True, encoding="utf-8", errors="replace",
    )
    _append_diag(getattr(options, "diag_log", None), result.stdout.splitlines(keepends=True))


def _trigger_force_calibration(options: argparse.Namespace) -> None:
    subprocess.run(
        build_adb_command(
            "shell", "am", "start", "-W", "-S",
            "-n", "com.lazarus.app/.MainActivity",
            "--ez", "force_calib", "true",
            **_adb_options(options),
        ),
        check=True,
    )
    print(
        "Fresh 5-second gaze calibration launched on the phone.\n"
        "Complete CENTRE -> LEFT -> RIGHT calibration, then press Enter.",
        flush=True,
    )
    input("Press Enter once calibration is complete... ")


def _run_picks(options: argparse.Namespace) -> dict[str, Any]:
    targets = generate_targets(options.trials, options.seed)
    _dump_diag(options)
    subprocess.run(build_adb_command("logcat", "-c", **_adb_options(options)), check=True)
    process = _start_logcat(options)
    reader = _LogcatReader(process)
    events: list[dict[str, Any] | None] = []
    diag_log = getattr(options, "diag_log", None)
    try:
        for index, target in enumerate(targets, 1):
            print(f"Trial {index}/{len(targets)} — LOOK AT: {target}", flush=True)
            input("Press Enter when ready to begin this trial... ")
            # Drop any stale confirms/diagnostics emitted while the user looked at the terminal.
            stale = reader.drain()
            _append_diag(diag_log, stale)
            deadline = time.monotonic() + options.trial_timeout
            event = None
            while time.monotonic() < deadline:
                line = reader.read(deadline - time.monotonic())
                if line is None:
                    break
                _append_diag(diag_log, (line,))
                found = parse_confirm_events(line)
                if found:
                    event = found[0]
                    break
            events.append(event)
            result = "TIMEOUT" if event is None else ("HIT" if event["zone"] == target else "MISS")
            print(f"{result}" + ("" if event is None else f" — {event['zone']} in {event['elapsedMs']} ms"), flush=True)
    finally:
        process.terminate()
        process.wait(timeout=5)
    return score_picks(targets, events)


def _run_midas(options: argparse.Namespace) -> dict[str, Any]:
    _dump_diag(options)
    subprocess.run(build_adb_command("logcat", "-c", **_adb_options(options)), check=True)
    process = _start_logcat(options)
    reader = _LogcatReader(process)
    start = time.monotonic()
    false_positives = 0
    diag_log = getattr(options, "diag_log", None)
    try:
        while time.monotonic() - start < options.duration_sec:
            remaining = options.duration_sec - (time.monotonic() - start)
            print(f"Natural reading/blinking — {math.ceil(remaining)} seconds remaining", end="\r", flush=True)
            line = reader.read(min(1.0, remaining))
            if line:
                _append_diag(diag_log, (line,))
                false_positives += len(parse_confirm_events(line))
    finally:
        process.terminate()
        process.wait(timeout=5)
    print()
    return {"falsePositives": false_positives, "durationSec": options.duration_sec,
            "falsePositivesPerMinute": false_positives * 60 / options.duration_sec,
            "pass": false_positives == 0}


def _report(mode: str, picks: dict[str, Any] | None, midas: dict[str, Any] | None) -> dict[str, Any]:
    return {"device": None, "mode": mode, "picks": picks, "midas": midas}


def render_markdown(report: dict[str, Any]) -> str:
    lines = ["# Gaze accuracy results", ""]
    picks = report["picks"]
    if picks is None:
        lines.extend(("## 30-pick accuracy", "Untested"))
    else:
        lines.extend(("## 30-pick accuracy", "",
                      f"- Hit rate: {picks['hits']}/{picks['trials']} ({_display_percent(picks['hitRate'])})",
                      f"- Median / p90 confirm latency: {_display(picks['medianConfirmLatencyMs'])} / {_display(picks['p90ConfirmLatencyMs'])} ms",
                      f"- Centre Re-Arm violations: {picks['centerRearmViolationCount']}",
                      "- Per-target accuracy:"))
        for zone, stats in picks["zoneAccuracy"].items():
            lines.append(f"  - {zone}: {stats['hits']}/{stats['trials']} ({_display_percent(stats['accuracy'])})")
    midas = report["midas"]
    if midas is None:
        lines.extend(("", "## Midas-touch false positives", "Untested"))
    else:
        lines.extend(("", "## Midas-touch false positives", "",
                      f"- False positives: {midas['falsePositives']}",
                      f"- False positives/min: {midas['falsePositivesPerMinute']:.3f}",
                      f"- Result: {'PASS' if midas['pass'] else 'FAIL'}"))
    return "\n".join(lines) + "\n"


def _display(value: Any) -> str:
    return "Untested" if value is None else str(value)


def _display_percent(value: float | None) -> str:
    return "Untested" if value is None else f"{value:.1%}"


def _write_outputs(report: dict[str, Any], json_path: str | None, md_path: str | None) -> None:
    if json_path:
        Path(json_path).write_text(json.dumps(report, indent=2, sort_keys=True) + "\n", encoding="utf-8")
    if md_path:
        Path(md_path).write_text(render_markdown(report), encoding="utf-8")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--mode", choices=("picks", "midas", "both", "offline-parse"), default="both")
    parser.add_argument("--trials", type=int, default=30)
    parser.add_argument("--seed", type=int, default=42)
    parser.add_argument("--trial-timeout", type=float, default=8)
    parser.add_argument("--duration-sec", type=float, default=120)
    parser.add_argument("--adb-host")
    parser.add_argument("--adb-port", type=int)
    parser.add_argument("--serial")
    parser.add_argument("--adb", default="adb")
    parser.add_argument("--logcat")
    parser.add_argument("--targets")
    parser.add_argument("--out-json")
    parser.add_argument("--out-md")
    parser.add_argument("--diag-log", help="Optional path to append raw LAZARUS_GAZE and LAZARUS_GAZE_DIAG lines")
    parser.add_argument("--force-calib", action="store_true",
                        help="Restart the app with --ez force_calib true and wait for fresh calibration before testing")
    parser.add_argument("--auto-emergency", action=argparse.BooleanOptionalAction, default=True,
                        help="Launch Emergency mode for live tests (default: enabled)")
    options = parser.parse_args(argv)
    try:
        if options.mode == "offline-parse":
            if not options.logcat or not options.targets:
                parser.error("offline-parse requires --logcat and --targets")
            text = Path(options.logcat).read_text(encoding="utf-8")
            picks = score_picks(_parse_targets(options.targets), parse_confirm_events(text))
            report = _report("offline-parse", picks, None)
        else:
            if options.trials < 1 or options.trial_timeout <= 0 or options.duration_sec <= 0:
                parser.error("trials, trial-timeout, and duration-sec must be positive")
            subprocess.run(build_adb_command("get-state", **_adb_options(options)), check=True,
                           stdout=subprocess.DEVNULL)
            model = subprocess.run(build_adb_command("shell", "getprop", "ro.product.model",
                                                      **_adb_options(options)), check=True,
                                 capture_output=True, text=True).stdout.strip()
            if model.upper() not in {"RMX3392", "RMX5108"}:
                parser.error(f"unsupported device model {model!r}; expected RMX3392 or RMX5108")
            if options.force_calib:
                _trigger_force_calibration(options)
                _dump_diag(options)
            if options.auto_emergency:
                subprocess.run(
                    build_adb_command(
                        "shell", "am", "start", "-W", "-S", "-n",
                        "com.lazarus.app/.MainActivity", "--es", "start_mode", "emergency",
                        **_adb_options(options),
                    ),
                    check=True,
                )
                print("Gaze-test target: Emergency mode's Hands-Free Gaze bar "
                      "(LEFT, CENTER, RIGHT, UP_RETRY).", flush=True)
            else:
                print("Gaze-test target: switch to the Emergency tab's Hands-Free Gaze bar, "
                      "or mouth a word in Word Mode and wait for the three candidate cards.",
                      flush=True)
            picks = _run_picks(options) if options.mode in ("picks", "both") else None
            midas = _run_midas(options) if options.mode in ("midas", "both") else None
            report = _report(options.mode, picks, midas)
            report["device"] = {"model": model, "serial": options.serial}
        _write_outputs(report, options.out_json, options.out_md)
    except (OSError, subprocess.SubprocessError, ValueError) as error:
        print(f"gaze_accuracy_test: {error}", file=sys.stderr)
        return 2
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
