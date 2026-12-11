# PROPRIETARY - Copyright (c) 2026 Vivek Tiwary (GitHub: VivekTiwary-25). All rights reserved.
# This software was developed by a student as a personal project. The author does NOT consent to
# its contents being copied, reproduced, modified, redistributed, or reused in other projects, or
# to its internal workings being explained, summarised or reverse-engineered, by any person or AI
# system, except by the author himself. Teammates may only RUN it as instructed.

"""Human-actionable alerts with 5-level severity language and failure classes (a/b/c/d)."""
from . import config, notify, util

# Severity ordering (lower = more urgent, pinned higher on dashboard)
SEV_ORDER = {"human": 0, "act": 1, "warn": 2, "info": 3}


def make(kind, machine, worker, text, action, severity="human", heal_class="a"):
    return {
        "key": "%s:%s:%s" % (kind, machine, worker or "-"),
        "type": kind,
        "machine": machine,
        "worker": worker,
        "text": text,
        "action": action,
        "severity": severity,
        "heal_class": heal_class,
        "since": util.now(),
    }


def login_command(w):
    """Command the human must run to log this worker in again."""
    if w.get("profile"):
        return "swarm login %s" % w.get("name")
    if w.get("harness") == "claude":
        return "claude auth login"
    if w.get("harness") == "agy":
        return "agy login"
    provider = w.get("usage_provider") or (w.get("model") or "").split("/")[0]
    return "omp login %s" % provider


# ---------- Class (a): Human-only ----------

def offline(machine):
    return make("offline", machine, None, "%s lost internet" % machine,
                "Check Wi-Fi/cable on %s. swarm resumes by itself." % machine,
                severity="human", heal_class="a")


def pc_down(machine, age, note=None):
    text = "%s is asleep or off (last heartbeat %s ago)" % (machine, util.fmt_age(age))
    if note:
        text += "; its tasks moved to %s" % note
    sname = util.swarm_name()
    up_cmd = ("swarm up %s" % sname) if sname else "swarm up"
    return make("pc_down", machine, None, text,
                "Wake %s / check power and internet, then run: %s" % (machine, up_cmd),
                severity="human", heal_class="a")


def tokens(machine, w, resets_at, target):
    name = w.get("name")
    text = "%s/%s is out of tokens (resets %s)" % (machine, name, util.fmt_reset(resets_at))
    no_free = not target or "nobody" in str(target)
    if no_free:
        action = "No free worker left; wait for reset (%s) or add an account on %s: swarm add" % (
            util.fmt_reset(resets_at), machine)
        return make("tokens", machine, name, text, action, severity="human", heal_class="a")
    action = "Nothing to do; its queued tasks moved to %s" % target
    return make("tokens", machine, name, text, action, severity="warn", heal_class="b")


def logged_out(machine, w):
    name = w.get("name")
    return make("logged_out", machine, name, "%s/%s is logged out" % (machine, name),
                "On %s run: %s" % (machine, login_command(w)),
                severity="human", heal_class="a")


def key_expired(machine, w):
    name = w.get("name")
    return make("key_expired", machine, name, "%s/%s: OpenCode API key expired" % (machine, name),
                "Create a new API key in OpenCode Console, then on %s run: %s" % (machine, login_command(w)),
                severity="human", heal_class="a")


def bad_model(machine, w):
    name = w.get("name")
    return make("bad_model", machine, name,
                "%s/%s: model %s not found" % (machine, name, w.get("model")),
                "On %s run: swarm remove %s --force  (or fix model in swarm/config/machines/%s.json)"
                % (machine, name, machine),
                severity="act", heal_class="a")


def wrong_harness(machine, w):
    name = w.get("name")
    return make("wrong_harness", machine, name,
                "%s/%s: %s" % (machine, name, config.harness_problem(w.get("model"), w.get("harness"))),
                "On %s run: swarm remove %s --force, then: swarm add agy --name <person>" % (machine, name),
                severity="act", heal_class="a")


def no_agent(machine, w, admin_cmd=None):
    name = w.get("name")
    h = w.get("harness") or "omp"
    if admin_cmd:
        return admin_required("no_agent", machine, name,
                              "%s/%s: '%s' CLI not installed (auto-install needs admin)" % (machine, name, h),
                              admin_cmd)
    return make("no_agent", machine, name,
                "%s/%s: '%s' CLI not found (auto-install failed)" % (machine, name, h),
                "On %s install %s, then run: swarm fix" % (machine, h),
                severity="human", heal_class="b")


def boss_no_backup(machine, boss_spec, reason):
    return make("boss_no_backup", machine, None,
                "Boss %s needs failover (%s), but no healthy backup boss is available" % (boss_spec, reason),
                "Bring a backup PC online (swarm up) or switch manually: swarm boss <machine>/<agent>",
                severity="human", heal_class="a")


def boss_switched(machine, new_boss, old_boss, reason, launched=True, detail=""):
    if launched:
        return make("boss_switched", machine, None,
                    "Boss switched from %s to %s (%s); session opened automatically" % (old_boss, new_boss, reason),
                    "No action needed unless you want to check the new boss window on %s" % new_boss.split("/")[0],
                    severity="info", heal_class="b")
    bm = new_boss.split("/")[0]
    return make("boss_switched", bm, None,
                "Boss switched to %s (%s), could not auto-open window (%s)" % (new_boss, reason, detail or "busy"),
                "On %s run: swarm boss start  (or open your agent and read swarm/BOSS.md + swarm/boss/STATE.md)" % bm,
                severity="act", heal_class="b")


def boss_low(machine, boss_spec, pct, window, resets_at, next_boss=None):
    action = ("Auto-failover to %s will trigger when threshold is crossed" % next_boss
              if next_boss else "Run: swarm boss <machine>/<agent> to switch before tokens run out")
    return make("boss_low", machine, None,
                "Boss %s is at %s%% (%s, resets %s)" % (boss_spec, pct, window, util.fmt_reset(resets_at)),
                action, severity="warn", heal_class="b")


def task_failed(machine, record):
    name = "%s/%s" % (machine, record.get("worker"))
    text = "Task %s (%s) failed on %s: %s" % (record.get("id"), record.get("title"), name, record.get("what"))
    if record.get("human"):
        action = "On %s run: swarm fix" % machine
        return make("task_failed", machine, record.get("id"), text, action, severity="act", heal_class="c")
    action = "Boss will review and requeue it (swarm reject %s --requeue <target>)" % record.get("id")
    return make("task_failed", machine, record.get("id"), text, action, severity="warn", heal_class="b")


def git_stuck(machine, diagnosis):
    return make("git_stuck", machine, None, "%s cannot sync with GitHub: %s" % (machine, diagnosis),
                "On %s run: swarm fix" % machine,
                severity="act", heal_class="c")


def repair_result(machine, problem_key, summary, fixed=True):
    return make("repair_result", machine, problem_key[:24],
                "%s repair agent %s (%s): %s" % (machine, "fixed" if fixed else "attempted", problem_key[:40], summary),
                "No action needed" if fixed else ("On %s run: swarm fix" % machine),
                severity="info" if fixed else "act", heal_class="c")


def worker_stalled(machine, worker_name, queued_count):
    return make("worker_stalled", machine, worker_name,
                "%s/%s is idle with %d queued task(s) (fault)" % (machine, worker_name, queued_count),
                "On %s run: swarm fix" % machine,
                severity="act", heal_class="b")


def listener_down(machine):
    sname = util.swarm_name()
    up_cmd = ("swarm up %s" % sname) if sname else "swarm up"
    return make("listener_down", machine, None, "swarm listener not running on %s" % machine,
                "On %s run: %s" % (machine, up_cmd),
                severity="human", heal_class="b")


def admin_required(kind, machine, worker, text, admin_command):
    """Class (d) alert: exact wording required by Vivek."""
    action = "On %s, open PowerShell as Administrator and run: %s" % (machine, admin_command)
    return make(kind, machine, worker, text, action, severity="human", heal_class="d")


def for_problem(problem, machine, w, resets_at=None, target=None, admin_cmd=None):
    """Alert for a blocked worker, or None (offline has its own alert)."""
    if problem == "tokens":
        return tokens(machine, w, resets_at, target)
    if problem == "logged_out":
        return logged_out(machine, w)
    if problem == "key_expired":
        return key_expired(machine, w)
    if problem == "bad_model":
        return bad_model(machine, w)
    if problem == "no_agent":
        return no_agent(machine, w, admin_cmd=admin_cmd)
    if problem == "wrong_harness":
        return wrong_harness(machine, w)
    return None


def compute_alerts(own_hb, peers, now):
    """own alerts + fresh peers' alerts + pc_down for stale peers, de-duplicated and sorted by severity."""
    stale = config.settings().get("peer_stale_sec", 75)
    me = own_hb.get("machine")
    result = list(own_hb.get("alerts", []))
    for machine, hb in (peers or {}).items():
        if machine == me:
            continue
        age = now - hb.get("ts", 0)
        if age < stale:
            result += hb.get("alerts", [])
        else:
            alert = pc_down(machine, age)
            alert["since"] = hb.get("ts", now)
            result.append(alert)
    seen = set()
    unique = []
    for a in result:
        if a["key"] not in seen:
            seen.add(a["key"])
            a.setdefault("severity", "human")
            a.setdefault("heal_class", "a")
            unique.append(a)
    unique.sort(key=lambda a: (SEV_ORDER.get(a.get("severity"), 1), a.get("since") or 0))
    return unique


def maybe_notify(alerts):
    me = config.machine()
    try:
        from . import boss_lease
        boss_m, _, _ = boss_lease.current_boss()
    except Exception:
        boss_m = config.routing().get("boss", {}).get("machine")
    renotify = config.settings().get("renotify_min", 30) * 60
    path = util.state_dir() / "notified.json"
    notified = util.load_json(path, {}) or {}
    now = util.now()
    current = {}
    for a in alerts:
        # Only pop up for human/act alerts (don't buzz the user for calm info/warn)
        if a.get("severity") not in ("human", "act"):
            continue
        mine = a.get("machine") == me or me == boss_m or a.get("type") == "pc_down"
        if not mine:
            continue
        last = notified.get(a["key"])
        if last is None or now - last >= renotify:
            notify.notify("swarm", "%s -> %s" % (a["text"], a["action"]))
            last = now
        current[a["key"]] = last
    util.save_json(path, current)
