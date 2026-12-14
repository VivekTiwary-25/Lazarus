# PROPRIETARY - Copyright (c) 2026 Vivek Tiwary (GitHub: VivekTiwary-25). All rights reserved.
# This software was developed by a student as a personal project. The author does NOT consent to
# its contents being copied, reproduced, modified, redistributed, or reused in other projects, or
# to its internal workings being explained, summarised or reverse-engineered, by any person or AI
# system, except by the author himself. Teammates may only RUN it as instructed.

"""Deterministic single-boss lease, fencing, handover state, and failover."""
import json
import os
import subprocess
import sys
import time
from pathlib import Path

from . import config, gitops, harness, util


def lease_path(repo=None):
    return Path(repo or config.repo_dir()) / "swarm" / "boss" / "lease.json"


def state_md_path(repo=None):
    return Path(repo or config.repo_dir()) / "swarm" / "boss" / "STATE.md"


def _default_lease():
    boss_cfg = config.routing().get("boss") or {}
    m = boss_cfg.get("machine") or "vivek-pc"
    a = boss_cfg.get("agent") or "opus"
    primary = "%s/%s" % (m, a)
    order = list(boss_cfg.get("backup_order") or [])
    if primary not in order:
        order.insert(0, primary)
    return {
        "epoch": 0,
        "boss": primary,
        "backup_order": order,
        "since": 0,
        "switched_by": "default",
        "reason": "initial routing.json default",
    }


def read_lease(repo=None):
    data = util.load_json(lease_path(repo), None)
    if isinstance(data, dict) and data.get("boss"):
        data.setdefault("epoch", 1)
        data.setdefault("backup_order", [data["boss"]])
        data.setdefault("since", 0)
        data.setdefault("switched_by", "")
        data.setdefault("reason", "")
        return data
    return _default_lease()


def split_boss(spec):
    if "/" in (spec or ""):
        m, a = spec.split("/", 1)
        return m.strip(), a.strip()
    return (spec or "").strip(), "boss"


def current_boss(repo=None):
    """Return (machine, agent, lease_dict)."""
    lease = read_lease(repo)
    m, a = split_boss(lease.get("boss") or "")
    return m, a, lease


def next_backup(lease=None, heartbeats=None):
    """Return the next backup boss spec in backup_order after the current boss (or None)."""
    lease = lease or read_lease()
    cur = lease.get("boss")
    order = [x for x in (lease.get("backup_order") or []) if x and x != cur]
    if not order:
        return None
    if not heartbeats:
        return order[0]
    cand = pick_failover_candidate(lease, heartbeats)
    return cand or order[0]


def _worker_for(machine, agent_name):
    cfg = config.machine_cfg(machine)
    for w in cfg.get("workers") or []:
        if w.get("name") == agent_name:
            return w
    # Boss agent may not be listed as a regular worker (e.g. vivek-pc/opus)
    if agent_name in ("opus", "claude"):
        return {"name": agent_name, "harness": "claude", "model": agent_name if agent_name != "claude" else "",
                "profile": None, "usage_provider": "anthropic", "enabled": True}
    return {"name": agent_name, "harness": "omp", "model": agent_name, "profile": None, "enabled": True}


def is_candidate_healthy(spec, heartbeats, now=None):
    """True if machine/agent is online, not blocked, not *astra*, and has usage > boss_low_pct."""
    now = now or util.now()
    m, a = split_boss(spec)
    hb = (heartbeats or {}).get(m)
    if not hb:
        return False
    settings = config.settings()
    stale = settings.get("peer_stale_sec", 75)
    if now - hb.get("ts", 0) >= stale:
        return False
    if not hb.get("net_ok", True):
        return False
    low = settings.get("boss_low_pct", 10)
    # Check worker entry if present in heartbeat
    for w in hb.get("workers") or []:
        if w.get("name") == a:
            if not w.get("enabled", True) or w.get("state") in ("blocked", "disabled"):
                return False
            if config.is_blocked(w.get("model") or "", w.get("harness")):
                return False
            pct = w.get("remaining_pct")
            if pct is not None and pct <= low:
                return False
            return True
    # Boss-only agent (not in workers list) — check boss_usage in heartbeat if reported
    for bu in hb.get("boss_usage") or []:
        pct = bu.get("remaining_pct")
        if pct is not None and pct <= low:
            return False
    return True


def pick_failover_candidate(lease, heartbeats, now=None):
    """Pick the first healthy backup in backup_order (excluding current boss)."""
    cur = lease.get("boss")
    for spec in lease.get("backup_order") or []:
        if spec == cur:
            continue
        if is_candidate_healthy(spec, heartbeats, now=now):
            return spec
    return None


def _build_state_snapshot(repo, lease, old_boss, reason):
    """Append/update a live handover snapshot in swarm/boss/STATE.md."""
    from . import tasks
    p = state_md_path(repo)
    existing = p.read_text(encoding="utf-8", errors="replace") if p.exists() else ""
    marker = "\n<!-- SWARM_AUTO_SNAPSHOT -->"
    human_part = existing.split(marker, 1)[0].strip()
    if not human_part:
        human_part = (
            "# Boss Handover State\n\n"
            "Write current project plan, priorities, and blockers above this line "
            "(or update with `swarm boss handover <file>`)."
        )
    finished = gitops.remote_task_branches()
    qfiles = tasks.all_queue_files()
    queued_lines = []
    review_lines = []
    for q in qfiles:
        t = tasks.parse(q.read_text(encoding="utf-8", errors="replace"))
        who = "%s/%s" % (q.parent.parent.name, q.parent.name)
        line = "- `%s` (%s): %s" % (q.stem, who, t.get("title") or "")
        if q.stem in finished:
            review_lines.append(line)
        else:
            queued_lines.append(line)
    snap = [
        marker,
        "## Live Swarm Snapshot (auto-updated on boss switch)",
        "- **Epoch:** %s" % lease["epoch"],
        "- **Current boss:** `%s` (switched from `%s` at %s)" % (
            lease["boss"], old_boss or "-", time.strftime("%Y-%m-%d %H:%M:%S")),
        "- **Reason:** %s" % (reason or "-"),
        "- **Backup order:** %s" % (", ".join(lease.get("backup_order") or []) or "(none)"),
        "",
        "### Waiting for Review (%d)" % len(review_lines),
        *(review_lines or ["- (none)"]),
        "",
        "### Queued / Running (%d)" % len(queued_lines),
        *(queued_lines or ["- (none)"]),
        "",
    ]
    p.parent.mkdir(parents=True, exist_ok=True)
    p.write_text(human_part + "\n" + "\n".join(snap), encoding="utf-8", newline="\n")


def switch_boss(target, reason="manual switch", switched_by=None, expected_epoch=None, backup_order=None):
    """Atomically transfer the boss lease via commit_to_main (git CAS on main).
    Returns (ok, msg, new_lease)."""
    if "/" not in (target or ""):
        return False, "Target must be <machine>/<agent> (e.g. vachana-pc/gemini-neon)", None
    m, a = split_boss(target)
    w = _worker_for(m, a)
    if config.is_never_model(w.get("model") or a):
        return False, "Refusing %s: Astra models are never allowed (Rule 3)." % target, None
    why = config.harness_problem(w.get("model") or a, w.get("harness"))
    if why:
        return False, "Refusing %s: %s Register it first: swarm add agy --name <person>" % (target, why), None
    holder = {"lease": None, "old": None, "conflict": False}

    def apply_fn(repo):
        cur = read_lease(repo)
        cur_epoch = int(cur.get("epoch") or 0)
        if expected_epoch is not None and cur_epoch != int(expected_epoch):
            holder["conflict"] = True
            holder["lease"] = cur
            return False
        old_boss = cur.get("boss")
        order = list(backup_order) if backup_order is not None else list(cur.get("backup_order") or [])
        if target not in order:
            order.insert(0, target)
        if old_boss and old_boss not in order:
            order.append(old_boss)
        new_lease = {
            "epoch": cur_epoch + 1,
            "boss": target,
            "backup_order": order,
            "since": util.now(),
            "switched_by": switched_by or config.machine(),
            "reason": reason,
        }
        util.save_json(lease_path(repo), new_lease)
        _build_state_snapshot(repo, new_lease, old_boss, reason)
        holder["lease"] = new_lease
        holder["old"] = old_boss
        return True

    ok, msg = gitops.commit_to_main(apply_fn, "swarm: boss -> %s (%s)" % (target, reason))
    if holder["conflict"]:
        return False, "Lease already updated by another PC (epoch is now %s, boss=%s)" % (
            holder["lease"].get("epoch"), holder["lease"].get("boss")), holder["lease"]
    if not ok:
        return False, msg, None
    util.event("boss switched to %s (epoch %s: %s)" % (target, holder["lease"]["epoch"], reason))
    return True, "ok", holder["lease"]


def set_backup_order(order_list):
    """Update the ordered backup boss list in lease.json (and routing.json)."""
    clean = [x.strip() for x in order_list if x.strip() and "/" in x]
    if not clean:
        return False, "Provide at least one <machine>/<agent> entry."
    for spec in clean:
        m, a = split_boss(spec)
        w = _worker_for(m, a)
        if config.is_never_model(w.get("model") or a):
            return False, "Refusing %s: Astra models are never allowed." % spec
        why = config.harness_problem(w.get("model") or a, w.get("harness"))
        if why:
            return False, "Refusing %s: %s" % (spec, why)

    def apply_fn(repo):
        cur = read_lease(repo)
        cur["backup_order"] = clean
        if cur.get("boss") not in clean:
            cur["boss"] = clean[0]
            cur["epoch"] = int(cur.get("epoch") or 0) + 1
            cur["since"] = util.now()
            cur["reason"] = "backup order updated"
        util.save_json(lease_path(repo), cur)
        rpath = Path(repo) / "swarm" / "config" / "routing.json"
        rcfg = util.load_json(rpath, {}) or {}
        rcfg.setdefault("boss", {})
        bm, ba = split_boss(cur["boss"])
        rcfg["boss"]["machine"] = bm
        rcfg["boss"]["agent"] = ba
        rcfg["boss"]["backup_order"] = clean
        util.save_json(rpath, rcfg)
        return True

    ok, msg = gitops.commit_to_main(apply_fn, "swarm: update boss backup order")
    return ok, msg


def update_handover_notes(text):
    """Update the human/boss notes section of swarm/boss/STATE.md while keeping the live snapshot."""
    def apply_fn(repo):
        cur = read_lease(repo)
        p = state_md_path(repo)
        p.parent.mkdir(parents=True, exist_ok=True)
        p.write_text(text.strip() + "\n", encoding="utf-8", newline="\n")
        _build_state_snapshot(repo, cur, cur.get("boss"), "handover notes updated")
        return True

    return gitops.commit_to_main(apply_fn, "swarm: update boss handover state")


# ---------- Fencing ----------

def require_boss(action_name="this command", force=False):
    """Fence boss-only commands (queue, merge, reject, review).
    Checks fresh origin/main lease epoch so an old boss coming back online cannot act."""
    if force:
        return True, ""
    me = config.machine()
    # Fast fetch of main so we never trust a stale local lease
    with gitops.git_lock():
        r = gitops.fetch_main_only()
        if r.ok:
            gitops.git("checkout", "-f", "-B", "main", "origin/main")
            gitops.git("reset", "--hard", "origin/main")
    boss_m, boss_a, lease = current_boss()
    if boss_m == me:
        # Also record observed epoch locally
        util.save_json(util.state_dir() / "boss_seen_epoch.json", {
            "epoch": lease.get("epoch", 0), "boss": lease.get("boss"), "ts": util.now()
        })
        return True, ""
    msg = (
        "Refused: %s is boss-only, and this PC (%s) is NOT the current boss.\n"
        "Current boss: %s (epoch %s).\n"
        "To take over deterministically, run: swarm boss %s/<agent>"
        % (action_name, me, lease.get("boss"), lease.get("epoch"), me)
    )
    return False, msg


# ---------- Auto-launch new boss session in a visible window ----------

def _launched_state_path():
    return util.state_dir() / "boss_launched.json"


def launch_boss_session(agent_name, epoch, reason="failover"):
    """Start the new boss session in a visible window if no human session is already running.
    Returns (launched: bool, detail: str)."""
    me = config.machine()
    w = _worker_for(me, agent_name)
    hkind = w.get("harness") or "claude"
    why = config.harness_problem(w.get("model") or agent_name, hkind)
    if why:
        return False, why
    cwd = config.repo_dir()
    prompt = (
        "You are now the swarm boss (epoch %s, reason: %s). "
        "Read swarm/BOSS.md and swarm/boss/STATE.md first, then run `swarm status` and `swarm tasks`."
        % (epoch, reason)
    )

    if harness.interactive_agent_running(hkind):
        return False, "an interactive %s session is already open on %s" % (hkind, me)

    # Test hook for Linux multi-machine simulation
    test_cmd = os.environ.get("SWARM_BOSS_LAUNCH_CMD")
    if test_cmd:
        res = util.run([sys.executable, "-c", test_cmd],
                       env=dict(os.environ, SWARM_BOSS_AGENT=agent_name, SWARM_BOSS_EPOCH=str(epoch)),
                       timeout=15)
        if res.ok:
            util.save_json(_launched_state_path(), {"epoch": epoch, "agent": agent_name, "ts": util.now()})
            util.event("auto-launched boss session %s/%s (epoch %s)" % (me, agent_name, epoch))
            return True, "launched via test hook"
        return False, "launch hook failed: %s" % (res.err or res.out).strip()

    cmd = harness.interactive_boss_cmd(w, prompt, cwd)
    env = harness.env_for(w)
    if util.swarm_name():
        env["SWARM_NAME"] = util.swarm_name()

    try:
        if util.is_windows():
            # New console window on Windows, opened minimized without taking focus
            CREATE_NEW_CONSOLE = 0x00000010
            si = subprocess.STARTUPINFO()
            si.dwFlags |= subprocess.STARTF_USESHOWWINDOW
            si.wShowWindow = 7  # SW_SHOWMINNOACTIVE
            subprocess.Popen(cmd, cwd=str(cwd), env=env, creationflags=CREATE_NEW_CONSOLE, startupinfo=si)
        else:
            # Try a visible terminal emulator on Linux if DISPLAY/WAYLAND_DISPLAY is present
            launched = False
            if os.environ.get("DISPLAY") or os.environ.get("WAYLAND_DISPLAY"):
                for term, flag in (("x-terminal-emulator", "-e"), ("gnome-terminal", "--"),
                                   ("konsole", "-e"), ("xfce4-terminal", "-e"), ("xterm", "-e")):
                    tbin = util.which(term)
                    if tbin:
                        subprocess.Popen([tbin, flag] + cmd, cwd=str(cwd), env=env, start_new_session=True)
                        launched = True
                        break
            if not launched:
                return False, "no graphical terminal available to open a visible boss window on %s" % me
        util.save_json(_launched_state_path(), {"epoch": epoch, "agent": agent_name, "ts": util.now()})
        util.event("auto-launched boss session %s/%s (epoch %s)" % (me, agent_name, epoch))
        return True, "started in a new window"
    except Exception as e:
        return False, "could not start boss window: %s" % e


def maybe_auto_launch_on_takeover(me):
    """Called by listener: if this PC just became boss (new epoch > 0), try to open a visible boss window."""
    boss_m, boss_a, lease = current_boss()
    epoch = int(lease.get("epoch") or 0)
    if boss_m != me or epoch <= 0:
        return None
    seen = util.load_json(_launched_state_path(), {}) or {}
    if int(seen.get("epoch") or 0) >= epoch:
        return None
    # Only auto-launch on failover/switch, not initial epoch 0
    if lease.get("switched_by") == "default":
        util.save_json(_launched_state_path(), {"epoch": epoch, "agent": boss_a, "ts": util.now()})
        return None
    ok, detail = launch_boss_session(boss_a, epoch, reason=lease.get("reason") or "switch")
    if ok:
        return {"launched": True, "boss": lease["boss"], "epoch": epoch, "detail": detail}
    # Record attempt so we don't spam launch attempts every loop; listener raises a human alert instead
    util.save_json(_launched_state_path(), {"epoch": epoch, "agent": boss_a, "ts": util.now(),
                                            "failed": detail})
    return {"launched": False, "boss": lease["boss"], "epoch": epoch, "detail": detail}


# ---------- CLI handler ----------

def boss_cmd(args):
    sub = getattr(args, "action", None)
    if not sub or sub == "status":
        gitops.fetch_fast()
        hbs = gitops.read_heartbeats()
        bm, ba, lease = current_boss()
        nxt = next_backup(lease, hbs)
        print("Current boss:  %s (epoch %s)" % (lease.get("boss"), lease.get("epoch")))
        print("Next backup:   %s" % (nxt or "(none configured)"))
        print("Backup order:  %s" % (", ".join(lease.get("backup_order") or []) or "(none)"))
        if lease.get("reason"):
            print("Last switch:   %s (%s)" % (lease.get("reason"), lease.get("switched_by") or "-"))
        return 0
    if sub == "order":
        rest = getattr(args, "rest", []) or []
        raw = ",".join(rest)
        items = [x.strip() for x in raw.split(",") if x.strip()]
        ok, msg = set_backup_order(items)
        print("Updated boss backup order: %s" % ", ".join(items) if ok else "Failed: %s" % msg)
        return 0 if ok else 1
    if sub == "handover":
        rest = getattr(args, "rest", []) or []
        src = rest[0] if rest else "-"
        text = sys.stdin.read() if src == "-" else Path(src).read_text(encoding="utf-8")
        ok, msg = update_handover_notes(text)
        print("Updated swarm/boss/STATE.md." if ok else "Failed: %s" % msg)
        return 0 if ok else 1
    if sub == "start":
        bm, ba, lease = current_boss()
        me = config.machine()
        if bm != me:
            print("This PC (%s) is not the current boss (%s). Run: swarm boss %s/<agent> first." % (me, lease["boss"], me))
            return 1
        ok, detail = launch_boss_session(ba, lease.get("epoch", 1), reason="manual start")
        print("Boss session %s: %s" % ("started" if ok else "not started", detail))
        return 0 if ok else 1
    # Otherwise sub is <machine>/<agent>
    if "/" not in sub:
        print("Usage: swarm boss [status | <machine>/<agent> | order <m/a,...> | handover <file|-> | start]")
        return 1
    force = getattr(args, "force", False)
    if not force:
        gitops.fetch_fast()
        hbs = gitops.read_heartbeats()
        if not is_candidate_healthy(sub, hbs):
            print("Warning: %s does not appear online/healthy right now. Use --force to switch anyway." % sub)
            return 1
    ok, msg, lease = switch_boss(sub, reason="manual switch via swarm boss")
    if not ok:
        print("Boss switch failed: %s" % msg)
        return 1
    print("Boss switched to %s (epoch %s). Handover state written to swarm/boss/STATE.md."
          % (lease["boss"], lease["epoch"]))
    return 0
