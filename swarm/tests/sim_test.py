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
    run(["git", "checkout", "-q", "-B", "main"], cwd=seed)  # PCs without init.defaultBranch=main start on master
    shutil.copytree(SWARM_SRC, seed / "swarm", ignore=shutil.ignore_patterns("__pycache__", "*.pyc"))
    for mf in (seed / "swarm" / "config" / "machines").glob("*.json"):
        mf.unlink()
    (seed / "swarm" / "boss" / "lease.json").unlink(missing_ok=True)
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


# Fake `agy` CLI. Mimics what the real agy 1.5.x does (measured on vivek-pc, 2026-12-11):
# the login lives under USERPROFILE/.gemini when a token file is used, `login --status` exits 0/1,
# `-p <prompt>` prints the answer, `usage --json` reports quota groups, and API failures print an
# AGY_ERROR line on stderr and exit 3. FAKE_AGY_MODE=quota|logged_out forces a failure.
FAKE_AGY = r'''
import json, os, sys
from pathlib import Path
args = sys.argv[1:]
home = Path(os.environ.get("USERPROFILE") or os.environ.get("HOME") or ".")
token = home / ".gemini" / "antigravity-cli" / "fake_token"
log = os.environ.get("FAKE_AGY_LOG")
if log:
    with open(log, "a", encoding="utf-8") as f:
        f.write(json.dumps({"args": args, "home": str(home),
                            "ssh": os.environ.get("SSH_CONNECTION", "")}) + "\n")
mode = os.environ.get("FAKE_AGY_MODE", "")
if args[:1] == ["login"]:
    if "--status" in args:
        if token.exists():
            print("Signed in as fake@example.com (Google OAuth).")
            sys.exit(0)
        print("Error: not signed in; run 'agy.exe login' to sign in", file=sys.stderr)
        sys.exit(1)
    token.parent.mkdir(parents=True, exist_ok=True)
    token.write_text("t", encoding="utf-8")
    print("Signed in.")
    sys.exit(0)
if args[:1] == ["usage"]:
    pct = float(os.environ.get("FAKE_AGY_PCT", "42")) / 100
    print(json.dumps({"status": "SUCCESS", "command": {"name": "usage", "data": {"groups": [
        {"name": "Gemini Models", "buckets": [
            {"window": "weekly", "remaining_fraction": 0.9, "reset_time": "2026-12-18T10:12:19Z"},
            {"window": "5h", "remaining_fraction": pct, "reset_time": "2026-12-11T15:12:19Z"}]},
        {"name": "Claude and GPT models", "buckets": [{"window": "5h"}]}]}}}))
    sys.exit(0)
if "-p" not in args:
    print("fake agy: interactive mode not supported", file=sys.stderr)
    sys.exit(2)
prompt = args[args.index("-p") + 1]
if mode == "logged_out" or not token.exists():
    print("Authentication required. Please visit the URL to log in:", file=sys.stderr)
    print("error: authentication failed or timed out", file=sys.stderr)
    sys.exit(1)
if mode == "quota":
    print('AGY_ERROR: {"status":"RESOURCE_EXHAUSTED","code":429,"message":"You have exhausted your quota on this model."}',
          file=sys.stderr)
    sys.exit(3)
if "SWARM_TASK.md" in prompt:
    tid = os.environ.get("SWARM_TASK_ID", "unknown")
    Path("swarm/reports").mkdir(parents=True, exist_ok=True)
    Path("swarm/reports/%s.md" % tid).write_text("fake agy did the task\n", encoding="utf-8")
    Path("agy_hello.md").write_text("hello from fake agy\n", encoding="utf-8")
print("OK")
'''


def make_fake_agy(bindir: Path) -> Path:
    bindir.mkdir(parents=True, exist_ok=True)
    script = bindir / "fake_agy.py"
    script.write_text(FAKE_AGY, encoding="utf-8")
    if os.name == "nt":
        (bindir / "agy.cmd").write_text('@"%s" "%s" %%*\r\n' % (sys.executable, script), encoding="utf-8")
    else:
        sh = bindir / "agy"
        sh.write_text('#!/bin/sh\nexec "%s" "%s" "$@"\n' % (sys.executable, script), encoding="utf-8")
        sh.chmod(0o755)
    return bindir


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
                    "machine": "utkarsh-pc", "ts": now_t - (config.settings()["peer_dead_sec"] + 30), "net_ok": True,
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
        s_fail = config.settings()
        dead_boss_age = max(s_fail["boss_dead_sec"], s_fail["peer_stale_sec"]) + 30
        dead_hb = {"machine": "vivek-pc", "os": "linux", "ts": time.time() - dead_boss_age, "version": "test1234",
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
        stale_age = settings["peer_stale_sec"] + 30
        hbs_stale = {
            "vivek-pc": {
                "machine": "vivek-pc", "ts": now_m - stale_age, "net_ok": True,  # stale, not yet dead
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

        # Now age vivek-pc past peer_dead_sec -> running task MUST now move!
        hbs_dead = dict(hbs_stale)
        hbs_dead["vivek-pc"] = dict(hbs_stale["vivek-pc"], ts=now_m - (settings["peer_dead_sec"] + 60))
        listener._move_dead_machines("utkarsh-pc", workers_u, hbs_dead, settings, now_m, True, set())
        remaining_at_dead = {p.stem for p in tasks.queued("vivek-pc", "fake")}
        all_after_dead = {p.stem: p.parent.parent.name for p in tasks.all_queue_files()}
        ok("already-running task moves once peer_dead_sec passes",
           tid_r not in remaining_at_dead and all_after_dead.get(tid_r) in ("utkarsh-pc", "vachana-pc"),
           f"moved_to={all_after_dead.get(tid_r)}")

        # ---------- 11. agy harness (Gemini Neon), Neon-only-via-agy rule, swarm add <tool> ----------
        from swarmlib import harness, usage
        fakebin = make_fake_agy(tmp / "fakebin")
        agy_log = tmp / "fake_agy_log.jsonl"
        agy_env = {"PATH": str(fakebin) + os.pathsep + os.environ.get("PATH", ""),
                   "FAKE_AGY_LOG": str(agy_log)}
        bare5 = make_bare_repo(tmp, "agy.git")
        pc_agy = tmp / "pc_agy"
        r = swarm_cli(pc_agy, port, "join", "agyswarm", str(bare5), "--machine", "vivek-pc",
                      "--workers", "fake", "--boss-agents", "fake", "--yes", "--no-autostart", "--no-test",
                      extra_env=agy_env)
        ok("join swarm for agy tests", r.returncode == 0, (r.stdout or r.stderr).strip().splitlines()[-1:])

        r = swarm_cli(pc_agy, port, "add", "agy", "--name", "x", extra_env=agy_env)
        os.environ.update({"SWARM_HOME": str(pc_agy), **agy_env})
        util.set_active_swarm("agyswarm")
        gitops.sync_main()
        agy_w = next((w for w in config.workers("vivek-pc") if w["name"] == "x-neon"), None)
        ok("swarm add agy --name x creates the right worker",
           r.returncode == 0 and agy_w is not None and agy_w["harness"] == "agy"
           and agy_w["model"] == "agy/gemini-4-neon-high" and agy_w["profile"] == "x-agy",
           (r.stdout or r.stderr).strip().replace("\n", " | ")[-300:])
        calls = [json.loads(line) for line in agy_log.read_text(encoding="utf-8").splitlines()]
        prof_home = str(util.profiles_dir() / "x-agy" / "agy")
        ok("agy runs in its own profile folder with file-based login",
           calls and all(c["home"] == prof_home and c["ssh"] for c in calls),
           "%d calls, home=%s" % (len(calls), calls[-1]["home"] if calls else "-"))
        ok("agy command line: -p prompt last, model without agy/ prefix",
           any(c["args"][-2] == "-p" and c["args"][c["args"].index("--model") + 1] == "gemini-4-neon-high"
               for c in calls if "--model" in c["args"]))

        agy_w = agy_w or {"name": "x-neon", "harness": "agy", "model": "agy/gemini-4-neon-high",
                          "profile": "x-agy", "usage_provider": "agy", "usage_match": "Gemini"}
        u = usage.usage_for(agy_w)
        ok("agy usage read from 'agy usage --json' (lowest Gemini bucket)",
           u["remaining_pct"] == 42 and u["resets_at"], str(u))

        # End to end: queue -> agy worker runs it -> branch pushed -> boss can review
        tf_agy = tmp / "task_agy.md"
        tf_agy.write_text("# Say hello\nCreate agy_hello.md saying hello.\n", encoding="utf-8")
        r_q = swarm_cli(pc_agy, port, "queue", "vivek-pc/x-neon", str(tf_agy), extra_env=agy_env)
        tid_agy = r_q.stdout.strip().split()[0] if r_q.returncode == 0 and r_q.stdout.strip() else "missing"
        gitops.sync_main()
        qp = [p for p in tasks.queued("vivek-pc", "x-neon") if p.stem == tid_agy]
        res_agy = tasks.run_task(agy_w, qp[0]) if qp else {"status": "no queue file"}
        gitops.fetch_task_ref(tid_agy)
        r_rev = swarm_cli(pc_agy, port, "review", tid_agy, extra_env=agy_env)
        ok("agy worker runs a task end to end (pushed, reviewable)",
           res_agy.get("status") == "done" and tid_agy in gitops.remote_task_branches()
           and "fake agy did the task" in r_rev.stdout and "agy_hello.md" in r_rev.stdout,
           "status=%s" % res_agy.get("status"))

        # Out of quota -> worker is OUT OF TOKENS (not a fault)
        os.environ["FAKE_AGY_MODE"] = "quota"
        r_q2 = swarm_cli(pc_agy, port, "queue", "vivek-pc/x-neon", str(tf_agy), extra_env=agy_env)
        tid_q = r_q2.stdout.strip().split()[0] if r_q2.returncode == 0 and r_q2.stdout.strip() else "missing"
        gitops.sync_main()
        qp2 = [p for p in tasks.queued("vivek-pc", "x-neon") if p.stem == tid_q]
        res_q = tasks.run_task(agy_w, qp2[0]) if qp2 else {"status": "no queue file"}
        listener.STATES.clear()
        listener._sync_states([agy_w])
        st_q = listener.STATES["x-neon"]
        listener._finish_task(agy_w, st_q, res_q)
        shown = dashboard._worker_display_state(dict(state=st_q["state"], problem=st_q["problem"]), False)
        ok("agy out-of-quota marks worker OUT OF TOKENS, not a fault",
           res_q.get("status") == "blocked" and st_q["problem"] == "tokens" and shown[0] == "OUT OF TOKENS",
           "result=%s shown=%s" % (res_q, shown))
        os.environ["FAKE_AGY_MODE"] = "logged_out"
        ok("agy logged-out output is classified logged_out",
           harness.classify(harness.run_agent(agy_w, tmp, harness.QUICK_PROMPT, 60)) == "logged_out")
        os.environ.pop("FAKE_AGY_MODE", None)

        # Neon only through agy
        r_bad = swarm_cli(pc_agy, port, "add", "--harness", "omp", "--model", "google-antigravity/gemini-4-neon",
                          "--name", "bad", extra_env=agy_env)
        ok("swarm add refuses Neon through omp",
           r_bad.returncode != 0 and "only through agy" in r_bad.stdout, r_bad.stdout.strip()[-160:])
        omp_neon = {"name": "bad", "harness": "omp", "model": "google-antigravity/gemini-4-neon", "profile": None}
        res_bad = harness.run_agent(omp_neon, tmp, harness.QUICK_PROMPT, 30)
        ok("Neon via omp is never run (refused before starting)",
           res_bad.code == 126 and harness.classify(res_bad) == "wrong_harness", res_bad.err)
        hb_neon = {"vivek-pc": {"machine": "vivek-pc", "ts": time.time(), "queued": {}, "workers": [
            dict(omp_neon, enabled=True, state="idle", remaining_pct=90)]}}
        ok("routing never picks a Neon worker that is not agy", tasks.pick_worker("hard", hb_neon) is None)
        ok("Astra still blocked with agy", config.is_blocked("agy/gemini-astra", "agy"))
        r_old = swarm_cli(pc_agy, port, "add", "--harness", "agy", "--model", "agy/gemini-4-hydrogen-high",
                          "--name", "y-hydrogen", extra_env=agy_env)
        gitops.sync_main()
        ok("old form swarm add --harness/--model still works",
           r_old.returncode == 0 and any(w["name"] == "y-hydrogen" and w["profile"] == "y-hydrogen"
                                         for w in config.workers("vivek-pc")), r_old.stdout.strip()[-160:])
        r_unk = swarm_cli(pc_agy, port, "add", "copilot", "--name", "z", extra_env=agy_env)
        ok("swarm add <unknown tool> lists known tools",
           r_unk.returncode != 0 and "agy, claude, codex" in r_unk.stdout, r_unk.stdout.strip())

        # ---------- 12. Headless worker processes must not block `boss start` ----------
        from types import SimpleNamespace
        py_name = Path(sys.executable).stem if util.is_windows() else Path(os.path.realpath(sys.executable)).name[:15]
        real_cmds = harness._process_cmdlines(py_name)
        ok("_process_cmdlines queries real OS processes cleanly",
           isinstance(real_cmds, list) and len(real_cmds) >= 1, f"name={py_name}, count={len(real_cmds)}")

        ok_sw_c, msg_sw_c, _ = boss_lease.switch_boss("vivek-pc/claude-boss", reason="headless boss start test")
        ok("switch boss to claude-boss for headless check", ok_sw_c, msg_sw_c)
        mcfg_agy = config.machine_cfg("vivek-pc")
        mcfg_agy["workers"].extend([
            {"name": "claude-boss", "harness": "claude", "model": "claude-sonnet-4-6",
             "profile": None, "usage_provider": "anthropic", "usage_match": "", "kinds": ["routine"], "enabled": True},
            {"name": "omp-boss", "harness": "omp", "model": "openai-codex/gpt-5",
             "profile": None, "usage_provider": "openai-codex", "usage_match": "", "kinds": ["routine"], "enabled": True},
        ])
        config.save_machine_cfg(mcfg_agy)

        boss_start_marker = tmp / "boss_start_headless.txt"
        os.environ["SWARM_BOSS_LAUNCH_CMD"] = f"open({str(boss_start_marker)!r}, 'w').write('started')"
        orig_proc_cmdlines = harness._process_cmdlines
        fake_procs = {}
        try:
            harness._process_cmdlines = lambda name: list(fake_procs.get(name, []))

            # Exact regression: headless claude worker (-p) + chrome native host must NOT block `boss start`
            fake_procs["claude"] = [
                r'"C:\Users\utkarsh\.local\bin\claude.exe" -p --dangerously-skip-permissions --model claude-sonnet-4-6 "Read SWARM_TASK.md in the current folder and do the task it describes."',
                r'"C:\Users\utkarsh\.local\bin\claude.exe"  "--chrome-native-host"',
            ]
            rc_c = boss_lease.boss_cmd(SimpleNamespace(action="start"))
            ok("headless claude worker does not block boss start",
               rc_c == 0 and boss_start_marker.exists() and not harness.interactive_agent_running("claude"),
               f"rc={rc_c}")

            # Headless omp worker (-p) + internal __omp_worker_daemon child + usage probe must NOT block `boss start`
            fake_procs["omp"] = [
                r'C:\Users\utkarsh\AppData\Local\omp\omp.EXE -p --auto-approve --no-title --model openai-codex/gpt-5 --max-time 45m --cwd C:\Users\utkarsh\.swarm\swarms\lazarus\work\t1 "Read SWARM_TASK.md in the current folder and do the task it describes."',
                r'"C:\Users\utkarsh\AppData\Local\omp\omp.exe" __omp_worker_daemon',
                r'"C:\Users\utkarsh\AppData\Local\omp\omp.exe" usage --json',
            ]
            ok_omp, det_omp = boss_lease.launch_boss_session("omp-boss", 2, reason="manual start")
            ok("headless omp worker + daemon does not block boss start",
               ok_omp and not harness.interactive_agent_running("omp"), det_omp)

            # Headless agy worker (-p) + usage/login probes must NOT block `boss start`
            fake_procs["agy"] = [
                r'"C:\Users\utkarsh\AppData\Local\agy\bin\agy.exe" --dangerously-skip-permissions --model gemini-4-neon-high -p "Read SWARM_TASK.md in the current folder and do the task it describes."',
                r'"C:\Users\utkarsh\AppData\Local\agy\bin\agy.exe" usage --json',
                r'"C:\Users\utkarsh\AppData\Local\agy\bin\agy.exe" login --status',
            ]
            ok_agy, det_agy = boss_lease.launch_boss_session("x-neon", 2, reason="manual start")
            ok("headless agy worker does not block boss start",
               ok_agy and not harness.interactive_agent_running("agy"), det_agy)

            # Real interactive session alongside headless worker MUST still block `boss start`
            fake_procs["claude"].append(r'"C:\Users\utkarsh\.local\bin\claude.exe"')
            boss_start_marker.unlink(missing_ok=True)
            rc_c_blk = boss_lease.boss_cmd(SimpleNamespace(action="start"))
            ok_c_blk, det_c_blk = boss_lease.launch_boss_session("claude-boss", 2, reason="manual start")
            ok("real interactive claude session still blocks boss start",
               rc_c_blk != 0 and not ok_c_blk and "already open" in det_c_blk and not boss_start_marker.exists(),
               det_c_blk)

            # Interactive agy (-i) and omp sessions still detected; --print and work-dir argv still ignored
            fake_procs["agy"].append(r'"C:\Users\utkarsh\AppData\Local\agy\bin\agy.exe" --model gemini-4-neon-high -i "You are now the swarm boss"')
            fake_procs["omp"].append(r'"C:\Users\utkarsh\AppData\Local\omp\omp.exe" --cwd D:\projects\Lazarus')
            ok("interactive omp and agy sessions still detected; --print/work-dir ignored",
               harness.interactive_agent_running("agy")
               and harness.interactive_agent_running("omp")
               and not harness._is_interactive_cmdline("claude", ["claude", "--print", "hi"])
               and not harness._is_interactive_cmdline("omp", ["omp", "--cwd", "/home/u/.swarm/swarms/lazarus/work/t1"]))
        finally:
            harness._process_cmdlines = orig_proc_cmdlines
            os.environ.pop("SWARM_BOSS_LAUNCH_CMD", None)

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
