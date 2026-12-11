"""Pulls saved Step 2 debug mouth crops from the phone and prints summary + paths."""
from __future__ import annotations

import subprocess
import sys
from pathlib import Path

REMOTE_DIR = "/sdcard/Android/data/com.lazarus.app/files/debug_crops"


def main() -> int:
    serial = sys.argv[1]
    out_dir = Path(sys.argv[2])
    out_dir.mkdir(parents=True, exist_ok=True)

    ls = subprocess.run(
        ["adb", "-s", serial, "shell", "ls", "-1", REMOTE_DIR],
        capture_output=True, text=True, check=False,
    )
    files = [line.strip() for line in ls.stdout.splitlines() if line.strip() and not line.startswith("ls:")]
    if not files:
        print(f"No files in {REMOTE_DIR}")
        return 1

    for name in files:
        dst = out_dir / name
        subprocess.run(["adb", "-s", serial, "pull", f"{REMOTE_DIR}/{name}", str(dst)], check=False)
        if dst.is_file():
            print(f"PULLED {dst} ({dst.stat().st_size:,} B)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
