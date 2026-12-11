"""Parse captured Lazarus Android logcat metrics without inventing missing results."""
from __future__ import annotations

import argparse
import json
import math
import re
import statistics
from pathlib import Path
from typing import Any

VISION_TAG = "LAZARUS_VISION"
ONNX_TAG = "LAZARUS_ONNX"
BENCH_TAG = "LAZARUS_BENCH"
TTS_TAG = "LAZARUS_TTS"
GAZE_TAG = "LAZARUS_GAZE"

VISION_RE = re.compile(
    r"\bdelegate=(GPU|CPU)\b.*?\b(?:fps|results_per_s)=([\d.]+)"
    r".*?\b(?:medianLatencyMs|latency_median_ms)=([\d.]+)"
    r".*?\b(?:p90LatencyMs|latency_p90_ms)=([\d.]+)", re.I
)
ONNX_RE = re.compile(r"\bVisual encoder elapsed\s+([\d.]+)\s+ms\b", re.I)
BENCH_PAIR_RE = re.compile(r"([A-Za-z][A-Za-z0-9_]*)=([^\s,]+)")
GAZE_RE = re.compile(
    r"\bconfirm\s+zone=(LEFT|CENTER|RIGHT|UP_RETRY)\s+elapsedMs=(\d+)\s+"
    r"centerArmed=(true|false)\b", re.I
)
CRASH_RE = re.compile(r"FATAL EXCEPTION|AndroidRuntime|SIGSEGV|SIGABRT|ANR in com\.lazarus\.app", re.I)
def _tag_payload(line: str, tag: str) -> str | None:
    match = re.search(r"(?:^|\s)(?:[VDIWEF]/)?" + re.escape(tag) + r":", line)
    return None if match is None else line[match.end():]




def _percentile(values: list[float], percentile: float) -> float:
    """Nearest-rank percentile, matching the common Android benchmark convention."""
    ordered = sorted(values)
    return ordered[max(0, math.ceil(percentile * len(ordered)) - 1)]


def parse_logcat(text: str) -> dict[str, Any]:
    vision_rows: list[dict[str, Any]] = []
    onnx_values: list[float] = []
    bench_rows: list[dict[str, str]] = []
    clips = {lang: 0 for lang in ("EN", "HI", "KN")}
    utterance_starts = utterance_completions = tts_errors = 0
    tts_entries = 0
    gaze_rows: list[dict[str, Any]] = []
    crashes: list[str] = []

    for line in text.splitlines():
        vision_line = _tag_payload(line, VISION_TAG)
        if vision_line is not None:
            match = VISION_RE.search(vision_line)
            if match:
                vision_rows.append({
                    "delegate": match.group(1).upper(),
                    "fps": float(match.group(2)),
                    "medianLatencyMs": float(match.group(3)),
                    "p90LatencyMs": float(match.group(4)),
                })
        onnx_line = _tag_payload(line, ONNX_TAG)
        if onnx_line is not None:
            match = ONNX_RE.search(onnx_line)
            if match:
                onnx_values.append(float(match.group(1)))
        bench_line = _tag_payload(line, BENCH_TAG)
        if bench_line is not None:
            values = dict(BENCH_PAIR_RE.findall(bench_line))
            if values:
                bench_rows.append(values)
        tts_line = _tag_payload(line, TTS_TAG)
        if tts_line is not None:
            lower = tts_line.lower()
            tts_entries += 1
            if re.search(r"\bPlaying bundled offline WAV clip\b", tts_line, re.I):
                clip_match = re.search(r"clips?/(en|hi|kn)(?:[-_/]|\b)", tts_line, re.I)
                if clip_match:
                    clips[clip_match.group(1).upper()] += 1
            if re.search(r"TTS utterance start\b", tts_line, re.I):
                utterance_starts += 1
            if re.search(r"TTS utterance done\b", tts_line, re.I):
                utterance_completions += 1
            if re.search(r"\b(?:TTS utterance )?error\b|\berrorCode=", lower):
                tts_errors += 1
        gaze_line = _tag_payload(line, GAZE_TAG)
        if gaze_line is not None:
            match = GAZE_RE.search(gaze_line)
            if match:
                gaze_rows.append({
                    "zone": match.group(1).upper(),
                    "elapsedMs": int(match.group(2)),
                    "centerArmed": match.group(3).lower() == "true",
                })
        if CRASH_RE.search(line):
            crashes.append(line)

    vision: dict[str, Any] | None = None
    if vision_rows:
        vision = {
            "count": len(vision_rows),
            "delegate": vision_rows[-1]["delegate"],
            "fps": statistics.mean(row["fps"] for row in vision_rows),
            "medianLatencyMs": statistics.median(row["medianLatencyMs"] for row in vision_rows),
            "p90LatencyMs": statistics.median(row["p90LatencyMs"] for row in vision_rows),
        }

    onnx: dict[str, Any] | None = None
    if onnx_values:
        onnx = {
            "count": len(onnx_values),
            "meanMs": statistics.mean(onnx_values),
            "medianMs": statistics.median(onnx_values),
            "p90Ms": _percentile(onnx_values, 0.9),
            "minMs": min(onnx_values),
            "maxMs": max(onnx_values),
        }

    tts = None if not tts_entries else {
        "clipPlaybacks": clips,
        "utteranceStarts": utterance_starts,
        "utteranceCompletions": utterance_completions,
        "errors": tts_errors,
    }
    gaze = None if not gaze_rows else {
        "confirmCount": len(gaze_rows),
        "medianConfirmLatencyMs": statistics.median(row["elapsedMs"] for row in gaze_rows),
        "centerRearmViolation": any(row["zone"] == "CENTER" and not row["centerArmed"] for row in gaze_rows),
    }
    return {
        "vision": vision,
        "onnx": onnx,
        "bench": bench_rows or None,
        "tts": tts,
        "gaze": gaze,
        "crashes": {"crash_count": len(crashes), "excerpts": crashes},
    }


def render_markdown(metrics: dict[str, Any]) -> str:
    rows = ["| Metric | Measured value |", "|---|---|"]
    categories = (
        ("Vision", metrics["vision"]),
        ("ONNX visual encoder", metrics["onnx"]),
        ("Benchmark", metrics["bench"]),
        ("TTS", metrics["tts"]),
        ("Gaze", metrics["gaze"]),
    )
    for name, result in categories:
        value = "Untested (no log entries)" if result is None else json.dumps(result, sort_keys=True)
        rows.append(f"| {name} | {value} |")
    crash = metrics["crashes"]
    rows.append(f"| Crashes | {crash['crash_count']} |")
    if crash["excerpts"]:
        rows.extend(("", "Crash excerpts:", *[f"- `{line}`" for line in crash["excerpts"]]))
    return "\n".join(rows) + "\n"


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--logcat", required=True, type=Path, help="captured adb logcat text file")
    parser.add_argument("--out-json", type=Path, help="write metrics JSON")
    parser.add_argument("--out-md", type=Path, help="write Markdown summary table")
    args = parser.parse_args(argv)
    try:
        text = args.logcat.read_text(encoding="utf-8", errors="replace")
    except OSError as exc:
        parser.error(f"cannot read logcat file: {exc}")
    metrics = parse_logcat(text)
    if args.out_json:
        args.out_json.write_text(json.dumps(metrics, indent=2, sort_keys=True) + "\n", encoding="utf-8")
    if args.out_md:
        args.out_md.write_text(render_markdown(metrics), encoding="utf-8")
    if not args.out_json and not args.out_md:
        print(render_markdown(metrics), end="")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
