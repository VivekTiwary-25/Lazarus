# PROPRIETARY - Copyright (c) 2026 Vivek Tiwary (GitHub: VivekTiwary-25). All rights reserved.
# This software was developed by a student as a personal project. The author does NOT consent to
# its contents being copied, reproduced, modified, redistributed, or reused in other projects, or
# to its internal workings being explained, summarised or reverse-engineered, by any person or AI
# system, except by the author himself. Teammates may only RUN it as instructed.

"""Self-healing engine across classes (a) human-only, (b) code-fixable, (c) repair-agent, (d) admin-required."""
import os
import re
import shutil
import socket
import time
from pathlib import Path

from . import util

REPAIR_PROMPT = (
    "You are an automated repair agent fixing a problem on machine '{machine}' in the swarm's "
    "dedicated environment at {scope}.\n"
    "Problem: {diagnosis}\n"
    "{log_section}"
    "STRICT SAFETY RULES:\n"
    "- ONLY touch local swarm runtime/git/agent configuration within your scope ({scope}).\n"
    "- NEVER edit project source files.\n"
    "- NEVER run `git push` to `main` or force-push anything.\n"
    "- NEVER delete user data, credentials, or ~/.swarm/profiles.\n"
    "- NEVER run `git rebase`.\n"
    "Fix the issue cleanly, verify it works, and reply with ONE concise line saying what you did."
)


def net_ok(host=None, port=None, timeout=3):
    host = host or os.environ.get("SWARM_PROBE_HOST") or "github.com"
    if port is None:
        port = int(os.environ.get("SWARM_PROBE_PORT") or 443)
    try:
        with socket.create_connection((host, port), timeout=timeout):
            return True
    except OSError:
        return False


def _git_lock_held_by_other():
    """True iff this swarm's own state/git.lock is held by another live process (<= 600s old)."""
    path = util.state_dir() / "git.lock"
    if not path.exists():
        return False
    try:
        age = time.time() - path.stat().st_mtime
        pid = int(path.read_text(encoding="utf-8").strip() or 0)
    except Exception:
        return False
    if age > 600:
        return False
    return pid > 0 and pid != os.getpid() and util.pid_alive(pid)


def _lock_files(repo):
    git_dir = Path(repo) / ".git"
    names = ["index.lock", "HEAD.lock", "packed-refs.lock", "config.lock", "shallow.lock"]
    files = [git_dir / n for n in names]
    try:
        files += list((git_dir / "refs").rglob("*.lock"))
        files += list((git_dir / "worktrees").glob("*/index.lock"))
    except OSError:
        pass
    return [f for f in files if f.exists()]


def clear_stale_locks(repo):
    """Remove stale git lock files inside this swarm's dedicated clone.

    A lock is considered stale if this swarm's own state/git.lock is not currently
    held by another live process, or if the lock file is older than 600 seconds.
    Unrelated git processes elsewhere on the machine are ignored.
    """
    removed = []
    held = None
    for lock in _lock_files(repo):
        try:
            if held is None:
                held = _git_lock_held_by_other()
            old = time.time() - lock.stat().st_mtime > 600
            if held and not old:
                continue
            lock.unlink()
            removed.append(lock.name)
            util.event("cleared stale " + lock.name)
        except OSError:
            pass
    return removed


def _git(repo, *args):
    return util.run(["git"] + list(args), cwd=repo, timeout=None)


def abort_half_done(repo):
    git_dir = Path(repo) / ".git"
    actions = []
    for name in ("rebase-merge", "rebase-apply"):
        if (git_dir / name).exists():
            if not _git(repo, "rebase", "--abort").ok:
                shutil.rmtree(git_dir / name, ignore_errors=True)
            actions.append("aborted " + name)
    if (git_dir / "MERGE_HEAD").exists():
        _git(repo, "merge", "--abort")
        actions.append("aborted merge")
    if (git_dir / "CHERRY_PICK_HEAD").exists():
        _git(repo, "cherry-pick", "--abort")
        actions.append("aborted cherry-pick")
    for action in actions:
        util.event(action)
    return actions


def prepare_repo(repo=None):
    if repo is None:
        from . import config
        repo = config.repo_dir()
    return clear_stale_locks(repo) + abort_half_done(repo)


# ---------- Class (b) / (d): Power & sleep settings (AC, DC battery, and lid-close) ----------

def _powercfg_needs_admin(res):
    text = ((res.err or "") + " " + (res.out or "")).lower()
    return ("access" in text and "denied" in text) or "permission" in text or "administrator" in text


def check_and_fix_power_settings():
    """Ensure AC sleep, DC (battery) sleep, hibernate, and lid-close do not put the PC to sleep.
    Returns dict: {"fixed": [str], "admin_commands": [str], "notes": [str]}.
    Fixes what works without admin (class b); returns exact admin commands for the rest (class d)."""
    out = {"fixed": [], "admin_commands": [], "notes": []}
    # Test hook for simulating class (d) admin-required powercfg failure on Linux
    if os.environ.get("SWARM_SIM_POWER_ADMIN") == "1":
        out["admin_commands"].append(
            "powercfg /change standby-timeout-ac 0; powercfg /change standby-timeout-dc 0; "
            "powercfg /setacvalueindex SCHEME_CURRENT SUB_BUTTONS LIDACTION 0; "
            "powercfg /setdcvalueindex SCHEME_CURRENT SUB_BUTTONS LIDACTION 0; "
            "powercfg /setactive SCHEME_CURRENT"
        )
        return out

    if util.is_windows():
        cmds = [
            ("AC sleep", ["powercfg", "/change", "standby-timeout-ac", "0"],
             "powercfg /change standby-timeout-ac 0"),
            ("AC hibernate", ["powercfg", "/change", "hibernate-timeout-ac", "0"],
             "powercfg /change hibernate-timeout-ac 0"),
            ("Battery (DC) sleep", ["powercfg", "/change", "standby-timeout-dc", "0"],
             "powercfg /change standby-timeout-dc 0"),
            ("Battery (DC) hibernate", ["powercfg", "/change", "hibernate-timeout-dc", "0"],
             "powercfg /change hibernate-timeout-dc 0"),
            ("Lid-close on AC", ["powercfg", "/setacvalueindex", "SCHEME_CURRENT", "SUB_BUTTONS", "LIDACTION", "0"],
             "powercfg /setacvalueindex SCHEME_CURRENT SUB_BUTTONS LIDACTION 0"),
            ("Lid-close on battery", ["powercfg", "/setdcvalueindex", "SCHEME_CURRENT", "SUB_BUTTONS", "LIDACTION", "0"],
             "powercfg /setdcvalueindex SCHEME_CURRENT SUB_BUTTONS LIDACTION 0"),
        ]
        need_activate = False
        admin_parts = []
        for label, argv, cmd_str in cmds:
            r = util.run(argv, timeout=15)
            if r.ok:
                out["fixed"].append(label)
                if "setacvalueindex" in cmd_str or "setdcvalueindex" in cmd_str:
                    need_activate = True
            elif _powercfg_needs_admin(r) or r.code != 0:
                admin_parts.append(cmd_str)
        if need_activate:
            r = util.run(["powercfg", "/setactive", "SCHEME_CURRENT"], timeout=15)
            if not r.ok:
                admin_parts.append("powercfg /setactive SCHEME_CURRENT")
        if admin_parts:
            if any("LIDACTION" in c for c in admin_parts) and "powercfg /setactive SCHEME_CURRENT" not in admin_parts:
                admin_parts.append("powercfg /setactive SCHEME_CURRENT")
            out["admin_commands"].append("; ".join(admin_parts))
        return out

    # Linux: check logind.conf for HandleLidSwitch=ignore (best-effort; needs sudo to edit /etc/systemd/logind.conf)
    logind = Path("/etc/systemd/logind.conf")
    if logind.exists():
        try:
            txt = logind.read_text(encoding="utf-8", errors="replace")
            has_ignore = bool(re.search(r"^\s*HandleLidSwitch\s*=\s*ignore\b", txt, re.M))
            if not has_ignore:
                out["notes"].append("Linux lid-close may suspend this laptop")
        except OSError:
            pass
    return out


# ---------- Class (b) / (d): Auto-install missing agent CLI ----------

def try_install_agent(harness_name):
    """Attempt to install a missing agent CLI (omp or claude) without admin.
    Returns (ok: bool, detail: str, admin_cmd: str|None)."""
    if harness_name not in ("omp", "claude"):
        return False, "unknown harness %s" % harness_name, None
    if util.which(harness_name):
        return True, "%s is already installed" % harness_name, None
    if not net_ok():
        return False, "offline", None

    if util.is_windows():
        if harness_name == "omp":
            methods = [
                ["winget", "install", "-e", "--id", "can1357.oh-my-pi", "--silent",
                 "--accept-package-agreements", "--accept-source-agreements"],
                ["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-Command",
                 "irm 'https://omp.sh/install.ps1' | iex"],
            ]
            admin_hint = "winget install -e --id can1357.oh-my-pi --accept-package-agreements --accept-source-agreements"
        else:
            methods = [
                ["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-Command",
                 "irm 'https://claude.ai/install.ps1' | iex"],
                ["winget", "install", "-e", "--id", "Anthropic.ClaudeCode", "--silent",
                 "--accept-package-agreements", "--accept-source-agreements"],
            ]
            admin_hint = "winget install -e --id Anthropic.ClaudeCode --accept-package-agreements --accept-source-agreements"
        needs_admin = False
        last_err = ""
        for cmd in methods:
            r = util.run(cmd, timeout=180)
            if util.which(harness_name):
                util.event("auto-installed missing agent CLI: %s" % harness_name)
                return True, "installed %s" % harness_name, None
            if _powercfg_needs_admin(r):
                needs_admin = True
            last_err = (r.err or r.out or "").strip()[-160:]
        return False, last_err or ("could not install %s" % harness_name), (admin_hint if needs_admin else None)

    # Linux
    url = "https://omp.sh/install.sh" if harness_name == "omp" else "https://claude.ai/install.sh"
    r = util.run(["sh", "-c", "curl -fsSL %s | sh" % url], timeout=180)
    if util.which(harness_name):
        util.event("auto-installed missing agent CLI: %s" % harness_name)
        return True, "installed %s" % harness_name, None
    return False, (r.err or r.out or "").strip()[-160:] or ("could not install %s" % harness_name), None


# ---------- Class (c): Widened repair agent (git, listener crashes, harness/config, anything unknown) ----------

def _ok_of(result):
    if isinstance(result, tuple):
        return bool(result[0]), (str(result[1]) if len(result) > 1 else "")
    return bool(result), ""


def _try_retry(retry_fn):
    try:
        return _ok_of(retry_fn())
    except Exception as e:
        return False, repr(e)


def _usable_worker():
    """Pick a local worker that is enabled, not blocked, not *astra*, and still has tokens."""
    try:
        from . import config, usage
        workers = config.workers()
        low = config.settings().get("low_usage_pct", 3)
    except BaseException:
        return None
    blocked = set()
    states = {}
    try:
        from . import listener
        states = listener.STATES
        blocked = {n for n, s in states.items() if s.get("state") == "blocked"}
    except Exception:
        pass
    allow_fake = os.environ.get("SWARM_TEST_REPAIR_FAKE") == "1"
    best = None
    for w in workers:
        if not w.get("enabled", True):
            continue
        if w.get("name") in blocked:
            continue
        if not allow_fake and w.get("harness") == "fake":
            continue
        if config.is_blocked(w.get("model") or "", w.get("harness")):
            continue
        # Check live/cached usage so we NEVER pick a worker out of tokens
        try:
            st_usage = usage.usage_for(w)
        except Exception:
            st_usage = None
        if not st_usage or st_usage.get("remaining_pct") is None:
            st_usage = (states.get(w["name"]) or {}).get("usage") or {}
        pct = (st_usage or {}).get("remaining_pct")
        if pct is not None and pct <= low:
            continue
        score = -(pct if pct is not None else 50)
        if best is None or score < best[0]:
            best = (score, w)
    return best[1] if best else None


def _repairs_path():
    return util.state_dir() / "repairs.json"


def _cooldown_sec():
    try:
        from . import config
        return int(config.settings().get("repair_cooldown_min", 30)) * 60
    except Exception:
        return 1800


def repair_recently(problem_key):
    log = util.load_json(_repairs_path(), {}) or {}
    entry = log.get(problem_key[:80])
    ts = entry.get("ts", 0) if isinstance(entry, dict) else (entry or 0)
    return time.time() - ts < _cooldown_sec()


def last_repair_summary(problem_key):
    log = util.load_json(_repairs_path(), {}) or {}
    entry = log.get(problem_key[:80])
    return entry if isinstance(entry, dict) else None


def _note_repair(problem_key, worker_name, ok, summary):
    path = _repairs_path()
    log = util.load_json(path, {}) or {}
    log[problem_key[:80]] = {
        "ts": time.time(),
        "worker": worker_name,
        "ok": ok,
        "summary": (summary or "")[:240],
    }
    util.save_json(path, log)


def run_repair_agent(problem_key, diagnosis, scope=None, logs_text=None, timeout_s=600):
    """Start a scoped repair agent on this PC for any class (c) failure.
    Returns (ran: bool, ok: bool, summary: str)."""
    if repair_recently(problem_key):
        prev = last_repair_summary(problem_key)
        return False, False, "cooldown active (last attempt: %s)" % ((prev or {}).get("summary") or "recent")
    worker = _usable_worker()
    if worker is None:
        return False, False, "no local worker with tokens available for repair"
    try:
        from . import config, harness
        machine = config.machine()
        scope_path = scope or str(config.repo_dir())
    except Exception:
        return False, False, "cannot resolve machine/scope"

    log_section = ""
    if logs_text:
        log_section = "Relevant log excerpt:\n```\n%s\n```\n" % logs_text[-2500:]
    prompt = REPAIR_PROMPT.format(
        machine=machine,
        scope=scope_path,
        diagnosis=diagnosis,
        log_section=log_section,
    )
    util.event("repair agent started (%s) for: %s" % (worker.get("name"), problem_key[:60]))
    res = harness.run_agent(worker, scope_path, prompt, timeout_s)
    tail = ((res.out or "").strip() or (res.err or "").strip()).splitlines()[-1:] or ["(no output)"]
    summary = "%s: %s" % (worker.get("name"), tail[0][:180])
    _note_repair(problem_key, worker.get("name"), res.ok, summary)
    util.log("repair", "[%s] worker=%s code=%s summary=%s" % (problem_key[:60], worker.get("name"), res.code, summary))
    util.event("repair agent finished (%s, code=%s): %s" % (worker.get("name"), res.code, tail[0][:100]))
    return True, res.ok, summary


def ladder(problem, retry_fn, problem_key=None, scope=None, logs_text=None):
    """Full self-healing ladder: (1) check net -> (2) code fixes -> (3) retry -> (4) repair agent -> (5) alert."""
    if not net_ok():
        return False, "offline"
    actions = []
    try:
        from . import config
        repo = config.repo_dir()
        actions = prepare_repo(repo)
    except BaseException:
        repo = None
    last = problem
    for attempt in range(2):
        ok, msg = _try_retry(retry_fn)
        if ok:
            return True, "fixed: " + (", ".join(actions) or "retry worked")
        last = msg or last
        if attempt == 0:
            time.sleep(3)
    key = problem_key or problem
    log_tail = logs_text if logs_text is not None else util.tail_log("listener", 30)
    ran, _rok, rsummary = run_repair_agent(key, last, scope=scope or (str(repo) if repo else None),
                                           logs_text=log_tail)
    if ran:
        ok, msg = _try_retry(retry_fn)
        if ok:
            return True, "fixed by repair agent (%s)" % rsummary
        last = "%s [repair agent tried: %s]" % (msg or last, rsummary)
    return False, last
