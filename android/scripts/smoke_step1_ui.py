"""Automated Step 1 phone UI + offline TTS verification (adapted from CPR Coach phone_ui_test.py)."""
from __future__ import annotations

import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from pathlib import Path

PACKAGE = "com.lazarus.app"
BOUNDS = re.compile(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]")


def adb(serial: str, *args: str) -> str:
    res = subprocess.run(
        ["adb", "-s", serial, *args],
        capture_output=True,
        text=True,
        encoding="utf-8",
        errors="replace",
        timeout=30,
        check=False,
    )
    return res.stdout


def dump_nodes(serial: str) -> list[dict]:
    adb(serial, "shell", "uiautomator", "dump", "/sdcard/lazarus_ui.xml")
    xml = adb(serial, "shell", "cat", "/sdcard/lazarus_ui.xml")
    if "<" not in xml:
        return []
    root = ET.fromstring(xml[xml.index("<"):])
    out = []
    for node in root.iter("node"):
        m = BOUNDS.fullmatch(node.get("bounds", ""))
        if not m:
            continue
        x1, y1, x2, y2 = map(int, m.groups())
        out.append({
            "text": node.get("text", ""),
            "desc": node.get("content-desc", ""),
            "box": (x1, y1, x2, y2),
        })
    return out


def tap_text(serial: str, target: str, wait_s: float = 1.5) -> bool:
    nodes = dump_nodes(serial)
    chosen = next((n for n in nodes if n["text"] == target or n["desc"] == target), None)
    if chosen is None:
        chosen = next((n for n in nodes if target in n["text"]), None)
    if chosen is None:
        return False
    x1, y1, x2, y2 = chosen["box"]
    adb(serial, "shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))
    time.sleep(wait_s)
    return True


def screenshot(serial: str, path: Path) -> None:
    res = subprocess.run(["adb", "-s", serial, "exec-out", "screencap", "-p"], capture_output=True, timeout=30)
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(res.stdout)


def main() -> int:
    serial = sys.argv[1]
    out_dir = Path(sys.argv[2])
    adb(serial, "logcat", "-c")
    adb(serial, "shell", "am", "force-stop", PACKAGE)
    adb(serial, "shell", "am", "start", "-W", "-n", f"{PACKAGE}/.MainActivity")
    time.sleep(2.5)

    assert tap_text(serial, "I need water.", wait_s=1.8), "EN water card not found"
    assert tap_text(serial, "हिंदी", wait_s=0.8), "Hindi pill not found"
    assert tap_text(serial, "मुझे पानी चाहिए।", wait_s=2.0), "HI water card not found"
    assert tap_text(serial, "ಕನ್ನಡ", wait_s=0.8), "Kannada pill not found"
    screenshot(serial, out_dir / "emergency_kn.png")
    assert tap_text(serial, "ನನಗೆ ನೀರು ಬೇಕು.", wait_s=2.5), "KN water card not found"

    assert tap_text(serial, "Word Mode", wait_s=1.0), "Word Mode tab not found"
    assert tap_text(serial, "EN", wait_s=0.6), "EN pill not found in Word Mode"
    assert tap_text(serial, "i", wait_s=0.5), "word 'i' not found"
    assert tap_text(serial, "need", wait_s=0.5), "word 'need' not found"
    assert tap_text(serial, "water", wait_s=0.5), "word 'water' not found"
    screenshot(serial, out_dir / "word_mode_shell.png")
    assert tap_text(serial, "Speak", wait_s=2.5), "Speak button not found"

    logs = adb(serial, "logcat", "-d", "-s", "LAZARUS_TTS:I", "LAZARUS_TTS:W", "LAZARUS_TTS:E")
    print(logs)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
