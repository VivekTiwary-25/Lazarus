"""Phone UI smoke (not recognition accuracy or proof of audible speaker output).

Install the debug APK, unlock the phone, and allow camera access before running.
No APK install, permission grants, recording, or airplane-mode changes are made.
Examples (artifacts contain camera screenshots; keep them private/outside git):
  python scripts/smoke_e2e_core.py --serial EILZRCFQLZIZ6H6P --out C:/Temp/lazarus-smoke
  python scripts/smoke_e2e_core.py --adb-host 100.68.32.39 --adb-port 5037 \
      --serial VCU4AAP7KVN7FQGQ --out C:/Temp/lazarus-remote
"""
from __future__ import annotations

import argparse
from dataclasses import dataclass
from pathlib import Path
import re
import subprocess
import sys
import time
from typing import Callable
import uuid
import xml.etree.ElementTree as ET

PACKAGE = "com.lazarus.app"
REPO_ROOT = Path(__file__).resolve().parents[2]
BOUNDS = re.compile(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]")
LOG_LINE = re.compile(r"^\S+\s+\S+\s+(\d+)\s+\d+\s+([VDIWEF])\s+([^:]+):\s?(.*)$")
ANR = re.compile(r"\bANR in\s+com\.lazarus\.app\b|\bInput dispatching timed out\b")
CRASH = re.compile(r"FATAL EXCEPTION|SIGSEGV|SIGABRT|Fatal signal\s+(?:6|11)\b")
VISION = re.compile(
    r"face delegate=(GPU|CPU) results_per_s=([\d.]+).*camera_fps=([\d.]+) upright_size=(\d+)x(\d+)"
)


class SmokeFailure(RuntimeError):
    pass


@dataclass(frozen=True)
class Adb:
    executable: str
    serial: str = ""
    host: str | None = None
    port: int = 5037

    def command(self, *args: str) -> list[str]:
        command = [self.executable]
        if self.host:
            command += ["-H", self.host]
        command += ["-P", str(self.port)]
        if self.serial:
            command += ["-s", self.serial]
        return command + list(args)

    def run(self, *args: str, binary: bool = False, allow_empty_pid: bool = False) -> str | bytes:
        try:
            result = subprocess.run(self.command(*args), capture_output=True, timeout=30)
        except (OSError, subprocess.TimeoutExpired) as exc:
            raise SmokeFailure(f"ADB {' '.join(args)}: {exc}") from exc
        if result.returncode and not (
            allow_empty_pid and result.returncode == 1 and not result.stdout.strip() and not result.stderr.strip()
        ):
            detail = (result.stderr or result.stdout).decode("utf-8", errors="replace").strip()
            raise SmokeFailure(f"ADB {' '.join(args)} exited {result.returncode}: {detail}")
        return result.stdout if binary else result.stdout.decode("utf-8", errors="replace")


def wait_for(check: Callable[[], object], description: str, timeout: float) -> object:
    deadline = time.monotonic() + timeout
    while True:
        value = check()
        if value:
            return value
        if time.monotonic() >= deadline:
            raise SmokeFailure(f"Timed out: {description}")
        time.sleep(0.3)


def parse_nodes(xml: str) -> list[dict]:
    try:
        root = ET.fromstring(xml[xml.index("<"):])
    except (ValueError, ET.ParseError) as exc:
        raise SmokeFailure(f"Invalid UI hierarchy: {exc}") from exc
    return [node.attrib for node in root.iter("node") if node.get("package") == PACKAGE]


def has_label(node: dict, label: str) -> bool:
    return label in (node.get("text", ""), node.get("content-desc", ""))


class PhoneUi:
    def __init__(self, adb: Adb, token: str, timeout: float):
        self.adb = adb
        self.remote_xml = f"/sdcard/lazarus_smoke_{token}.xml"
        self.timeout = timeout

    def nodes(self) -> list[dict]:
        # Never accept an old hierarchy if uiautomator fails to replace it.
        self.adb.run("shell", "rm", "-f", self.remote_xml)
        self.adb.run("shell", "uiautomator", "dump", self.remote_xml)
        return parse_nodes(self.adb.run("shell", "cat", self.remote_xml))

    def expect(self, label: str) -> None:
        wait_for(lambda: any(has_label(n, label) for n in self.nodes()), f"visible '{label}'", self.timeout)

    def expect_any(self, labels: tuple[str, ...]) -> None:
        wait_for(
            lambda: next((label for label in labels if any(has_label(n, label) for n in self.nodes())), None),
            f"visible one of {labels!r}",
            self.timeout,
        )
    def tap(self, label: str) -> None:
        def locate():
            for node in self.nodes():
                if has_label(node, label) and node.get("enabled") == "true":
                    bounds = BOUNDS.fullmatch(node.get("bounds", ""))
                    if bounds:
                        x1, y1, x2, y2 = map(int, bounds.groups())
                        if x2 > x1 and y2 > y1:
                            return ((x1 + x2) // 2, (y1 + y2) // 2)
            return None
        x, y = wait_for(locate, f"enabled '{label}'", self.timeout)
        self.adb.run("shell", "input", "tap", str(x), str(y))


def save_screenshot(adb: Adb, path: Path) -> None:
    png = adb.run("exec-out", "screencap", "-p", binary=True)
    if not png.startswith(b"\x89PNG\r\n\x1a\n") or len(png) < 32:
        raise SmokeFailure("screencap did not return a PNG")
    path.write_bytes(png)


def app_health_errors(logs: str, pid: str) -> list[str]:
    errors = []
    for line in logs.splitlines():
        match = LOG_LINE.match(line)
        if not match:
            continue
        line_pid, level, tag, message = match.groups()
        tag = tag.strip()
        pid_scoped = line_pid == pid
        package_crash = PACKAGE in line and (CRASH.search(message) or ANR.search(message))
        if package_crash:
            errors.append(line)
        elif pid_scoped and (
            CRASH.search(message)
            or ANR.search(message)
            or (level in "EF" and tag.startswith("LAZARUS_"))
            or (level in "EF" and tag in ("AndroidRuntime", "libc"))
            or (tag == "LAZARUS_TTS" and (
                "speakConfirmed dropped" in message or "TTS pack not installed" in message
            ))
        ):
            errors.append(line)
    return errors

def vision_is_live(logs: str) -> bool:
    ready = re.search(r"FaceLandmarkerEngine initialized delegate=(GPU|CPU) ready=true", logs)
    if not ready:
        return False
    for match in VISION.finditer(logs):
        delegate, results, camera, width, height = match.groups()
        if delegate == ready[1] and float(results) > 0 and float(camera) > 0 and int(width) > 0 and int(height) > 0:
            return True
    return False


def sentence_speech_complete(logs: str) -> bool:
    if not re.search(r"speakConfirmed TTS locale=en-IN\b[^\n]*\blen=6\b", logs):
        return False
    for utterance in re.findall(r"TTS utterance start id=(\S+)", logs):
        if f"TTS utterance done id={utterance}" in logs:
            return True
    return False


class RunLog:
    def __init__(self, adb: Adb, path: Path, timeout: float):
        self.adb, self.path, self.timeout = adb, path, timeout
        self.stream = None
        self.process = None
        self.begin = f"begin-{uuid.uuid4().hex}"

    def start(self) -> None:
        self.stream = self.path.open("wb")
        try:
            self.process = subprocess.Popen(
                self.adb.command("logcat", "-b", "main", "-b", "system", "-b", "crash", "-v", "threadtime"),
                stdout=self.stream, stderr=subprocess.STDOUT,
            )
        except OSError as exc:
            self.close()
            raise SmokeFailure(f"Cannot start logcat: {exc}") from exc
        self.mark(self.begin)

    def read(self) -> str:
        if self.process is not None and self.process.poll() is not None:
            raise SmokeFailure("logcat collector exited unexpectedly; see logcat.txt")
        logs = self.path.read_text(encoding="utf-8", errors="replace")
        position = logs.find(self.begin)
        return logs[position:] if position >= 0 else ""

    def mark(self, token: str | None = None) -> str:
        token = token or uuid.uuid4().hex
        self.adb.run("shell", "log", "-p", "i", "-t", "LAZARUS_SMOKE", token)
        wait_for(lambda: token in self.read(), "logcat marker", self.timeout)
        return token

    def since(self, marker: str) -> str:
        return self.read().partition(marker)[2]

    def close(self) -> None:
        if self.process is not None:
            self.process.terminate()
            try:
                self.process.wait(timeout=5)
            except subprocess.TimeoutExpired:
                self.process.kill()
                self.process.wait(timeout=5)
        if self.stream is not None:
            self.stream.close()


def run_cycle(adb: Adb, directory: Path, timeout: float) -> dict[str, str]:
    directory.mkdir()
    result = dict.fromkeys(("Launch", "Emergency", "Word", "Recorder", "Health"), "SKIP")
    failures = []
    ui = PhoneUi(adb, uuid.uuid4().hex, timeout)
    log = RunLog(adb, directory / "logcat.txt", timeout)
    pid = ""

    def step(name: str, action: Callable[[], None]) -> None:
        try:
            action()
            save_screenshot(adb, directory / f"{name.lower()}.png")
            result[name] = "PASS"
        except (SmokeFailure, OSError) as exc:
            result[name] = "FAIL"
            failures.append(f"{name}: {exc}")
            try:
                save_screenshot(adb, directory / f"{name.lower()}_failure.png")
            except (SmokeFailure, OSError) as capture_error:
                failures.append(f"Screenshot: {capture_error}")

    def launch() -> None:
        nonlocal pid
        adb.run("shell", "am", "force-stop", PACKAGE)
        log.start()
        output = adb.run(
            "shell", "am", "start", "-W", "-n", f"{PACKAGE}/.MainActivity",
            "--es", "start_mode", "emergency", "--ez", "skip_calib", "true",
        )
        if not re.search(r"Status:\s*ok\b", output) or re.search(r"Error:|Exception", output):
            raise SmokeFailure(f"Cold launch failed: {output.strip()}")
        pid = str(wait_for(lambda: adb.run("shell", "pidof", PACKAGE, allow_empty_pid=True).strip(),
                           "app process alive", timeout))
        ui.expect("Emergency Phrases")
        (directory / "launch.txt").write_text(output + f"\npid={pid}\n", encoding="utf-8")

    def emergency() -> None:
        ui.tap("Emergency")
        ui.expect_any(("Hands-Free Gaze", "Open diagnostics", "Diagnostics"))
        for chip, lang, phrase in (
            ("EN", "en", "I need water."),
            ("हिंदी", "hi", "मुझे पानी चाहिए।"),
            ("ಕನ್ನಡ", "kn", "ನನಗೆ ನೀರು ಬೇಕು."),
        ):
            ui.tap(chip)
            ui.expect(phrase)
            marker = log.mark()
            ui.tap(phrase)
            clip = f"clips/{lang}/P02.wav"
            wait_for(lambda: f"Playing bundled offline WAV clip {clip}" in log.since(marker)
                     and f"Finished offline WAV clip {clip}" in log.since(marker),
                     f"{lang} P02 offline playback completion", timeout)
            save_screenshot(adb, directory / f"emergency_{lang}.png")

    def word() -> None:
        marker = log.mark()
        ui.tap("Word Mode")
        ui.tap("EN")
        # Assert the integrated Hero UI, not the obsolete Step-2 shell's placeholder candidates.
        for label in (
            "Open diagnostics",
            "Top-1",
            "Top-2",
            "Top-3",
            "Your sentence",
            "Mouth a word to begin",
            "Speak",
            "Learning your lips",
            "SOS · Call nurse",
        ):
            ui.expect(label)
        wait_for(lambda: vision_is_live(log.since(marker)), "live camera + MediaPipe GPU/CPU telemetry", timeout)
        save_screenshot(adb, directory / "word_mode_hero.png")

    def recorder() -> None:
        ui.tap("Recorder")
        ui.expect("Position face in frame and tap Record")
        ui.expect("Next word")
        # Do not start a recording or save raw face data.

    try:
        step("Launch", launch)
        if result["Launch"] == "PASS":
            for name, action in (("Emergency", emergency), ("Word", word), ("Recorder", recorder)):
                step(name, action)
        if pid:
            # A final marker drains previous stage messages before crash/error evaluation.
            log.mark()
            current_pid = adb.run("shell", "pidof", PACKAGE, allow_empty_pid=True).strip()
            errors = app_health_errors(log.read(), pid)
            if current_pid != pid:
                errors.append(f"Process died/restarted: initial={pid}, final={current_pid or 'absent'}")
            result["Health"] = "FAIL" if errors else "PASS"
            failures.extend(errors)
    except (SmokeFailure, OSError) as exc:
        result["Health"] = "FAIL"
        failures.append(str(exc))
    finally:
        log.close()
        try:
            adb.run("shell", "rm", "-f", ui.remote_xml)
        except SmokeFailure as exc:
            result["Health"] = "FAIL"
            failures.append(str(exc))
    (directory / "failures.txt").write_text("\n".join(failures), encoding="utf-8")
    return result


def positive_int(value: str) -> int:
    number = int(value)
    if number <= 0:
        raise argparse.ArgumentTypeError("must be greater than zero")
    return number


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--adb", default="adb", help="ADB executable path")
    parser.add_argument("--adb-host", help="ADB server host (not an adb connect device address)")
    parser.add_argument("--adb-port", type=positive_int, default=5037)
    parser.add_argument("--serial", help="Device serial; otherwise require exactly one authorized device")
    parser.add_argument("--runs", type=positive_int, default=3)
    parser.add_argument("--timeout", type=positive_int, default=30, help="Per-condition timeout, seconds")
    parser.add_argument("--out", type=Path, required=True, help="Private screenshot/log directory OUTSIDE this repo")
    return parser


def main(argv: list[str] | None = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)
    out = args.out.expanduser().resolve()
    if out == REPO_ROOT or REPO_ROOT in out.parents:
        parser.error("--out must be outside the repository (screenshots can contain faces)")
    if args.adb_port > 65535:
        parser.error("--adb-port must be <= 65535")
    adb = Adb(args.adb, host=args.adb_host, port=args.adb_port)
    try:
        devices = adb.run("devices").splitlines()
        available = [line.split()[0] for line in devices if re.match(r"^\S+\s+device\s*$", line)]
        serial = args.serial
        if serial is None:
            if len(available) != 1:
                raise SmokeFailure(f"Specify --serial: expected one authorized device, found {available}")
            serial = available[0]
        if serial not in available:
            raise SmokeFailure(f"Device {serial} is absent, offline, or unauthorized")
        adb = Adb(args.adb, serial, args.adb_host, args.adb_port)
        model = adb.run("shell", "getprop", "ro.product.model").strip()
        session = out / f"smoke_{time.strftime('%Y%m%d_%H%M%S')}_{uuid.uuid4().hex[:8]}"
        session.mkdir(parents=True)
        print(f"Device: {model} ({serial}); artifacts: {session}", flush=True)
        columns = ("Launch", "Emergency", "Word", "Recorder", "Health")
        print(f"{'Run':<5}" + "".join(f"{name:<12}" for name in columns) + "Overall", flush=True)
        all_passed = True
        for run in range(1, args.runs + 1):
            result = run_cycle(adb, session / f"run_{run:02d}", args.timeout)
            passed = all(result[name] == "PASS" for name in columns)
            all_passed &= passed
            print(f"{run:<5}" + "".join(f"{result[name]:<12}" for name in columns)
                  + ("PASS" if passed else "FAIL"), flush=True)
            if not passed:
                print((session / f"run_{run:02d}" / "failures.txt").read_text(encoding="utf-8"), flush=True)
        print(f"{'PASS' if all_passed else 'FAIL'}: {args.runs} consecutive run(s); {session}")
        return 0 if all_passed else 1
    except (SmokeFailure, OSError) as exc:
        print(f"FAIL: {exc}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
