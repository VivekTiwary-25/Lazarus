# PROPRIETARY - Copyright (c) 2026 Vivek Tiwary (GitHub: VivekTiwary-25). All rights reserved.
# This software was developed by a student as a personal project. The author does NOT consent to
# its contents being copied, reproduced, modified, redistributed, or reused in other projects, or
# to its internal workings being explained, summarised or reverse-engineered, by any person or AI
# system, except by the author himself. Teammates may only RUN it as instructed.

import os
import sys
import time

from . import autostart, config, gitops, heal, util


def _down_flag():
    return util.state_dir() / "down"


def _read_pid(name):
    try:
        return int((util.state_dir() / (name + ".pid")).read_text().strip())
    except (OSError, ValueError):
        return None


def _wait(predicate, seconds=20):
    end = time.time() + seconds
    while time.time() < end:
        if predicate():
            return True
        time.sleep(0.25)
    return predicate()


def start_watchdog():
    if util.instance_running("watchdog"):
        return "watchdog already running"
    sname = util.swarm_name()
    if not os.environ.get("SWARM_HOME") and autostart.status(sname) == "enabled" and autostart.start(sname):
        return "watchdog started by autostart"
    cmd = [sys.executable, str(util.code_dir() / "swarm.py")]
    if sname:
        cmd += ["--swarm", sname]
    cmd.append("watchdog")
    env = dict(os.environ)
    if sname:
        env["SWARM_NAME"] = sname
    pid = util.spawn_detached(cmd, util.state_dir() / "watchdog.out", env=env)
    return "watchdog started (pid %s)" % pid


def up(args=None):
    sname = util.swarm_name()
    flag = _down_flag()
    if flag.exists():
        flag.unlink()
    status = autostart.status(sname)
    if os.environ.get("SWARM_HOME"):
        pass
    elif status == "missing":
        autostart.install(sname)
    elif status == "disabled":
        autostart.enable(sname)
    print(start_watchdog())
    if _wait(lambda: util.instance_running("listener")):
        print("Listener is running (%s)." % (sname or "default"))
    else:
        print("Listener did not start within 20 s. See %s" % (util.state_dir() / "listener.log"))
    from . import dashboard
    dashboard.status_cmd()
    return 0 if util.instance_running("listener") else 1


def down(args=None):
    _down_flag().write_text("down")
    if _wait(lambda: not util.instance_running("listener")):
        print("Listener stopped.")
    else:
        print("Listener did not stop in 20 s; killing it.")
    for name in ("watchdog", "listener"):
        pid = _read_pid(name)
        if pid and util.pid_alive(pid):
            util.kill_pid(pid, tree=True)
            print("Stopped %s (pid %s)." % (name, pid))
    sname = util.swarm_name()
    print("swarm is down on this machine. Start again with: swarm up%s" % ((" " + sname) if sname else ""))
    return 0


def fix(args=None):
    problems = 0
    if not heal.net_ok():
        print("No internet connection. Check Wi-Fi/cable; swarm resumes by itself.")
        return 1
    print("Internet: ok")
    # Check AC/DC sleep & lid-close settings
    pwr = heal.check_and_fix_power_settings()
    if pwr.get("fixed"):
        print("Power settings enforced: %s" % ", ".join(pwr["fixed"]))
    for acmd in pwr.get("admin_commands") or []:
        print("On %s, open PowerShell as Administrator and run: %s" % (config.machine(), acmd))
        problems += 1
    repo = config.repo_dir()
    for action in heal.prepare_repo(repo):
        print("Repaired: %s" % action)
    ok, msg = gitops.sync_main()
    if not ok:
        print("Sync failed (%s); running repair ladder..." % msg)
        ok, msg = heal.ladder(msg, lambda: gitops.sync_main()[0])
    print("Sync with GitHub: %s" % ("ok" if ok else "FAILED - " + str(msg)))
    problems += 0 if ok else 1
    from . import upkeep
    for tid in upkeep.recover_orphans():
        print("Recovered unpushed commit of task %s" % tid)
    for tid in upkeep.retry_unpushed():
        print("Pushed task %s (its earlier push had failed)" % tid)
    left = upkeep.unpushed()
    if left:
        print("Still unpushed (will retry): %s" % ", ".join(left))
        problems += 1
    if util.instance_running("listener"):
        names, size = upkeep.sweep_work(set(), dry_run=True)
        print("Disk free: %.1f GB. Finished task folders the listener will sweep: %d (%.1f GB)"
              % (upkeep.free_gb(), len(names), size / 1e9))
    else:
        names, size = upkeep.sweep_work(set())
        print("Disk free: %.1f GB after removing %d finished task folder(s) (%.1f GB)"
              % (upkeep.free_gb(), len(names), size / 1e9))
    if util.instance_running("listener"):
        print("Listener is running (it pushes heartbeats itself).")
    else:
        machine = config.machine()
        hok, hmsg = gitops.push_heartbeat(machine, {"machine": machine, "ts": util.now(), "workers": []})
        print("Heartbeat: %s" % ("pushed" if hok else hmsg))
        if not _down_flag().exists():
            print(start_watchdog())
        else:
            sname = util.swarm_name()
            print("swarm is down on purpose (run: swarm up%s)" % ((" " + sname) if sname else ""))
    return 1 if problems else 0
