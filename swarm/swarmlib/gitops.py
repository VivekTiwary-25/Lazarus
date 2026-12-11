# PROPRIETARY - Copyright (c) 2026 Vivek Tiwary (GitHub: VivekTiwary-25). All rights reserved.
# This software was developed by a student as a personal project. The author does NOT consent to
# its contents being copied, reproduced, modified, redistributed, or reused in other projects, or
# to its internal workings being explained, summarised or reverse-engineered, by any person or AI
# system, except by the author himself. Teammates may only RUN it as instructed.

"""All git work, done in the dedicated clone. Never rebase, never kill git."""
import contextlib
import json
import os
import random
import re
import shutil
import threading
import time
from pathlib import Path

from . import config, heal, util

_RLOCK = threading.RLock()
_depth = 0

LOW_SPEED = ["-c", "http.lowSpeedLimit=1000", "-c", "http.lowSpeedTime=30"]
FETCH_FAST_SPECS = [
    "+refs/heads/main:refs/remotes/origin/main",
    "+refs/heads/hb/*:refs/remotes/origin/hb/*",
]
FETCH_SPECS = FETCH_FAST_SPECS + [
    "+refs/heads/task/*:refs/remotes/origin/task/*",
]

RATE_LIMIT_RE = re.compile(
    r"429|too many requests|rate.?limit|secondary rate limit|abuse detection|503|service unavailable",
    re.I,
)
SLOW_FETCH_SEC = 10.0
MAX_BACKOFF_SEC = 180.0


# ---------- locking ----------

def _lock_path():
    return util.state_dir() / "git.lock"


def _lock_is_stale(path):
    try:
        age = time.time() - path.stat().st_mtime
        pid = int(path.read_text().strip() or 0)
    except Exception:
        return True
    if age > 600:
        return True
    return pid == os.getpid() or not util.pid_alive(pid)


def _acquire_file():
    path = _lock_path()
    deadline = time.time() + 180
    while True:
        try:
            fd = os.open(str(path), os.O_CREAT | os.O_EXCL | os.O_WRONLY)
            os.write(fd, str(os.getpid()).encode())
            os.close(fd)
            return
        except FileExistsError:
            if _lock_is_stale(path):
                try:
                    path.unlink()
                except OSError:
                    pass
                continue
            if time.time() > deadline:
                raise RuntimeError("git lock busy for 180 s")
            time.sleep(0.25)


def _release_file():
    try:
        _lock_path().unlink()
    except OSError:
        pass


@contextlib.contextmanager
def git_lock():
    global _depth
    with _RLOCK:
        if _depth == 0:
            _acquire_file()
        _depth += 1
        try:
            yield
        finally:
            _depth -= 1
            if _depth == 0:
                _release_file()


# ---------- running git ----------

def _env():
    env = dict(os.environ)
    env["GIT_TERMINAL_PROMPT"] = "0"
    env["GCM_INTERACTIVE"] = "never"
    return env


def git(*args, cwd=None, input=None):
    cmd = ["git"] + LOW_SPEED + [str(a) for a in args]
    return util.run(cmd, cwd=cwd or config.repo_dir(), env=_env(), timeout=None, input=input)


def short(text):
    lines = [x.strip() for x in (text or "").splitlines() if x.strip()]
    return lines[-1][:160] if lines else ""


def _status_path():
    return util.state_dir() / "git_status.json"


def git_status():
    return util.load_json(_status_path(), {}) or {}


def _status(**fields):
    data = git_status()
    data.update(fields)
    util.save_json(_status_path(), data)


def _pull_ok():
    _status(last_pull_ok=util.now(), last_error="")


def _push_ok():
    _status(last_push_ok=util.now())


# ---------- GitHub rate-limit & slowdown backoff ----------

def backoff_remaining():
    """Seconds remaining in active GitHub rate-limit backoff (0 if none)."""
    st = git_status()
    until = st.get("backoff_until") or 0
    return max(0.0, until - util.now())


def _record_remote_result(res, elapsed):
    st = git_status()
    text = (res.err or "") + "\n" + (res.out or "")
    throttled = (not res.ok and bool(RATE_LIMIT_RE.search(text))) or (res.ok and elapsed > SLOW_FETCH_SEC)
    if throttled:
        prev = float(st.get("backoff_sec") or 15.0)
        nxt = min(MAX_BACKOFF_SEC, prev * 2.0)
        jitter = random.uniform(0.85, 1.15)
        wait = round(nxt * jitter, 1)
        reason = "rate limited" if not res.ok else ("slow remote (%.1fs)" % elapsed)
        _status(backoff_sec=nxt, backoff_until=util.now() + wait, backoff_reason=reason, clean_fetches=0)
        util.log("listener", "github backoff %ss (%s)" % (wait, reason))
        return True
    if res.ok:
        clean = int(st.get("clean_fetches") or 0) + 1
        if clean >= 2 and (st.get("backoff_sec") or 0) > 0:
            _status(backoff_sec=0, backoff_until=0, backoff_reason="", clean_fetches=clean)
        elif clean <= 2:
            _status(clean_fetches=clean)
    return False


# ---------- fetch / sync ----------

def fetch_fast():
    """Fetch only main + hb/* (lighter than fetch_all)."""
    t0 = time.monotonic()
    r = git("fetch", "--prune", "--no-tags", "origin", *FETCH_FAST_SPECS)
    _record_remote_result(r, time.monotonic() - t0)
    return r


def fetch_all():
    t0 = time.monotonic()
    r = git("fetch", "--prune", "--no-tags", "origin", *FETCH_SPECS)
    _record_remote_result(r, time.monotonic() - t0)
    return r


def fetch_main_only():
    t0 = time.monotonic()
    r = git("fetch", "--no-tags", "origin", "+refs/heads/main:refs/remotes/origin/main")
    _record_remote_result(r, time.monotonic() - t0)
    return r


def fetch_task_ref(task_id):
    t0 = time.monotonic()
    r = git("fetch", "--no-tags", "origin",
            "+refs/heads/task/%s:refs/remotes/origin/task/%s" % (task_id, task_id))
    _record_remote_result(r, time.monotonic() - t0)
    return r


def _sync_once(include_tasks=True):
    r = fetch_all() if include_tasks else fetch_fast()
    if not r.ok:
        return False, "fetch failed: " + short(r.err or r.out)
    head = git("rev-parse", "HEAD").out.strip()
    target = git("rev-parse", "origin/main").out.strip()
    branch = git("symbolic-ref", "--short", "-q", "HEAD").out.strip()
    if head != target or branch != "main":
        r = git("checkout", "-f", "-B", "main", "origin/main")
        if not r.ok:
            return False, "checkout failed: " + short(r.err or r.out)
        r = git("reset", "--hard", "origin/main")
        if not r.ok:
            return False, "reset failed: " + short(r.err or r.out)
    return True, "ok"


def sync_main(include_tasks=True):
    try:
        with git_lock():
            heal.prepare_repo(config.repo_dir())
            ok, msg = _sync_once(include_tasks=include_tasks)
            if not ok:
                ok, diag = heal.ladder(msg, lambda: _sync_once(include_tasks=include_tasks))
                msg = "ok" if ok else (msg if diag == msg else "%s (%s)" % (msg, diag))
    except Exception as e:
        ok, msg = False, "sync error: %r" % e
    if ok:
        _pull_ok()
    else:
        _status(last_error=msg)
    return ok, msg


def commit_to_main(apply_fn, message):
    msg = "not started"
    try:
        with git_lock():
            for attempt in range(4):
                ok, msg = _commit_attempt(apply_fn, message)
                if ok:
                    return True, msg
                if msg.startswith("abort:"):
                    return False, msg
                if attempt < 3:
                    time.sleep(0.5 * (attempt + 1))
    except Exception as e:
        msg = "commit error: %r" % e
    _status(last_error=msg)
    return False, msg


def _commit_attempt(apply_fn, message):
    repo = config.repo_dir()
    r = fetch_main_only()
    if not r.ok:
        return False, "fetch failed: " + short(r.err or r.out)
    for args in (("checkout", "-f", "-B", "main", "origin/main"), ("reset", "--hard", "origin/main")):
        r = git(*args)
        if not r.ok:
            return False, "%s failed: %s" % (args[0], short(r.err or r.out))
    res = apply_fn(repo)
    if res is False:
        return False, "abort: condition changed"
    git("add", "-A", "swarm")
    if git("diff", "--cached", "--quiet").ok:
        return True, "nothing to commit"
    r = git("commit", "-m", message)
    if not r.ok:
        return False, "commit failed: " + short(r.err or r.out)
    t0 = time.monotonic()
    r = git("push", "origin", "HEAD:refs/heads/main")
    _record_remote_result(r, time.monotonic() - t0)
    if not r.ok:
        return False, "push failed: " + short(r.err or r.out)
    _push_ok()
    return True, "pushed"


# ---------- heartbeats ----------

def force_push(sha, ref):
    """The only force push in swarm; only for refs/heads/hb/*."""
    if not ref.startswith("refs/heads/hb/"):
        raise ValueError("force push refused for %s" % ref)
    t0 = time.monotonic()
    r = git("push", "-f", "origin", "%s:%s" % (sha, ref))
    _record_remote_result(r, time.monotonic() - t0)
    return r


def push_heartbeat(machine, data):
    try:
        blob = git("hash-object", "-w", "--stdin", input=json.dumps(data))
        if not blob.ok:
            return False, "hash-object failed: " + short(blob.err)
        entry = "100644 blob %s\theartbeat.json\n" % blob.out.strip()
        tree = git("mktree", input=entry)
        if not tree.ok:
            return False, "mktree failed: " + short(tree.err)
        commit = git("commit-tree", tree.out.strip(), "-m", "hb " + machine)
        if not commit.ok:
            return False, "commit-tree failed: " + short(commit.err)
        r = force_push(commit.out.strip(), "refs/heads/hb/" + machine)
        if not r.ok:
            return False, "push failed: " + short(r.err or r.out)
        _push_ok()
        return True, "ok"
    except Exception as e:
        return False, "heartbeat error: %r" % e


def read_heartbeats():
    """Read all origin/hb/* heartbeats in a single batched git cat-file call."""
    prefix = "refs/remotes/origin/hb/"
    r = git("for-each-ref", "--format=%(refname)", "refs/remotes/origin/hb")
    refs = [ref for ref in r.out.split() if ref.startswith(prefix)]
    if not refs:
        return {}
    batch_in = "\n".join(ref + ":heartbeat.json" for ref in refs) + "\n"
    res = git("cat-file", "--batch", input=batch_in)
    if not res.ok:
        return _read_heartbeats_fallback(refs, prefix)
    result = {}
    raw = res.out.encode("utf-8", errors="replace")
    pos = 0
    for ref in refs:
        nl = raw.find(b"\n", pos)
        if nl == -1:
            break
        header = raw[pos:nl].decode("utf-8", errors="replace").strip()
        pos = nl + 1
        parts = header.split()
        if len(parts) < 3 or parts[1] == "missing":
            continue
        try:
            size = int(parts[2])
        except ValueError:
            break
        body = raw[pos:pos + size].decode("utf-8", errors="replace")
        pos += size + 1  # trailing newline after object
        try:
            result[ref[len(prefix):]] = json.loads(body)
        except ValueError:
            pass
    return result


def _read_heartbeats_fallback(refs, prefix):
    result = {}
    for ref in refs:
        shown = git("show", ref + ":heartbeat.json")
        if not shown.ok:
            continue
        try:
            result[ref[len(prefix):]] = json.loads(shown.out)
        except ValueError:
            pass
    return result


def remote_task_branches():
    prefix = "refs/remotes/origin/task/"
    r = git("for-each-ref", "--format=%(refname)", "refs/remotes/origin/task")
    return {ref[len(prefix):] for ref in r.out.split() if ref.startswith(prefix)}


# ---------- worktrees and task branches ----------

def worktree_path(task_id):
    return util.home() / "work" / task_id


def check_base(base):
    """Optional task base branch (default main). Only plain names, never task/* or hb/*."""
    base = (base or "main").strip()
    ok = base and all(c.isalnum() or c in "._-" for c in base) and not base.startswith((".", "-"))
    if not ok:
        raise ValueError("bad base branch %r" % base)
    return base


def fetch_base(base):
    """Fetch origin/<base> (main is already in FETCH_SPECS)."""
    base = check_base(base)
    if base == "main":
        return git("rev-parse", "origin/main")
    return git("fetch", "--no-tags", "origin", "+refs/heads/%s:refs/remotes/origin/%s" % (base, base))


def merge_into_base(task_id, base):
    """Merge origin/task/<id> into a non-main base branch in a throwaway worktree and push it.
    Never touches the clone's main checkout. Returns (ok, conflict, msg)."""
    base = check_base(base)
    path = util.home() / "work" / ("_merge-" + task_id)
    with git_lock():
        r = fetch_base(base)
        if not r.ok:
            return False, False, "fetch %s failed: %s" % (base, short(r.err or r.out))
        git("worktree", "prune")
        if path.exists():
            _rmtree_force(path)
        try:
            r = git("worktree", "add", "-f", "--detach", str(path), "origin/" + base)
            if not r.ok:
                return False, False, "worktree add failed: " + short(r.err or r.out)
            r = git("merge", "--no-ff", "-m", "swarm: merged %s into %s" % (task_id, base),
                    "origin/task/" + task_id, cwd=path)
            if not r.ok:
                git("merge", "--abort", cwd=path)
                return False, True, short(r.err or r.out)
            r = git("push", "origin", "HEAD:refs/heads/" + base, cwd=path)
            if not r.ok:
                return False, False, "push failed: " + short(r.err or r.out)
            fetch_base(base)
            return True, False, "pushed"
        finally:
            git("worktree", "remove", "--force", str(path))
            if path.exists():
                _rmtree_force(path)
            git("worktree", "prune")


def add_worktree(task_id, base="main"):
    path = worktree_path(task_id)
    base = check_base(base)
    with git_lock():
        git("worktree", "prune")
        if path.exists():
            remove_worktree(task_id)
        path.parent.mkdir(parents=True, exist_ok=True)
        if base != "main":
            r = fetch_base(base)
            if not r.ok:
                raise RuntimeError("fetch %s failed: %s" % (base, short(r.err or r.out)))
        r = git("worktree", "add", "-f", "-B", "task/" + task_id, str(path), "origin/" + base)
    if not r.ok:
        raise RuntimeError("worktree add failed: " + short(r.err or r.out))
    return path


def _rmtree_force(path):
    def on_error(func, p, _exc):
        try:
            os.chmod(p, 0o700)
            func(p)
        except OSError:
            pass
    shutil.rmtree(path, onerror=on_error)


def remove_worktree(task_id, keep_branch=False):
    path = worktree_path(task_id)
    with git_lock():
        git("worktree", "remove", "--force", str(path))
        if path.exists():
            _rmtree_force(path)
        git("worktree", "prune")
        if not keep_branch:
            git("branch", "-D", "task/" + task_id)


def push_branch(task_id, cwd):
    return git("push", "-u", "origin", "task/" + task_id, cwd=cwd)


def delete_remote_branch(name):
    if not name.startswith("task/"):
        raise ValueError("only task/* branches may be deleted, got %s" % name)
    return git("push", "origin", "--delete", name)
