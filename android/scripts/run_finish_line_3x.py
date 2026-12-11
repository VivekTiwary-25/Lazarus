"""Run the Finish Line smoke sequence and write a truthful private report."""
from __future__ import annotations

import argparse
import json
from pathlib import Path
import subprocess
import sys
from typing import Any

REPO_ROOT = Path(__file__).resolve().parents[2]
SCRIPTS = Path(__file__).resolve().parent


def positive_int(value: str) -> int:
    try:
        number = int(value)
    except ValueError as exc:
        raise argparse.ArgumentTypeError("must be a positive integer") from exc
    if number < 1:
        raise argparse.ArgumentTypeError("must be a positive integer")
    return number


def run_command(command: list[str]) -> subprocess.CompletedProcess[str]:
    try:
        return subprocess.run(command, capture_output=True, text=True, check=False)
    except (OSError, subprocess.SubprocessError) as exc:
        return subprocess.CompletedProcess(command, 127, "", str(exc))


def parse_preflight(output: str) -> list[dict[str, str]]:
    rows = []
    for line in output.splitlines():
        parts = line.split(None, 2)
        if len(parts) == 3 and parts[0] in {"PASS", "WARN", "FAIL"}:
            rows.append({"status": parts[0], "check": parts[1], "details": parts[2]})
    return rows


def gate(status: str, details: str) -> dict[str, str]:
    return {"status": status, "details": details}


def render_markdown(report: dict[str, Any]) -> str:
    lines = [
        "# Finish Line #8 — 3x Consecutive Run Report",
        "",
        f"**Overall: {report['overall']}**",
        "",
        f"Device serial: `{report['serial'] or 'auto-detected'}`  ",
        f"Requested smoke runs: `{report['runs']}`",
        "",
        "## Gates",
        "",
        "| Gate | Status | Details |",
        "|---|---|---|",
    ]
    for name, result in report["gates"].items():
        detail = str(result["details"]).replace("|", "\\|").replace("\n", " ")
        lines.append(f"| {name} | {result['status']} | {detail} |")
    lines.extend([
        "",
        '## Manual/separate gate',
        "",
        '| Live face VSR accuracy | Manual/separate gate | Not measured by this UI smoke sequence. |',
        "",
        "## Parsed logcat metrics",
        "",
        "```json",
        json.dumps(report["metrics"], indent=2, sort_keys=True),
        "```",
        "",
        "The smoke run verifies UI flows only; this report does not claim recognition accuracy or audible output.",
        "",
    ])
    return "\n".join(lines)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", help="ADB device serial")
    parser.add_argument("--adb-host", help="ADB server host")
    parser.add_argument("--adb-port", type=positive_int, default=5037)
    parser.add_argument("--out-dir", type=Path, required=True, help="Private artifact directory outside this repository")
    parser.add_argument("--runs", type=positive_int, default=3)
    args = parser.parse_args(argv)
    out_dir = args.out_dir.expanduser().resolve()
    if out_dir == REPO_ROOT or REPO_ROOT in out_dir.parents:
        parser.error("--out-dir must be outside the git repository")
    if args.adb_port > 65535:
        parser.error("--adb-port must be <= 65535")

    out_dir.mkdir(parents=True, exist_ok=True)
    gates: dict[str, dict[str, str]] = {}
    preflight_command = [sys.executable, str(SCRIPTS / "demo_preflight.py")]
    if args.serial:
        preflight_command += ["--serial", args.serial]
    if args.adb_host:
        preflight_command += ["--adb-host", args.adb_host]
    preflight_command += ["--adb-port", str(args.adb_port)]
    preflight = run_command(preflight_command)
    preflight_rows = parse_preflight(preflight.stdout)
    preflight_ok = preflight.returncode == 0 and bool(preflight_rows) and all(
        row["status"] != "FAIL" for row in preflight_rows
    )
    gates["Demo preflight"] = gate(
        "PASS" if preflight_ok else "FAIL",
        preflight.stdout.strip() or preflight.stderr.strip() or f"Exited {preflight.returncode}; no check rows parsed",
    )

    adb = ["adb"]
    if args.adb_host:
        adb += ["-H", args.adb_host]
    adb += ["-P", str(args.adb_port)]
    if args.serial:
        adb += ["-s", args.serial]
    clear = run_command(adb + ["logcat", "-c"])
    gates["Clear logcat"] = gate(
        "PASS" if clear.returncode == 0 else "FAIL",
        "Logcat buffer cleared" if clear.returncode == 0 else clear.stderr.strip() or f"Exited {clear.returncode}",
    )

    smoke_out = out_dir / "smoke_artifacts"
    smoke_out.mkdir(parents=True, exist_ok=True)
    smoke_command = [sys.executable, str(SCRIPTS / "smoke_e2e_core.py"), "--runs", str(args.runs), "--out", str(smoke_out)]
    if args.serial:
        smoke_command += ["--serial", args.serial]
    if args.adb_host:
        smoke_command += ["--adb-host", args.adb_host]
    smoke_command += ["--adb-port", str(args.adb_port)]
    smoke = run_command(smoke_command)
    smoke_ok = smoke.returncode == 0
    gates["Smoke runs"] = gate(
        "PASS" if smoke_ok else "FAIL",
        f"{args.runs} consecutive cycle(s) reported success" if smoke_ok else
        (smoke.stdout.strip() + ("\n" + smoke.stderr.strip() if smoke.stderr.strip() else "")) or f"Exited {smoke.returncode}",
    )

    dump = run_command(adb + ["logcat", "-d"])
    logcat_path = out_dir / "finish_line_logcat.txt"
    logcat_path.write_text(dump.stdout if dump.returncode == 0 else "", encoding="utf-8")
    metrics = None
    if dump.returncode == 0:
        from android.scripts.metrics_report_harness import parse_logcat
        metrics = parse_logcat(dump.stdout)
        crash_count = metrics["crashes"]["crash_count"]
        gates["Zero crashes"] = gate("PASS" if crash_count == 0 else "FAIL", f"crash_count={crash_count}")
        gaze = metrics["gaze"]
        if gaze is None:
            gates["Gaze centre re-arm"] = gate("PASS", "No gaze events present; not applicable")
        else:
            violation = gaze["centerRearmViolation"]
            gates["Gaze centre re-arm"] = gate("FAIL" if violation else "PASS", f"centerRearmViolation={violation}")
    else:
        gates["Zero crashes"] = gate("FAIL", dump.stderr.strip() or f"Could not collect logcat; exited {dump.returncode}")
        gates["Gaze centre re-arm"] = gate("FAIL", "Could not evaluate without captured logcat")

    report = {
        "overall": "PASS" if all(item["status"] == "PASS" for item in gates.values()) else "FAIL",
        "serial": args.serial,
        "runs": args.runs,
        "gates": gates,
        "preflight_checks": preflight_rows,
        "metrics": metrics,
        "artifacts": {"logcat": str(logcat_path), "smoke": str(smoke_out)},
    }
    (out_dir / "finish_line_report.json").write_text(json.dumps(report, indent=2, sort_keys=True) + "\n", encoding="utf-8")
    (out_dir / "finish_line_report.md").write_text(render_markdown(report), encoding="utf-8")
    print(f"{report['overall']}: report written to {out_dir}")
    return 0 if report["overall"] == "PASS" else 1


if __name__ == "__main__":
    raise SystemExit(main())
