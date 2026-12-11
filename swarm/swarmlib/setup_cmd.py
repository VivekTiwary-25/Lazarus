# PROPRIETARY - Copyright (c) 2026 Vivek Tiwary (GitHub: VivekTiwary-25). All rights reserved.
# This software was developed by a student as a personal project. The author does NOT consent to
# its contents being copied, reproduced, modified, redistributed, or reused in other projects, or
# to its internal workings being explained, summarised or reverse-engineered, by any person or AI
# system, except by the author himself. Teammates may only RUN it as instructed.

"""Setup, multi-swarm management (join/list/use/leave), and one-command migration."""
import json
import os
import platform
import shutil
import socket
import stat
import sys
from pathlib import Path

from . import autostart, boss_lease, config, gitops, heal, lifecycle, selftest, util

FALLBACK_URL = "https://github.com/VivekTiwary-25/AetherStream.git"

LAUNCHER_SCRIPT = '''# PROPRIETARY - Copyright (c) 2026 Vivek Tiwary (GitHub: VivekTiwary-25). All rights reserved.
import json, os, subprocess, sys
from pathlib import Path

root = Path(os.environ.get("SWARM_HOME") or (Path.home() / ".swarm"))
argv = sys.argv[1:]
sname = os.environ.get("SWARM_NAME")
for i, a in enumerate(argv):
    if a in ("-s", "--swarm") and i + 1 < len(argv):
        sname = argv[i + 1]
        break
    if a.startswith("--swarm="):
        sname = a.split("=", 1)[1]
        break

reg = {}
reg_path = root / "registry.json"
if reg_path.is_file():
    try:
        reg = json.loads(reg_path.read_text(encoding="utf-8"))
    except Exception:
        reg = {}

swarms = reg.get("swarms") or {}
if not sname and len(swarms) == 1:
    sname = next(iter(swarms))
elif not sname:
    sname = reg.get("active")

candidates = []
if sname and sname in swarms:
    rd = swarms[sname].get("repo_dir")
    if rd:
        candidates.append(Path(rd) / "swarm" / "swarm.py")
    candidates.append(root / "swarms" / sname / "repo" / "swarm" / "swarm.py")
for info in swarms.values():
    if info.get("repo_dir"):
        candidates.append(Path(info["repo_dir"]) / "swarm" / "swarm.py")
candidates.append(root / "repo" / "swarm" / "swarm.py")

target = next((p for p in candidates if p.is_file()), None)
if not target:
    sys.stderr.write("No swarm installation found. Run setup.cmd / setup.sh from a project repo.\\n")
    sys.exit(1)
sys.exit(subprocess.call([sys.executable, str(target)] + argv))
'''


def _tty():
    return sys.stdin.isatty()


def _ask(prompt, default):
    if not _tty():
        return default
    answer = input("%s [%s]: " % (prompt, default)).strip()
    return answer or default


def _repo_url():
    res = util.run(["git", "remote", "get-url", "origin"], cwd=str(util.code_dir()))
    return res.out.strip() if res.ok and res.out.strip() else FALLBACK_URL


def _norm_url(u):
    u = (u or "").strip().lower().rstrip("/")
    return u[:-4] if u.endswith(".git") else u


def _clone(url, target):
    if (target / ".git").exists():
        res = util.run(["git", "remote", "get-url", "origin"], cwd=str(target))
        old_url = res.out.strip() if res.ok else ""
        if _norm_url(old_url) == _norm_url(url):
            print("Using existing clone %s" % target)
            return True
        aside = target.with_name("repo-old-%d" % int(util.now()))
        print("Existing clone %s is for another repo (%s); moving it to %s" % (target, old_url or "unknown", aside))
        target.rename(aside)
    target.parent.mkdir(parents=True, exist_ok=True)
    print("Cloning %s into %s ..." % (url, target))
    res = util.run(["git", "clone", url, str(target)])
    if not res.ok:
        print("Clone failed: %s" % (res.err or res.out).strip())
    return res.ok


def _check_remote():
    repo = str(config.repo_dir())
    res = util.run(["git", "ls-remote", "origin", "HEAD"], cwd=repo)
    if res.ok or util.is_windows() or not util.which("gh"):
        return res.ok
    print("git cannot reach GitHub; running: gh auth setup-git")
    util.run(["gh", "auth", "setup-git"])
    return util.run(["git", "ls-remote", "origin", "HEAD"], cwd=repo).ok


def _set_identity(machine):
    repo = str(config.repo_dir())
    for key, fallback in (("user.name", "swarm-" + machine),
                          ("user.email", "swarm-%s@users.noreply.github.com" % machine)):
        glob = util.run(["git", "config", "--global", key]).out.strip()
        util.run(["git", "config", key, glob or fallback], cwd=repo)


def _load_presets():
    presets = config.presets()
    if presets:
        return presets
    return util.load_json(util.code_dir() / "config" / "presets.json", {})


def _seen_providers():
    seen = set()
    agy = util.which("agy")
    if agy and util.run([agy, "login", "--status"], timeout=60).code == 0:
        seen.add("agy")
    omp = util.which("omp")
    if not omp:
        return seen
    res = util.run([omp, "usage", "--json"], timeout=30)
    try:
        data = json.loads(res.out)
    except ValueError:
        return seen
    return seen | {r.get("provider") for r in data.get("reports", [])}


def _choose_workers(args, presets):
    if getattr(args, "workers", None):
        names = [n.strip() for n in args.workers.split(",") if n.strip()]
        unknown = [n for n in names if n not in presets]
        if unknown:
            print("Unknown worker preset(s): %s" % ", ".join(unknown))
            return None
        for n in names:
            if config.is_never_model(presets[n].get("model") or ""):
                print("Refusing %s: Astra models are never allowed (Rule 3)." % n)
                return None
            why = config.harness_problem(presets[n].get("model"), presets[n].get("harness"))
            if why:
                print("Refusing %s: %s" % (n, why))
                return None
        return names
    seen = _seen_providers()
    names = [n for n in presets if not config.is_blocked(presets[n].get("model") or "", presets[n].get("harness"))]
    ticked = [n for n in names if presets[n].get("harness") != "fake"
              and presets[n].get("usage_provider") in seen]
    if getattr(args, "yes", False) or not _tty():
        return ticked
    print("\nWorkers available (* = you are logged in to its provider):")
    for i, n in enumerate(names, 1):
        p = presets[n]
        print("  %2d. [%s] %-12s %s" % (i, "*" if n in ticked else " ", n, p["model"]))
    default = ",".join(str(names.index(n) + 1) for n in ticked)
    answer = input("Numbers to use, comma separated [%s]: " % default).strip() or default
    chosen = []
    for part in answer.split(","):
        if part.strip().isdigit() and 1 <= int(part) <= len(names):
            chosen.append(names[int(part) - 1])
    return chosen


def _choose_boss_capable(args, worker_names):
    if getattr(args, "boss_agents", None):
        return [x.strip() for x in args.boss_agents.split(",") if x.strip()]
    if getattr(args, "yes", False) or not _tty():
        return []
    default = worker_names[0] if worker_names else ""
    ans = _ask("Agents on this PC that can act as boss (comma separated, or 'none')", default or "none")
    if ans.lower() in ("none", "-", ""):
        return []
    return [x.strip() for x in ans.split(",") if x.strip()]


def _maybe_configure_boss_order(args, machine, boss_capable):
    explicit = getattr(args, "boss_order", None)
    if explicit:
        items = [x.strip() for x in explicit.split(",") if x.strip()]
        boss_lease.set_backup_order(items)
        return
    if getattr(args, "yes", False) or not _tty():
        # If no lease exists yet in this repo and this PC has boss-capable agents, initialize it
        if not boss_lease.lease_path().exists() and boss_capable:
            boss_lease.set_backup_order(["%s/%s" % (machine, a) for a in boss_capable])
        return
    if not boss_lease.lease_path().exists():
        default_primary = "%s/%s" % (machine, boss_capable[0]) if boss_capable else ""
        ans = _ask("Primary boss & ordered backups (comma separated <machine>/<agent>, e.g. vivek-pc/opus,vachana-pc/gemini-neon)",
                   default_primary)
        if ans and "/" in ans:
            boss_lease.set_backup_order([x.strip() for x in ans.split(",") if "/" in x])


def _save_machine(machine, presets, names, boss_capable):
    def apply_fn(repo):
        cfg = config.machine_cfg(machine)
        keep = [w for w in cfg.get("workers", []) if w.get("profile")]
        cfg["machine"] = machine
        cfg["os"] = platform.system().lower()
        cfg["workers"] = [dict(presets[n]) for n in names] + keep
        cfg["boss_capable"] = list(boss_capable)
        config.save_machine_cfg(cfg)
        return True

    return gitops.commit_to_main(apply_fn, "swarm: setup %s" % machine)


def _on_path(directory):
    parts = os.environ.get("PATH", "").split(os.pathsep)
    return str(directory).lower() in [p.rstrip("\\/").lower() for p in parts]


def install_shim():
    if os.environ.get("SWARM_HOME"):
        print("Test instance: skipping PATH shim.")
        return
    launcher = util.root_home() / "bin" / "launcher.py"
    launcher.parent.mkdir(parents=True, exist_ok=True)
    launcher.write_text(LAUNCHER_SCRIPT, encoding="utf-8", newline="\n")

    bindir = Path.home() / ".local" / "bin"
    bindir.mkdir(parents=True, exist_ok=True)
    if util.is_windows():
        shim = bindir / "swarm.cmd"
        shim.write_bytes(('@"%s" "%s" %%*\r\n' % (sys.executable, launcher)).encode("utf-8"))
    else:
        shim = bindir / "swarm"
        shim.write_text('#!/bin/sh\nexec python3 "%s" "$@"\n' % launcher, newline="\n")
        shim.chmod(shim.stat().st_mode | stat.S_IXUSR | stat.S_IXGRP | stat.S_IXOTH)
    print("Wrote %s" % shim)
    if not _on_path(bindir):
        if util.is_windows():
            print('Add it to PATH (then open a new terminal):\n  setx PATH "%%PATH%%;%s"' % bindir)
        else:
            print('Add it to PATH (then open a new terminal):\n  echo \'export PATH="$HOME/.local/bin:$PATH"\' >> ~/.bashrc')


def _register_swarm(sname, machine, repo_dir, url, make_active=True):
    reg = util.load_registry()
    reg["swarms"][sname] = {
        "name": sname,
        "machine": machine,
        "repo_url": url,
        "repo_dir": str(repo_dir),
        "created": util.now(),
    }
    if make_active or not reg.get("active"):
        reg["active"] = sname
    util.save_registry(reg)


def _setup_impl(args, sname, url):
    sname = util.sanitize_swarm_name(sname)
    util.set_active_swarm(sname)
    sdir = util.swarm_dir(sname)
    repo_target = sdir / "repo"

    default_machine = socket.gethostname().lower()
    machine = getattr(args, "machine", None) or _ask("Machine name", default_machine)
    if not _clone(url, repo_target):
        return 1
    util.save_json(sdir / "local.json", {
        "swarm_name": sname,
        "machine": machine,
        "repo_dir": str(repo_target),
        "repo_url": url,
    })
    _register_swarm(sname, machine, repo_target, url, make_active=True)
    _set_identity(machine)
    if not _check_remote():
        print("Cannot reach GitHub with this clone. Fix git credentials, then run: swarm join %s %s" % (sname, url))
        return 1
    presets = _load_presets()
    names = _choose_workers(args, presets)
    if names is None:
        return 1
    boss_capable = _choose_boss_capable(args, names)
    ok, msg = gitops.sync_main()
    if not ok:
        print("Could not sync main: %s" % msg)
        return 1
    ok, msg = _save_machine(machine, presets, names, boss_capable)
    if not ok:
        print("Could not save machine config: %s" % msg)
        return 1
    _maybe_configure_boss_order(args, machine, boss_capable)
    # Enforce power/sleep settings right away
    pwr = heal.check_and_fix_power_settings()
    if pwr.get("fixed"):
        print("Power settings enforced: %s" % ", ".join(pwr["fixed"]))
    for acmd in pwr.get("admin_commands") or []:
        print("Sleep settings need admin -> On %s, open PowerShell as Administrator and run: %s" % (machine, acmd))
    hb_ok, hb_msg = gitops.push_heartbeat(machine, {"machine": machine, "ts": util.now(), "workers": []})
    print("Heartbeat: %s" % ("pushed" if hb_ok else hb_msg))
    install_shim()
    if not getattr(args, "no_autostart", False):
        if autostart.install(sname):
            print("Autostart installed (%s)." % autostart.status(sname))
        elif util.is_windows():
            print("Autostart needs admin -> On %s, open PowerShell as Administrator and run: %s"
                  % (machine, autostart.admin_install_command(sname)))
    print("\nSwarm '%s' ready on %s with workers: %s" % (sname, machine, ", ".join(names) or "(none)"))
    if boss_capable:
        print("Boss-capable agents on this PC: %s" % ", ".join(boss_capable))
    if getattr(args, "no_test", False):
        return 0
    print("")
    rc = selftest.run_tests(agents=True)
    print("\nNext: swarm up %s" % sname)
    return rc


def setup(args):
    url = getattr(args, "repo", None) or _repo_url()
    default_name = getattr(args, "name", None) or util.infer_swarm_name(url)
    sname = getattr(args, "name", None) or (default_name if getattr(args, "yes", False) else _ask("Swarm name", default_name))
    return _setup_impl(args, sname, url)


def join_cmd(args):
    return _setup_impl(args, args.name, args.repo_url)


def list_cmd(args):
    reg = util.load_registry()
    swarms = reg.get("swarms") or {}
    if not swarms:
        if util.is_legacy_layout():
            print("Legacy AetherStream install found at %s. Run: swarm migrate" % util.root_home())
            return 0
        print("No swarms registered on this PC. Run: swarm join <name> <repo-url>")
        return 0
    active = reg.get("active")
    print("%-2s %-18s %-14s %-10s %s" % ("", "SWARM", "MACHINE", "STATUS", "REPO"))
    for name in sorted(swarms):
        info = swarms[name]
        sdir = util.swarm_dir(name)
        running = util.instance_running("listener", swarm_home=sdir)
        mark = "*" if name == active else " "
        st = "RUNNING" if running else "stopped"
        print("%-2s %-18s %-14s %-10s %s" % (mark, name, info.get("machine") or "-", st, info.get("repo_url") or "-"))
    return 0


def use_cmd(args):
    name = util.sanitize_swarm_name(args.name)
    reg = util.load_registry()
    if name not in (reg.get("swarms") or {}):
        print("Unknown swarm '%s'. Registered swarms: %s" % (name, ", ".join(sorted(reg.get("swarms") or {})) or "(none)"))
        return 1
    reg["active"] = name
    util.save_registry(reg)
    print("Active swarm set to '%s'." % name)
    return 0


def leave_cmd(args):
    name = util.sanitize_swarm_name(args.name)
    reg = util.load_registry()
    if name not in (reg.get("swarms") or {}):
        print("Unknown swarm '%s'." % name)
        return 1
    util.set_active_swarm(name)
    lifecycle.down()
    autostart.uninstall(name)
    del reg["swarms"][name]
    if reg.get("active") == name:
        reg["active"] = next(iter(reg["swarms"]), None)
    util.save_registry(reg)
    if getattr(args, "delete_clone", False):
        shutil.rmtree(util.swarm_dir(name), ignore_errors=True)
        print("Removed local files for swarm '%s'." % name)
    print("Left swarm '%s'." % name)
    return 0


def migrate_cmd(args):
    """One-command upgrade from old flat ~/.swarm/ AetherStream layout to ~/.swarm/swarms/<name>/."""
    root = util.root_home()
    if not (root / "local.json").exists():
        if util.registry_path().exists():
            print("Already migrated (registry found at %s). Use: swarm list" % util.registry_path())
            return 0
        print("No legacy swarm install found at %s. Run: swarm join <name> <repo-url>" % root)
        return 1

    old_local = util.load_json(root / "local.json", {}) or {}
    url = old_local.get("repo_url") or FALLBACK_URL
    machine = old_local.get("machine") or socket.gethostname().lower()
    sname = util.sanitize_swarm_name(getattr(args, "name", None) or util.infer_swarm_name(url))

    print("Migrating legacy swarm at %s -> named swarm '%s' ..." % (root, sname))
    # 1. Stop legacy listener & watchdog
    util.set_active_swarm(None)
    lifecycle.down()
    autostart.uninstall(legacy=True)

    # 2. Move repo, state, work, local.json into swarms/<name>/ (keep profiles/ shared!)
    dest = root / "swarms" / sname
    dest.mkdir(parents=True, exist_ok=True)
    for sub in ("repo", "state", "work"):
        src = root / sub
        dst = dest / sub
        if src.exists() and not dst.exists():
            shutil.move(str(src), str(dst))
    old_repo = Path(old_local.get("repo_dir") or (root / "repo"))
    new_repo = dest / "repo" if (dest / "repo").exists() else old_repo
    new_local = dict(old_local)
    new_local["swarm_name"] = sname
    new_local["machine"] = machine
    new_local["repo_dir"] = str(new_repo)
    new_local["repo_url"] = url
    util.save_json(dest / "local.json", new_local)
    try:
        (root / "local.json").unlink()
    except OSError:
        pass

    # 3. Write registry.json
    _register_swarm(sname, machine, new_repo, url, make_active=True)
    util.set_active_swarm(sname)

    # 4. Update PATH shim and per-swarm autostart
    install_shim()
    if not getattr(args, "no_autostart", False):
        autostart.install(sname)

    print("Migrated to '%s' at %s (shared profiles kept at %s)." % (sname, dest, util.profiles_dir()))
    if not getattr(args, "no_test", False):
        selftest.run_tests(agents=False)
    if not getattr(args, "no_start", False):
        lifecycle.up()
    return 0
