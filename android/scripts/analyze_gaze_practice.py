"""Summarize local gaze diagnostics without treating predicted zones as ground truth.

Practice JSON supports the gaze_accuracy_test.py picks/zoneAccuracy report format.
Pulling requires the explicit device directory because this checkout defines no practice
export location. Never point outputs at the repository when handling private data.
"""
from __future__ import annotations

import argparse
import json
import math
from pathlib import Path
import re
import subprocess
import sys

REPO = Path(__file__).resolve().parents[2]
TAG = "LAZARUS_GAZE_DIAG"
FIELDS = re.compile(r"(\w+)=([^\s]+)")
ZONES = ("LEFT", "CENTER", "RIGHT", "UP_RETRY")


def number(value):
    try:
        result = float(value)
        return result if math.isfinite(result) else None
    except (TypeError, ValueError):
        return None


def parse_log(text):
    frames, calibrations = [], []
    for line in text.splitlines():
        if TAG not in line:
            continue
        match = re.search(r"\b(diag|calib)\s+", line[line.index(TAG) + len(TAG):])
        if not match:
            continue
        fields = dict(FIELDS.findall(line[line.index(TAG) + len(TAG):][match.end():]))
        if match.group(1) == "calib":
            calib = {key: number(fields.get(key)) for key in
                     ("center", "left", "right", "upBase", "thrL", "thrR", "thrU")}
            calib.update(valid=fields.get("valid") == "true", samples=fields.get("samples"))
            calibrations.append(calib)
        else:
            frame = {key: number(fields.get(key)) for key in
                     ("iris", "lookL", "lookR", "lookUp", "yaw", "fused", "used")}
            if any(frame[key] is None for key in ("iris", "lookL", "lookR", "lookUp", "yaw", "fused")):
                continue
            frame["blend"] = frame["lookR"] - frame["lookL"]
            frame["eye_only"] = .55 * frame["iris"] + .45 * frame["blend"]
            # The selector's unsmoothed fusion, distinct from logged EMA-smoothed fused.
            if frame["used"] is None:
                frame["used"] = frame["eye_only"] - .015 * frame["yaw"]
            frames.append(frame)
    return frames, calibrations


def percentile(values, fraction):
    ordered = sorted(values)
    position = (len(ordered) - 1) * fraction
    low = int(position)
    return ordered[low] + (ordered[math.ceil(position)] - ordered[low]) * (position - low)


def summarize(frames, calibrations, zones):
    stats = {}
    for key in ("iris", "blend", "eye_only", "lookUp", "yaw", "used"):
        values = [frame[key] for frame in frames]
        stats[key] = None if not values else {"min": min(values), "p10": percentile(values, .1),
                                             "median": percentile(values, .5), "p90": percentile(values, .9),
                                             "max": max(values)}
    # A head correction opposes the eye signal if -0.015*yaw points against it.
    opposed = sum(1 for f in frames if f["eye_only"] * f["yaw"] > 0 and .015 * abs(f["yaw"]) > .05)
    recommendation = dict.fromkeys(("leftThreshold", "rightThreshold", "upThreshold", "headYawWeight"))
    calib = calibrations[-1] if calibrations else None
    if calib and calib["valid"]:
        c, left, right, up = (calib[k] for k in ("center", "left", "right", "upBase"))
        if c is not None and left is not None and right is not None and c - left >= .03 and right - c >= .03:
            recommendation["leftThreshold"] = min(c - .5 * (c - left), c - .06)
            recommendation["rightThreshold"] = max(c + .5 * (right - c), c + .06)
        if up is not None:
            recommendation["upThreshold"] = min(.42, max(.24, up + .16))
    return {"frameCount": len(frames), "calibrations": calibrations, "stats": stats,
            "yawOpposedCount": opposed, "zoneAccuracy": zones, "recommendations": recommendation,
            "notes": ["used is logged used when present, otherwise unsmoothed eye_only - 0.015*yaw; fused is EMA-smoothed.",
                      "Thresholds reproduce selector calibration from the latest valid calibration medians; validate on held-out practice.",
                      "headYawWeight: Insufficient samples with independent gaze targets to estimate a weight; predicted zones are not ground truth.",
                      "Diagnostic lines are throttled samples, not all camera frames."]}


def read_practice(directory):
    totals = {}
    for path in sorted(directory.glob("practice_*.json")):
        data = json.loads(path.read_text(encoding="utf-8"))
        picks = data.get("picks") if isinstance(data, dict) and "picks" in data else data
        if not isinstance(picks, dict) or not isinstance(picks.get("zoneAccuracy"), dict):
            raise ValueError(f"Unsupported practice JSON format: {path} (expected zoneAccuracy)")
        for zone, row in picks["zoneAccuracy"].items():
            if zone not in ZONES or not isinstance(row, dict):
                raise ValueError(f"Invalid zone in {path}: {zone}")
            hits, trials = row.get("hits"), row.get("trials")
            if type(hits) is not int or type(trials) is not int or not 0 <= hits <= trials:
                raise ValueError(f"Invalid hit counts in {path}: {zone}")
            total = totals.setdefault(zone, {"hits": 0, "trials": 0})
            total["hits"] += hits
            total["trials"] += trials
    for row in totals.values():
        row["accuracy"] = row["hits"] / row["trials"] if row["trials"] else None
    return totals


def render(report):
    lines = ["# Gaze diagnostic summary", "", f"Diagnostic samples: {report['frameCount']}",
             f"Yaw correction opposed eye direction by >0.05: {report['yawOpposedCount']}", "",
             "| Signal | Min | P10 | Median | P90 | Max |", "|---|---:|---:|---:|---:|---:|"]
    for name, values in report["stats"].items():
        cells = ["Insufficient samples"] * 5 if values is None else [f"{values[k]:.3f}" for k in ("min", "p10", "median", "p90", "max")]
        lines.append("| " + name + " | " + " | ".join(cells) + " |")
    lines += ["", "## Calibration"]
    if report["calibrations"]:
        for index, calib in enumerate(report["calibrations"], 1):
            lines.append(f"- {index}: " + ", ".join(f"{k}={v}" for k, v in calib.items()))
    else:
        lines.append("Insufficient samples (no calibration summary).")
    lines += ["", "## Practice zone hits", "", "| Zone | Hits | Trials | Accuracy |", "|---|---:|---:|---:|"]
    for zone, row in report["zoneAccuracy"].items():
        accuracy = "Insufficient samples" if row["accuracy"] is None else f"{row['accuracy']:.1%}"
        lines.append(f"| {zone} | {row['hits']} | {row['trials']} | {accuracy} |")
    if not report["zoneAccuracy"]:
        lines.append("| No practice data | - | - | Insufficient samples |")
    lines += ["", "## Recommendations", "", "| Parameter | Value |", "|---|---:|"]
    for key, value in report["recommendations"].items():
        lines.append(f"| {key} | {value:.3f} |" if value is not None else f"| {key} | Insufficient samples |")
    lines += ["", *[f"- {note}" for note in report["notes"]], ""]
    return "\n".join(lines)


def outside_repo(path):
    resolved = path.resolve()
    if resolved == REPO or REPO in resolved.parents:
        raise ValueError("out-dir must be outside the git repository")
    return resolved


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--diag-log", type=Path)
    parser.add_argument("--practice-dir", type=Path)
    parser.add_argument("--pull-serial")
    parser.add_argument("--out-dir", type=Path)
    parser.add_argument("--remote-practice-dir", help="Explicit device export directory for adb pull")
    parser.add_argument("--out-md", type=Path)
    parser.add_argument("--out-json", type=Path)
    args = parser.parse_args(argv)
    try:
        if args.out_dir:
            outside_repo(args.out_dir)
        if args.pull_serial:
            if not args.out_dir or not args.remote_practice_dir:
                raise ValueError("--pull-serial requires --out-dir and --remote-practice-dir")
            if args.practice_dir:
                raise ValueError("--pull-serial and --practice-dir are mutually exclusive")
            dest = outside_repo(args.out_dir)
            dest.mkdir(parents=True, exist_ok=False)
            subprocess.run(["adb", "-s", args.pull_serial, "pull", args.remote_practice_dir + "/.", str(dest)], check=True)
            args.practice_dir = dest
        if not args.diag_log and not args.practice_dir:
            raise ValueError("provide --diag-log, --practice-dir, or --pull-serial")
        paths = [args.diag_log] if args.diag_log else []
        if args.practice_dir:
            if not args.practice_dir.is_dir():
                raise ValueError(f"Not a practice directory: {args.practice_dir}")
            paths.extend(sorted(args.practice_dir.glob("*_diag.log")))
        frames, calibs = [], []
        seen = set()
        for path in paths:
            resolved = path.resolve()
            if resolved in seen:
                continue
            seen.add(resolved)
            f, c = parse_log(path.read_text(encoding="utf-8"))
            frames.extend(f)
            calibs.extend(c)
        report = summarize(frames, calibs, read_practice(args.practice_dir) if args.practice_dir else {})
        text = render(report)
        print(text, end="")
        if args.out_md:
            args.out_md.write_text(text, encoding="utf-8")
        if args.out_json:
            args.out_json.write_text(json.dumps(report, indent=2, allow_nan=False) + "\n", encoding="utf-8")
        return 0
    except (OSError, ValueError, subprocess.CalledProcessError) as exc:
        print(f"error: {exc}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
