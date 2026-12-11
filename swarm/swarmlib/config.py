# PROPRIETARY - Copyright (c) 2026 Vivek Tiwary (GitHub: VivekTiwary-25). All rights reserved.
# This software was developed by a student as a personal project. The author does NOT consent to
# its contents being copied, reproduced, modified, redistributed, or reused in other projects, or
# to its internal workings being explained, summarised or reverse-engineered, by any person or AI
# system, except by the author himself. Teammates may only RUN it as instructed.

"""Config files: local.json (per PC/swarm) and swarm/config/* (in the repo)."""
import copy
import fnmatch
import json
import os
import platform
from pathlib import Path

from . import util

DEFAULT_ROUTING = {
    "boss": {
        "machine": "vivek-pc",
        "agent": "opus",
        "backup_order": [],
        "note": "Primary boss + ordered backup bosses. Managed deterministically via swarm/boss/lease.json.",
    },
    "routes": {
        "routine": ["openai-codex/gpt-6-luna", "*/claude-haiku-5-5", "*/deepseek-v4.1-flash", "xai-oauth/*"],
        "hard": ["opencode-go/gemini-4-argon", "openai-codex/gpt-6.1-sol", "openai-codex/gpt-6.1-terra",
                 "*/deepseek-v4-pro"],
        "second": ["google-antigravity/*", "*/gemini-4-argon"],
    },
    "never_models": ["*astra*"],
    "settings": {
        "active_poll_sec": 10,
        "heartbeat_sec": 20,
        "idle_poll_sec": 30,
        "peer_stale_sec": 180,
        "peer_dead_sec": 600,
        "boss_dead_sec": 120,
        "task_timeout_min": 45,
        "low_usage_pct": 3,
        "boss_low_pct": 10,
        "usage_refresh_sec": 300,
        "renotify_min": 30,
        "worker_stall_sec": 90,
        "repair_cooldown_min": 30,
    },
}


def local():
    return util.load_json(util.home() / "local.json", {}) or {}


def machine():
    name = local().get("machine")
    if not name:
        if util.is_legacy_layout():
            raise SystemExit("Old AetherStream layout detected. Run: swarm migrate")
        raise SystemExit("This swarm is not set up on this PC. Run: swarm setup  (or: swarm join <name> <repo-url>)")
    return name


def repo_dir():
    path = local().get("repo_dir")
    return Path(path) if path else util.home() / "repo"


def config_dir():
    return repo_dir() / "swarm" / "config"


def routing():
    result = copy.deepcopy(DEFAULT_ROUTING)
    user = util.load_json(config_dir() / "routing.json", {}) or {}
    for key, value in user.items():
        if key == "allow_models":
            # Rule 3: never_models (*astra*) is unconditional on every PC.
            continue
        if isinstance(value, dict) and isinstance(result.get(key), dict):
            result[key].update(value)
        else:
            result[key] = value
    # Always guarantee *astra* is blocked even if routing.json omits it
    never = list(result.get("never_models") or [])
    if not any("astra" in p.lower() for p in never):
        never.append("*astra*")
    result["never_models"] = never
    return result


def is_never_model(model, routing_cfg=None):
    """Unconditional check against never_models (Rule 3: never use any Astra model on any PC)."""
    r = routing_cfg if routing_cfg is not None else routing()
    m = (model or "").lower()
    if "astra" in m:
        return True
    return any(fnmatch.fnmatch(m, p.lower()) for p in (r.get("never_models") or []))


def harness_problem(model, harness_name):
    """Why this model may not run under this harness, or None. Rule: Neon runs only through agy."""
    if "neon" in (model or "").lower() and (harness_name or "") != "agy":
        return "Gemini Neon runs only through agy, never through %s." % (harness_name or "another harness")
    return None


def is_blocked(model, harness_name, routing_cfg=None):
    """True if a worker with this model/harness must never be created or given work."""
    return is_never_model(model, routing_cfg) or harness_problem(model, harness_name) is not None


def settings():
    result = dict(routing()["settings"])
    # test hook: SWARM_SETTINGS_OVERRIDE='{"peer_dead_sec": 60}'
    try:
        extra = json.loads(os.environ.get("SWARM_SETTINGS_OVERRIDE") or "{}")
        if isinstance(extra, dict):
            result.update(extra)
    except ValueError:
        pass
    for base in (util.root_home(), util.home()):
        extra = util.load_json(base / "settings_override.json", {})
        if isinstance(extra, dict):
            result.update(extra)
    return result


def _os_name():
    return {"Windows": "windows", "Linux": "linux", "Darwin": "macos"}.get(platform.system(), "unknown")


def machine_cfg(m=None):
    m = m or machine()
    cfg = util.load_json(config_dir() / "machines" / (m + ".json"), None)
    if not isinstance(cfg, dict):
        cfg = {"machine": m, "os": _os_name(), "workers": [], "boss_capable": []}
    cfg.setdefault("machine", m)
    cfg.setdefault("workers", [])
    cfg.setdefault("boss_capable", [])
    return cfg


def all_machine_cfgs():
    out = {}
    mdir = config_dir() / "machines"
    if not mdir.exists():
        return out
    for p in sorted(mdir.glob("*.json")):
        cfg = util.load_json(p, None)
        if isinstance(cfg, dict) and cfg.get("machine"):
            cfg.setdefault("workers", [])
            cfg.setdefault("boss_capable", [])
            out[cfg["machine"]] = cfg
    return out


def workers(m=None):
    return machine_cfg(m)["workers"]


def save_machine_cfg(cfg):
    util.save_json(config_dir() / "machines" / (cfg["machine"] + ".json"), cfg)


def presets():
    return util.load_json(config_dir() / "presets.json", {}) or {}
