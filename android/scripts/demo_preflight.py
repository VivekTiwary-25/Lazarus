"""Audit repository assets and an Android phone before the live demo."""
from __future__ import annotations

import argparse
import json
from pathlib import Path
import re
import shlex
import subprocess
import sys
import zipfile

ROOT = Path(__file__).resolve().parents[2]
ASSETS = ROOT / "android/app/src/main/assets"
DEFAULT_APK = ROOT / "android/app/build/outputs/apk/debug/app-debug.apk"
PACKAGE = "com.lazarus.app"
CLIPS = [f"clips/{lang}/P{i:02}.wav" for lang in ("en", "hi", "kn") for i in range(1, 9)]
MODELS = ["assets/models/face_landmarker.task", "assets/models/vsr_encoder_int8.onnx"]
PITCH_DOCS = [
    "docs/PITCH_CHEATSHEET.md", "docs/DEMO_RUNBOOK.md", "docs/DEMO_SCRIPT_3MIN.md",
    "docs/JUDGE_QA_BRIEF.md", "docs/ui-mockups/PITCH_VISUALS.md", "docs/ui-mockups/README.md",
]
PITCH_PATTERN = re.compile(r"\b(?:first|novel|breakthrough)\b|\b49\s*(?:pts?|points?)\b", re.IGNORECASE)
REQUIRED_MOCKUPS = ("index.html", "option_a.html", "option_b.html", "option_c.html")


def result(status, check, detail):
    return (status, check, detail)


def git_hygiene(paths):
    bad = []
    for path in paths:
        parts = path.replace("\\", "/").lower().split("/")
        if (parts[-1].endswith((".onnx", ".task")) or
                parts[-1] in ("crops96.bin", "art128.bin") or "recordings" in parts[:-1]):
            bad.append(path)
    return result("FAIL" if bad else "PASS", "Git hygiene", ", ".join(bad) if bad else "No tracked model binaries or recordings")


def pitch_hygiene(root):
    problems = []
    checked = 0
    for name in PITCH_DOCS:
        path = root / name
        if not path.exists() and name not in PITCH_DOCS[:2]:
            continue
        try:
            text = path.read_text(encoding="utf-8")
        except (OSError, UnicodeError) as exc:
            problems.append(f"{name}: cannot read: {exc}")
            continue
        checked += 1
        for line_number, line in enumerate(text.splitlines(), 1):
            for match in PITCH_PATTERN.finditer(line):
                problems.append(f"{name}:{line_number}: {match.group()}")
    return result("FAIL" if problems else "PASS", "pitch_hygiene",
                  "; ".join(problems) if problems else f"{checked} documents checked")


def html_mockups_offline(root):
    directory = root / "docs/ui-mockups"
    if not directory.is_dir():
        return result("WARN", "html_mockups_offline", "Mockup directory missing")
    problems = [f"missing {name}" for name in REQUIRED_MOCKUPS if not (directory / name).is_file()]
    files = sorted(directory.glob("*.html"))
    for path in files:
        try:
            text = path.read_text(encoding="utf-8")
        except (OSError, UnicodeError) as exc:
            problems.append(f"{path.relative_to(root)}: cannot read: {exc}")
            continue
        for line_number, line in enumerate(text.splitlines(), 1):
            for match in re.finditer(r"https?://[^\s\"'<>]*", line, re.IGNORECASE):
                problems.append(f"{path.relative_to(root)}:{line_number}: {match.group()}")
    return result("FAIL" if problems else "PASS", "html_mockups_offline",
                  "; ".join(problems) if problems else f"{len(files)} offline HTML files checked")


def repo_checks():
    rows = []
    try:
        proc = subprocess.run(["git", "ls-files", "-z"], cwd=ROOT, capture_output=True, check=True)
        rows.append(git_hygiene([p.decode("utf-8", errors="replace") for p in proc.stdout.split(b"\0") if p]))
    except (OSError, subprocess.CalledProcessError) as exc:
        rows.append(result("FAIL", "Git hygiene", f"Cannot list tracked files: {exc}"))
    try:
        vocab = json.loads((ASSETS / "icu_vocab_v1.json").read_text(encoding="utf-8"))
        expected = {"core_40_words": 40, "extended_60_words": 60, "emergency_phrases": 8, "ngram_seed_sentences": 40}
        wrong = [f"{key}: expected {count}" for key, count in expected.items()
                 if not isinstance(vocab.get(key), list) or len(vocab[key]) != count]
        rows.append(result("FAIL" if wrong else "PASS", "Vocabulary", "; ".join(wrong) if wrong else "40 core, 60 extended, 8 phrases, 40 seeds"))
    except (OSError, ValueError, AttributeError) as exc:
        rows.append(result("FAIL", "Vocabulary", f"Cannot parse vocabulary: {exc}"))
    missing = [name for name in CLIPS if not (ASSETS / name).is_file() or (ASSETS / name).stat().st_size == 0]
    rows.append(result("FAIL" if missing else "PASS", "Emergency clips", ", ".join(missing) if missing else "24 non-empty WAV clips"))
    rows.extend((pitch_hygiene(ROOT), html_mockups_offline(ROOT)))
    return rows


def apk_check(path):
    try:
        with zipfile.ZipFile(path) as apk:
            names = MODELS + ["assets/icu_vocab_v1.json"] + ["assets/" + clip for clip in CLIPS]
            missing = [name for name in names if name not in apk.namelist()]
            compressed = [name for name in MODELS if name not in missing and apk.getinfo(name).compress_type != zipfile.ZIP_STORED]
        problems = (["missing: " + ", ".join(missing)] if missing else []) + (["compressed models: " + ", ".join(compressed)] if compressed else [])
        return result("FAIL" if problems else "PASS", "APK assets", "; ".join(problems) if problems else "All assets present; models uncompressed")
    except (OSError, zipfile.BadZipFile) as exc:
        return result("FAIL", "APK assets", f"Cannot open APK: {exc}")


def parse_battery(text):
    match = re.search(r"^\s*level:\s*(\d+)\s*$", text, re.MULTILINE | re.IGNORECASE)
    if not match or not 0 <= int(match.group(1)) <= 100:
        return result("FAIL", "Battery", "Could not determine battery level")
    level = int(match.group(1))
    return result("PASS" if level >= 30 else "WARN" if level >= 15 else "FAIL", "Battery", f"{level}%")


def parse_airplane(text):
    value = text.strip()
    if value == "1":
        return result("PASS", "Airplane mode", "airplane_mode=ON")
    if value == "0":
        return result("WARN", "Airplane mode", "airplane_mode=OFF (enable Airplane Mode before Finish Line / stage demo)")
    return result("FAIL", "Airplane mode", "Could not determine airplane mode")


def parse_permission(text):
    match = re.search(r"android\.permission\.CAMERA:\s*granted=(true|false)\b", text)
    granted = match and match.group(1) == "true"
    return result("PASS" if granted else "FAIL", "Camera permission", "Granted" if granted else "Not granted or unavailable")


def parse_volume(text):
    match = re.search(r"volume is\s+(\d+)\s+in range", text, re.IGNORECASE)
    if not match:
        return result("FAIL", "Media volume", "Could not determine media volume")
    value = int(match.group(1))
    return result("PASS" if value else "WARN", "Media volume", f"{value}" if value else "Muted — raise media volume")


def parse_speaker_volume(text):
    value = text.strip()
    if not value.isdecimal():
        return result("WARN", "Media volume", "Speaker volume unavailable; check media volume manually")
    level = int(value)
    if level == 0:
        return result("WARN", "Media volume", "Media volume is muted (0) — raise phone volume before demo")
    return result("PASS", "Media volume", str(level))


def phone_checks(serial=None, host=None, port=5037, user="vivek"):
    base = ["adb"]
    if host:
        base += ["-H", host]
    base += ["-P", str(port)]
    if serial:
        base += ["-s", serial]

    def adb(*args):
        try:
            proc = subprocess.run(base + list(args), capture_output=True, text=True, timeout=15, check=True)
            return proc.stdout.strip(), None
        except (OSError, subprocess.CalledProcessError, subprocess.TimeoutExpired) as exc:
            return "", str(exc)

    state, error = adb("get-state")
    if error or state != "device":
        return [result("FAIL", "Device", f"Not online: {error or state}")]
    rows = [result("PASS", "Device", "Online")]

    def query(check, parser, *args):
        text, error = adb(*args)
        rows.append(result("FAIL", check, f"ADB command failed: {error}") if error else parser(text))

    model, model_error = adb("shell", "getprop", "ro.product.model")
    version, version_error = adb("shell", "getprop", "ro.build.version.release")
    if model_error or version_error or not model or not version:
        rows.append(result("FAIL", "Phone model", f"Could not read model/version: {model_error or version_error or 'empty output'}"))
    else:
        rows.append(result("PASS" if model in ("RMX3392", "RMX5108") else "FAIL", "Phone model", f"{model}, Android {version}"))
    query("Battery", parse_battery, "shell", "dumpsys", "battery")
    volume, error = adb("shell", "settings", "get", "system", "volume_music_speaker")
    rows.append(result("WARN", "Media volume", f"Speaker volume unavailable; check media volume manually: {error}")
                if error else parse_speaker_volume(volume))
    query("Airplane mode", parse_airplane, "shell", "settings", "get", "global", "airplane_mode_on")
    installed, error = adb("shell", "pm", "path", PACKAGE)
    present = not error and any(line.startswith("package:") for line in installed.splitlines())
    rows.append(result("PASS" if present else "FAIL", "App installed", PACKAGE if present else f"Not installed or unavailable: {error or installed}"))
    query("Camera permission", parse_permission, "shell", "dumpsys", "package", PACKAGE)
    path = f"/sdcard/Android/data/{PACKAGE}/files/recordings/{user}/train"
    # The path is a shell argument on the device, not a host shell command.
    command = f'p={shlex.quote(path)}; if [ -d "$p" ]; then n=0; for d in "$p"/*; do [ -d "$d" ] && n=$((n+1)); done; echo "$n"; else echo 0; fi'
    text, error = adb("shell", command)
    if error or not text.isdecimal():
        rows.append(result("FAIL", "Train clips", f"Could not count folders: {error or text}"))
    else:
        rows.append(result("PASS", "Train clips", f"{text} folders for {user}"))
    return rows


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial")
    parser.add_argument("--adb-host")
    parser.add_argument("--adb-port", type=int, default=5037)
    parser.add_argument("--apk", type=Path)
    parser.add_argument("--user", default="vivek")
    parser.add_argument("--repo-only", action="store_true")
    args = parser.parse_args(argv)
    rows = repo_checks()
    if args.apk is not None or DEFAULT_APK.exists():
        rows.append(apk_check(args.apk if args.apk is not None else DEFAULT_APK))
    if not args.repo_only:
        rows.extend(phone_checks(args.serial, args.adb_host, args.adb_port, args.user))
    print(f"{'STATUS':<6}  {'CHECK':<20}  DETAILS")
    print(f"{'------':<6}  {'-----':<20}  -------")
    for status, check, detail in rows:
        print(f"{status:<6}  {check:<20}  {detail}")
    return int(any(status == "FAIL" for status, _, _ in rows))


if __name__ == "__main__":
    sys.exit(main())
