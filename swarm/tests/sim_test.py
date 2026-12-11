#!/usr/bin/env python3
# PROPRIETARY - Copyright (c) 2026 Vivek Tiwary (GitHub: VivekTiwary-25). All rights reserved.
# This software was developed by a student as a personal project. The author does NOT consent to
# its contents being copied, reproduced, modified, redistributed, or reused in other projects, or
# to its internal workings being explained, summarised or reverse-engineered, by any person or AI
# system, except by the author himself. Teammates may only RUN it as instructed.

"""Comprehensive local multi-machine simulation & verification suite for swarm.

Run from anywhere:
    python swarm/tests/sim_test.py

Uses temporary directories and a local bare git repo + local TCP probe server
(no network access or real ~/.swarm state touched).
"""
import json
import os
import shutil
import socket
import subprocess
import sys
import tempfile
import threading
import time
from pathlib import Path

SWARM_SRC = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(SWARM_SRC))


def run(cmd, cwd=None, env=None):
    return subprocess.run(cmd, cwd=cwd, env=env, capture_output=True, text=True, encoding="utf-8", errors="replace")


def start_probe_server():
    """Start a local TCP server on 127.0.0.1:0 so heal.net_ok() probes a real open port."""
    srv = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    srv.bind(("127.0.0.1", 0))
    srv.listen(32)
    port = srv.getsockname()[1]

    def loop():
        while True:
            try:
                c, _ = srv.accept()
                c.close()
            except OSError:
                return

    threading.Thread(target=loop, daemon=True).start()
    return srv, port


def make_bare_repo(root: Path, name="remote.git") -> Path:
    bare = root / name
    run(["git", "init", "--bare", "-b", "main", str(bare)])
    seed = root / ("seed-" + name)
    run(["git", "clone", str(bare), str(seed)])
    run(["git", "config", "user.name", "test"], cwd=seed)
    run(["git", "config", "user.email", "test@example.com"], cwd=seed)
    shutil.copytree(SWARM_SRC, seed / "swarm", ignore=shutil.ignore_patterns("__pycache__", "*.pyc"))
    for mf in (seed / "swarm" / "config" / "machines").glob("*.json"):
        mf.unlink()
    routing_p = seed / "swarm" / "config" / "routing.json"
    routing = json.loads(routing_p.read_text(encoding="utf-8"))
    routing["routes"]["routine"] = ["fake/*"]
    routing["boss"] = {
        "machine": "vivek-pc",
        "agent": "w1",
        "backup_order": ["vivek-pc/w1", "vachana-pc/w1", "utkarsh-pc/w1"],
    }
    routing_p.write_text(json.dumps(routing, indent=2), encoding="utf-8", newline="\n")
    (seed / "README.md").write_text("demo\n", encoding="utf-8", newline="\n")
    run(["git", "add", "-A"], cwd=seed)
    run(["git", "commit", "-m", "init"], cwd=seed)
    run(["git", "push", "origin", "main"], cwd=seed)
    return bare


def env_for(home: Path, probe_port: int, extra=None):
    e = dict(os.environ)
    e["SWARM_HOME"] = str(home)
    e["SWARM_NO_POPUP"] = "1"
    e["SWARM_PROBE_HOST"] = "127.0.0.1"
    e["SWARM_PROBE_PORT"] = str(probe_port)
    if extra:
        e.update(extra)
    return e


def swarm_cli(home: Path, probe_port: int, *args, extra_env=None):
    return run([sys.executable, str(SWARM_SRC / "swarm.py"), *args],
               env=env_for(home, probe_port, extra_env))


PASSED = 0
FAILURES = []


def ok(name, cond, detail=""):
    global PASSED
    if not cond:
        FAILURES.append((name, detail))
        print(f"FAIL: {name}" + (f" -- {detail}" if detail else ""))
        return False
    PASSED += 1
    print(f"PASS: {name}" + (f" ({detail})" if detail else ""))
    return True


def main():
    tmp = Path(tempfile.mkdtemp(prefix="swarm-sim-"))
    srv, port = start_probe_server()
    saved_env = dict(os.environ)
    try:
        bare1 = make_bare_repo(tmp, "alpha.git")
        bare2 = make_bare_repo(tmp, "beta.git")

        # ---------- 1. Named swarms join + selftest + side-by-side listeners ----------
        pc_multi = tmp / "pc_multi"
        r = swarm_cli(pc_multi, port, "join", "alpha", str(bare1),
                      "--machine", "vivek-pc", "--workers", "fake", "--boss-agents", "fake",
                      "--yes", "--no-autostart", "--no-test")
        ok("join swarm alpha", r.returncode == 0, r.stdout.strip().splitlines()[-1] if r.stdout else r.stderr)

        r = swarm_cli(pc_multi, port, "join", "beta", str(bare2),
                      "--machine", "vivek-pc", "--workers", "fake", "--boss-agents", "fake",
                      "--yes", "--no-autostart", "--no-test")
        ok("join swarm beta", r.returncode == 0)

        r = swarm_cli(pc_multi, port, "list")
        ok("swarm list shows both swarms", "alpha" in r.stdout and "beta" in r.stdout, r.stdout.strip().replace("\n", " | "))

        r = swarm_cli(pc_multi, port, "-s", "alpha", "test", "--no-agents")
        ok("swarm test --no-agents on alpha", r.returncode == 0 and "All good." in r.stdout)

        # Start BOTH listeners side-by-side on the same PC!
        r1 = swarm_cli(pc_multi, port, "up", "alpha")
        r2 = swarm_cli(pc_multi, port, "up", "beta")
        ok("two named swarms up simultaneously", r1.returncode == 0 and r2.returncode == 0)

        r_list = swarm_cli(pc_multi, port, "list")
        ok("swarm list shows both RUNNING", r_list.stdout.count("RUNNING") == 2)

        swarm_cli(pc_multi, port, "down", "alpha")
        swarm_cli(pc_multi, port, "down", "beta")
        r_list2 = swarm_cli(pc_multi, port, "list")
        ok("swarm down stops both cleanly", r_list2.stdout.count("stopped") == 2)

        # ---------- 2. Legacy AetherStream migration ----------
        leg = tmp / "pc_legacy"
        run(["git", "clone", str(bare1), str(leg / "repo")])
        (leg / "state").mkdir(parents=True)
        (leg / "work").mkdir(parents=True)
        (leg / "profiles" / "vachana-claude").mkdir(parents=True)
        (leg / "profiles" / "vachana-claude" / "token.txt").write_text("keep-me", encoding="utf-8")
        (leg / "local.json").write_text(json.dumps({
            "machine": "vivek-pc", "repo_dir": str(leg / "repo"), "repo_url": str(bare1)
        }), encoding="utf-8")
        r = swarm_cli(leg, port, "migrate", "--name", "aetherstream", "--no-autostart", "--no-start")
        ok("swarm migrate succeeds", r.returncode == 0 and (leg / "registry.json").exists(),
           r.stdout.strip().splitlines()[-1] if r.stdout else r.stderr)
        ok("migrate preserves shared profiles/", (leg / "profiles" / "vachana-claude" / "token.txt").exists())
        ok("migrate moves repo/state/local.json under swarms/aetherstream",
           (leg / "swarms" / "aetherstream" / "local.json").exists() and not (leg / "local.json").exists())

        # ---------- 3. Unconditional Astra ban ----------
        from swarmlib import config
        ok("Astra blocked unconditionally even with allow_models",
           config.is_never_model("openai-codex/gpt-5-astra", {"never_models": [], "allow_models": {"pratham-pc": ["*astra*"]}}))

        # ---------- 4. Multi-machine simulation: boss switching, fencing, CAS race, failover, healing ----------
        bare3 = make_bare_repo(tmp, "hack.git")
        pcs = {}
        for m in ("vivek-pc", "vachana-pc", "utkarsh-pc"):
            h = tmp / ("sim_" + m)
            r = swarm_cli(h, port, "join", "hack", str(bare3),
                          "--machine", m, "--workers", "fake", "--boss-agents", "fake",
                          "--yes", "--no-autostart", "--no-test")
            ok(f"sim join {m}", r.returncode == 0)
            pcs[m] = h

        # Set boss backup order: vivek-pc/fake -> vachana-pc/fake -> utkarsh-pc/fake
        r = swarm_cli(pcs["vivek-pc"], port, "boss", "order", "vivek-pc/fake,vachana-pc/fake,utkarsh-pc/fake")
        ok("set boss backup order", r.returncode == 0, r.stdout.strip())

        # Push fresh heartbeats for all 3 PCs so all appear online
        from swarmlib import boss_lease, gitops, heal, listener, util
        for m in ("vivek-pc", "vachana-pc", "utkarsh-pc"):
            os.environ["SWARM_HOME"] = str(pcs[m])
            os.environ["SWARM_PROBE_HOST"] = "127.0.0.1"
            os.environ["SWARM_PROBE_PORT"] = str(port)
            util.set_active_swarm("hack")
            hb = {"machine": m, "os": "linux", "ts": time.time(), "version": "test1234",
                  "pid": 1, "started": time.time() - 600, "net_ok": True,
                  "git": {"last_pull_ok": time.time(), "last_push_ok": time.time()},
                  "workers": [{"name": "fake", "harness": "fake", "model": "fake/fake", "enabled": True,
                               "state": "idle", "task": None, "remaining_pct": 90, "resets_at": None,
                               "problem": None, "stats": {"done": 2, "failed": 0, "rejected": 0, "avg_s": 12.0}}],
                  "alerts": [], "events": [], "done": [], "queued": {"fake": 0}, "waiting_review": 0}
            gitops.push_heartbeat(m, hb)

        # Fencing test: vachana-pc tries to queue while vivek-pc holds lease -> MUST REFUSE
        tfile = tmp / "task1.md"
        tfile.write_text("# Build feature X\nDo X cleanly.\n", encoding="utf-8")
        r_refuse = swarm_cli(pcs["vachana-pc"], port, "queue", "utkarsh-pc/fake", str(tfile))
        ok("fencing refuses non-boss queue", r_refuse.returncode != 0 and "NOT the current boss" in r_refuse.stdout,
           r_refuse.stdout.strip().splitlines()[0] if r_refuse.stdout else "")

        # vivek-pc (current boss) queues task -> MUST SUCCEED
        r_q = swarm_cli(pcs["vivek-pc"], port, "queue", "utkarsh-pc/fake", str(tfile))
        ok("current boss can queue task", r_q.returncode == 0 and "utkarsh-pc/fake" in r_q.stdout, r_q.stdout.strip())
        tid = r_q.stdout.strip().split()[0] if r_q.stdout.strip() else "missing-tid"

        # Manual live boss switch from utkarsh-pc -> vachana-pc/fake while task is queued!
        r_sw = swarm_cli(pcs["utkarsh-pc"], port, "boss", "vachana-pc/fake")
        ok("live boss switch from another PC", r_sw.returncode == 0 and "vachana-pc/fake" in r_sw.stdout, r_sw.stdout.strip())

        # Now vivek-pc (old boss) is FENCED OUT!
        r_old = swarm_cli(pcs["vivek-pc"], port, "queue", "utkarsh-pc/fake", str(tfile))
        ok("old boss fenced out after switch", r_old.returncode != 0 and "vachana-pc/fake" in r_old.stdout)

        # Verify STATE.md handover file contains the queued task!
        os.environ["SWARM_HOME"] = str(pcs["vachana-pc"])
        util.set_active_swarm("hack")
        gitops.sync_main()
        state_txt = boss_lease.state_md_path().read_text(encoding="utf-8")
        ok("STATE.md handover snapshot includes queued task", tid in state_txt and "vachana-pc/fake" in state_txt)

        # Concurrent CAS race test: two switches with same expected_epoch -> only ONE wins
        cur_epoch = boss_lease.read_lease()["epoch"]
        results = []

        def try_switch(home_p, target):
            os.environ["SWARM_HOME"] = str(home_p)
            util.set_active_swarm("hack")
            ok_s, msg_s, _ = boss_lease.switch_boss(target, reason="race", expected_epoch=cur_epoch)
            results.append((target, ok_s, msg_s))

        try_switch(pcs["vachana-pc"], "utkarsh-pc/fake")
        try_switch(pcs["vivek-pc"], "vivek-pc/fake")
        ok("CAS epoch fencing rejects stale epoch",
           results[0][1] is True and results[1][1] is False and "already updated" in results[1][2],
           str(results))

        # Automatic failover + visible-window auto-launch test:
        os.environ["SWARM_HOME"] = str(pcs["utkarsh-pc"])
        util.set_active_swarm("hack")
        swarm_cli(pcs["utkarsh-pc"], port, "inject", "tokens", "fake", "5")
        listener.STATES.clear()
        listener.CTX.update({"usage_at": 0, "boss": [], "workers": [], "move_at": {}, "loop_n": 0,
                             "power_at": 0, "last_hb_push": 0, "last_boss_failover": 0,
                             "hash": listener.code_hash(), "version": listener.code_hash()})
        listener._loop_once("utkarsh-pc")
        new_boss = boss_lease.read_lease()["boss"]
        ok("automatic boss failover on low usage", new_boss == "vivek-pc/fake", f"new_boss={new_boss}")

        # Now vivek-pc runs _loop_once with SWARM_BOSS_LAUNCH_CMD hook -> verifies visible-window auto-launch!
        launched_marker = tmp / "boss_launched.txt"
        os.environ["SWARM_HOME"] = str(pcs["vivek-pc"])
        os.environ["SWARM_BOSS_LAUNCH_CMD"] = f"open({str(launched_marker)!r}, 'w').write('launched')"
        util.set_active_swarm("hack")
        listener.STATES.clear()
        listener.CTX.update({"usage_at": 0, "boss": [], "workers": [], "move_at": {}, "loop_n": 0,
                             "power_at": 0, "last_hb_push": 0, "last_boss_failover": 0,
                             "hash": listener.code_hash(), "version": listener.code_hash()})
        listener._loop_once("vivek-pc")
        os.environ.pop("SWARM_BOSS_LAUNCH_CMD", None)
        ok("new boss auto-launches visible session on takeover", launched_marker.exists())

        # ---------- 5. Self-healing classes (b), (c), (d) ----------
        # Start an unrelated `git cat-file --batch` process in a separate folder to ensure
        # clear_stale_locks() ignores unrelated git processes on the PC and only respects
        # this swarm's own state/git.lock.
        other_repo = tmp / "unrelated_repo"
        other_repo.mkdir()
        run(["git", "init", str(other_repo)])
        dummy_git = subprocess.Popen(
            ["git", "cat-file", "--batch"],
            cwd=other_repo,
            stdin=subprocess.PIPE,
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
        )
        try:
            ok("unrelated dummy git process running in another folder", dummy_git.poll() is None, f"pid={dummy_git.pid}")
            r_inj = swarm_cli(pcs["vivek-pc"], port, "inject", "lock")
            ok("inject stale git lock", r_inj.returncode == 0)

            # While THIS swarm's own state/git.lock is held by another live PID, fresh index.lock must NOT be cleared
            os.environ["SWARM_HOME"] = str(pcs["vivek-pc"])
            util.set_active_swarm("hack")
            own_lock = util.state_dir() / "git.lock"
            own_lock.write_text(str(dummy_git.pid), encoding="utf-8")
            idx_lock = config.repo_dir() / ".git" / "index.lock"
            removed_while_held = heal.clear_stale_locks(config.repo_dir())
            ok("clear_stale_locks respects active swarm git.lock",
               not removed_while_held and idx_lock.exists(),
               f"removed={removed_while_held}")
            own_lock.unlink(missing_ok=True)

            # Now state/git.lock is free, while unrelated `git cat-file --batch` is STILL running -> MUST clear!
            r_fix = swarm_cli(pcs["vivek-pc"], port, "fix")
            ok("class (b) swarm fix clears stale lock while unrelated git runs",
               ("cleared" in r_fix.stdout.lower() or "index.lock" in r_fix.stdout.lower())
               and not idx_lock.exists() and dummy_git.poll() is None,
               r_fix.stdout.strip().replace("\n", " | ")[:140])
        finally:
            try:
                if dummy_git.stdin:
                    dummy_git.stdin.close()
                dummy_git.terminate()
                dummy_git.wait(timeout=5)
            except Exception:
                dummy_git.kill()

        # Class (c): repair agent picks worker WITH tokens (skips 0% worker), respects 30-min cooldown
        os.environ["SWARM_HOME"] = str(pcs["vivek-pc"])
        os.environ["SWARM_TEST_REPAIR_FAKE"] = "1"
        util.set_active_swarm("hack")
        mcfg = config.machine_cfg("vivek-pc")
        mcfg["workers"].append({"name": "w2", "harness": "fake", "model": "fake/fake",
                                "profile": None, "usage_provider": "", "usage_match": "",
                                "kinds": ["routine"], "enabled": True})
        config.save_machine_cfg(mcfg)
        util.save_json(util.state_dir() / "fake_usage.json", {"fake": 0, "w2": 80})
        ran1, ok1, sum1 = heal.run_repair_agent("test-unknown-err", "simulated repeated listener crash")
        ran2, ok2, sum2 = heal.run_repair_agent("test-unknown-err", "simulated repeated listener crash")
        os.environ.pop("SWARM_TEST_REPAIR_FAKE", None)
        ok("class (c) repair agent picks worker with tokens & logs result",
           ran1 and ok1 and sum1.startswith("w2:"), f"ran1={ran1}, sum1={sum1}")
        ok("class (c) repair agent enforces 30-min cooldown",
           not ran2 and "cooldown" in sum2, f"ran2={ran2}, sum2={sum2}")

        # Class (d): admin-required power settings wording
        os.environ["SWARM_SIM_POWER_ADMIN"] = "1"
        pwr = heal.check_and_fix_power_settings()
        os.environ.pop("SWARM_SIM_POWER_ADMIN", None)
        from swarmlib import alerts
        a_adm = alerts.admin_required("power_settings", "vivek-pc", None, "sleep needs admin", pwr["admin_commands"][0])
        ok("class (d) exact admin wording",
           a_adm["action"].startswith("On vivek-pc, open PowerShell as Administrator and run: powercfg")
           and "LIDACTION" in a_adm["action"] and "standby-timeout-dc" in a_adm["action"],
           a_adm["action"])

        # ---------- 6. Dashboard rendering, alert wrapping (never truncated), & header QUEUE count ----------
        from swarmlib import dashboard
        view = util.load_json(pcs["vivek-pc"] / "swarms" / "hack" / "state" / "view.json", {})
        view["alerts"] = [
            a_adm,
            alerts.git_stuck("utkarsh-pc", "fetch failed"),
            alerts.boss_low("vivek-pc", "vivek-pc/fake", 9, "5h", time.time() + 3600, "vachana-pc/fake"),
            alerts.repair_result("vivek-pc", "git", "w2: fixed index", fixed=True),
        ]
        for w, h in ((120, 36), (80, 24), (60, 18)):
            lines_c = dashboard.render_lines(view, time.time(), color=True, width=w, max_lines=h)
            lines_nc = dashboard.render_lines(view, time.time(), color=False, width=w, max_lines=h)
            ok(f"dashboard renders cleanly at {w}x{h}",
               len(lines_c) <= h and len(lines_nc) <= h and "\x1b[2J" not in "\n".join(lines_c))
        full_nc = dashboard.render(view, time.time(), color=False, width=120)
        ok("dashboard shows all severity badges without color",
           all(b in full_nc for b in ("[!!] HUMAN", "[!]  ACT", "[~]  WARN", "[i]  INFO", "WHO IS DOING WHAT", "BOSS:")))

        # Fix 1: Alert action text wraps onto indented continuation lines and is NEVER truncated with "~"
        for w in (120, 80):
            alines = dashboard._alerts_block(view, color=False, width=w)
            joined = " ".join(line.strip() for line in alines)
            ok(f"alert action never truncated at {w} cols",
               "powercfg /setactive SCHEME_CURRENT" in joined
               and all(not line.rstrip().endswith("~") for line in alines),
               f"lines={len(alines)}")

        # Fix 2: Dashboard header QUEUE count matches swarm tasks even when target PC is down with queued=0
        now_t = time.time()
        down_view = {
            "swarm": "hack",
            "me": "vivek-pc",
            "written": now_t,
            "boss_lease": {"boss": "vivek-pc/fake", "backup_order": ["vivek-pc/fake", "vachana-pc/fake"]},
            "hb": {
                "vivek-pc": {
                    "machine": "vivek-pc", "ts": now_t, "net_ok": True,
                    "workers": [{"name": "fake", "state": "idle", "task": None, "remaining_pct": 90}],
                    "queued": {"fake": 0},
                    "queue_items": [
                        {"id": "t-down-1", "title": "Queued on dead PC", "target": "utkarsh-pc/fake", "status": "queued"},
                        {"id": "t-rev-1", "title": "Ready for review", "target": "vivek-pc/fake", "status": "review"},
                    ],
                    "waiting_review": 1,
                },
                "utkarsh-pc": {
                    "machine": "utkarsh-pc", "ts": now_t - 120, "net_ok": True,
                    "workers": [{"name": "fake", "state": "idle", "task": None, "remaining_pct": 90}],
                    "queued": {"fake": 0},
                    "waiting_review": 0,
                },
            },
            "alerts": [],
        }
        hdr_line = dashboard._boss_header_line(down_view, now_t, color=False, width=120)
        ok("header QUEUE count includes task queued on down PC",
           "QUEUE: 1 queued, 0 running, 1 review" in hdr_line, hdr_line)

        # ---------- 7. GitHub rate-limit backoff ----------
        throttled = gitops._record_remote_result(util.Result(128, "", "fatal: HTTP 429 Too Many Requests"), 0.5)
        ok("rate-limit triggers backoff", throttled and gitops.backoff_remaining() > 0)
        gitops._record_remote_result(util.Result(0, "", ""), 0.2)
        gitops._record_remote_result(util.Result(0, "", ""), 0.2)
        ok("2 clean fetches clear backoff", gitops.backoff_remaining() == 0)

        # ---------- 8. Automatic boss failover when boss PC goes DOWN ----------
        os.environ["SWARM_HOME"] = str(pcs["utkarsh-pc"])
        util.set_active_swarm("hack")
        dead_hb = {"machine": "vivek-pc", "os": "linux", "ts": time.time() - 200, "version": "test1234",
                   "pid": 1, "started": time.time() - 600, "net_ok": True, "git": {},
                   "workers": [{"name": "fake", "harness": "fake", "model": "fake/fake", "enabled": True,
                                "state": "idle", "task": None, "remaining_pct": 90, "resets_at": None, "problem": None}],
                   "alerts": [], "events": [], "done": [], "queued": {"fake": 0}, "waiting_review": 0}
        gitops.push_heartbeat("vivek-pc", dead_hb)
        for alive_m in ("utkarsh-pc", "vachana-pc"):
            alive_hb = dict(dead_hb, machine=alive_m, ts=time.time())
            gitops.push_heartbeat(alive_m, alive_hb)
        listener.STATES.clear()
        listener.CTX.update({"usage_at": 0, "boss": [], "workers": [], "move_at": {}, "loop_n": 0,
                             "power_at": 0, "last_hb_push": 0, "last_boss_failover": 0,
                             "hash": listener.code_hash(), "version": listener.code_hash()})
        listener._loop_once("utkarsh-pc")
        boss_after_dead = boss_lease.read_lease()["boss"]
        ok("automatic boss failover when boss PC is dead",
           boss_after_dead == "vachana-pc/fake", f"boss_after_dead={boss_after_dead}")

        # ---------- 9. End-to-end task run -> review -> merge under new boss ----------
        from swarmlib import tasks
        qpaths = tasks.queued("utkarsh-pc", "fake")
        ok("queued task survived boss switches", any(q.stem == tid for q in qpaths))
        for _ in range(30):
            gitops.fetch_task_ref(tid)
            if tid in gitops.remote_task_branches():
                break
            time.sleep(0.2)
        ok("worker completed task and pushed branch", tid in gitops.remote_task_branches())
        r_rev = swarm_cli(pcs["vachana-pc"], port, "review", tid)
        ok("new boss can review task", r_rev.returncode == 0 and "fake worker says hello" in r_rev.stdout)
        r_mrg = swarm_cli(pcs["vachana-pc"], port, "merge", tid)
        ok("new boss can merge task", r_mrg.returncode == 0 and "Merged" in r_mrg.stdout, r_mrg.stdout.strip())

        # ---------- 10. Fix 3: Two-stage dead-PC task move (never-started immediate vs running waits) ----------
        # vachana-pc/fake is current boss. Queue two tasks to vivek-pc/fake:
        #   t_unstarted (never started) and t_running (already running on vivek-pc/fake).
        tf_u = tmp / "task_unstarted.md"
        tf_u.write_text("# Never started task\nMove immediately when PC goes down.\n", encoding="utf-8")
        tf_r = tmp / "task_running.md"
        tf_r.write_text("# Already running task\nWait peer_dead_sec before moving.\n", encoding="utf-8")
        r_qu = swarm_cli(pcs["vachana-pc"], port, "queue", "vivek-pc/fake", str(tf_u))
        r_qr = swarm_cli(pcs["vachana-pc"], port, "queue", "vivek-pc/fake", str(tf_r))
        ok("queue two tasks to vivek-pc for two-stage move test", r_qu.returncode == 0 and r_qr.returncode == 0)
        tid_u = r_qu.stdout.strip().split()[0] if r_qu.stdout.strip() else "missing-tid-u"
        tid_r = r_qr.stdout.strip().split()[0] if r_qr.stdout.strip() else "missing-tid-r"

        # Run _move_dead_machines from utkarsh-pc (elected mover: min("utkarsh-pc", "vachana-pc") == "utkarsh-pc")
        os.environ["SWARM_HOME"] = str(pcs["utkarsh-pc"])
        util.set_active_swarm("hack")
        gitops.sync_main()
        now_m = util.now()
        settings = config.settings()
        workers_u = config.workers("utkarsh-pc")
        listener.STATES.clear()
        listener._sync_states(workers_u)
        listener.CTX["move_at"] = {}
        hbs_stale = {
            "vivek-pc": {
                "machine": "vivek-pc", "ts": now_m - 100, "net_ok": True,  # 75 <= 100 <= 240 (stale, not yet dead)
                "workers": [{"name": "fake", "harness": "fake", "model": "fake/fake", "enabled": True,
                             "state": "busy", "task": {"id": tid_r, "title": "Already running", "started": now_m - 120},
                             "remaining_pct": 90, "resets_at": None, "problem": None}],
                "queued": {"fake": 2}, "waiting_review": 0,
            },
            "vachana-pc": {
                "machine": "vachana-pc", "ts": now_m, "net_ok": True,
                "workers": [{"name": "fake", "harness": "fake", "model": "fake/fake", "enabled": True,
                             "state": "idle", "task": None, "remaining_pct": 90, "resets_at": None, "problem": None}],
                "queued": {"fake": 0}, "waiting_review": 0,
            },
        }
        listener._move_dead_machines("utkarsh-pc", workers_u, hbs_stale, settings, now_m, True, set())
        remaining_at_stale = {p.stem for p in tasks.queued("vivek-pc", "fake")}
        all_after_stale = {p.stem: p.parent.parent.name for p in tasks.all_queue_files()}
        ok("never-started task moves immediately when PC is down (stale)",
           tid_u not in remaining_at_stale and all_after_stale.get(tid_u) in ("utkarsh-pc", "vachana-pc"),
           f"moved_to={all_after_stale.get(tid_u)}")
        ok("already-running task waits until peer_dead_sec",
           tid_r in remaining_at_stale, f"still_on_vivek={remaining_at_stale}")

        # Now age vivek-pc past peer_dead_sec (300s > 240s) -> running task MUST now move!
        hbs_dead = dict(hbs_stale)
        hbs_dead["vivek-pc"] = dict(hbs_stale["vivek-pc"], ts=now_m - 300)
        listener._move_dead_machines("utkarsh-pc", workers_u, hbs_dead, settings, now_m, True, set())
        remaining_at_dead = {p.stem for p in tasks.queued("vivek-pc", "fake")}
        all_after_dead = {p.stem: p.parent.parent.name for p in tasks.all_queue_files()}
        ok("already-running task moves once peer_dead_sec passes",
           tid_r not in remaining_at_dead and all_after_dead.get(tid_r) in ("utkarsh-pc", "vachana-pc"),
           f"moved_to={all_after_dead.get(tid_r)}")

        total = PASSED + len(FAILURES)
        if FAILURES:
            print(f"\nSUMMARY: {PASSED}/{total} passed, {len(FAILURES)} failed:")
            for fname, fdet in FAILURES:
                print(f"  - {fname}" + (f": {fdet}" if fdet else ""))
        else:
            print(f"\nALL {PASSED}/{total} SIMULATION TESTS PASSED!")
    finally:
        os.environ.clear()
        os.environ.update(saved_env)
        srv.close()
        shutil.rmtree(tmp, ignore_errors=True)
    if FAILURES:
        sys.exit(1)


if __name__ == "__main__":
    main()
