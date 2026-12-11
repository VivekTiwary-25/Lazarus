# PROPRIETARY - Copyright (c) 2026 Vivek Tiwary (GitHub: VivekTiwary-25). All rights reserved.
# This software was developed by a student as a personal project. The author does NOT consent to
# its contents being copied, reproduced, modified, redistributed, or reused in other projects, or
# to its internal workings being explained, summarised or reverse-engineered, by any person or AI
# system, except by the author himself. Teammates may only RUN it as instructed.

"""Terminal dashboard: flicker-free in-place watch + one-shot status with 5-level severity language."""
import os
import shutil
import sys
import textwrap
import time

from . import config, util

# ANSI styles (suppressed when NO_COLOR is set or stdout is not a TTY / VT unavailable)
RED = "\x1b[31m"
BRED = "\x1b[91m"
GREEN = "\x1b[32m"
YELLOW = "\x1b[33m"
BYELLOW = "\x1b[93m"
CYAN = "\x1b[36m"
BOLD = "\x1b[1m"
DIM = "\x1b[2m"
RESET = "\x1b[0m"

ALT_SCREEN_ON = "\x1b[?1049h"
ALT_SCREEN_OFF = "\x1b[?1049l"
CURSOR_HIDE = "\x1b[?25l"
CURSOR_SHOW = "\x1b[?25h"
CURSOR_HOME = "\x1b[H"
CLEAR_EOL = "\x1b[K"
CLEAR_BELOW = "\x1b[J"

# 5-level colour-blind-safe & no-color-safe severity badges
SEV_BADGE = {
    "human": ("[!!] HUMAN", BRED + BOLD),
    "act":   ("[!]  ACT  ", YELLOW + BOLD),
    "warn":  ("[~]  WARN ", BYELLOW),
    "info":  ("[i]  INFO ", CYAN),
    "ok":    ("[ok] OK   ", GREEN),
}

STATE_STYLE = {
    "WORKING":       YELLOW + BOLD,
    "IDLE":          GREEN,
    "OUT OF TOKENS": BYELLOW,
    "FAULT":         BRED + BOLD,
    "DISABLED":      DIM,
}


# ---------- Windows VT mode + Win32 console fallback ----------

def enable_vt_mode():
    """Enable ENABLE_VIRTUAL_TERMINAL_PROCESSING on Windows via ctypes.
    Returns True if VT sequences are supported, False otherwise."""
    if not util.is_windows():
        return sys.stdout.isatty()
    if not sys.stdout.isatty():
        return False
    try:
        import ctypes
        kernel32 = ctypes.windll.kernel32
        STD_OUTPUT_HANDLE = -11
        ENABLE_VIRTUAL_TERMINAL_PROCESSING = 0x0004
        handle = kernel32.GetStdHandle(STD_OUTPUT_HANDLE)
        if not handle or handle == -1:
            return False
        mode = ctypes.c_ulong()
        if not kernel32.GetConsoleMode(handle, ctypes.byref(mode)):
            return False
        if mode.value & ENABLE_VIRTUAL_TERMINAL_PROCESSING:
            return True
        if kernel32.SetConsoleMode(handle, mode.value | ENABLE_VIRTUAL_TERMINAL_PROCESSING):
            return True
    except Exception:
        pass
    return False


def _win32_draw_fallback(lines):
    """Fallback for old Windows consoles where VT mode cannot be enabled:
    uses Win32 SetConsoleCursorPosition + FillConsoleOutputCharacterW (no scrolling)."""
    try:
        import ctypes

        class COORD(ctypes.Structure):
            _fields_ = [("X", ctypes.c_short), ("Y", ctypes.c_short)]

        class SMALL_RECT(ctypes.Structure):
            _fields_ = [("Left", ctypes.c_short), ("Top", ctypes.c_short),
                        ("Right", ctypes.c_short), ("Bottom", ctypes.c_short)]

        class CONSOLE_SCREEN_BUFFER_INFO(ctypes.Structure):
            _fields_ = [("dwSize", COORD), ("dwCursorPosition", COORD),
                        ("wAttributes", ctypes.c_ushort), ("srWindow", SMALL_RECT),
                        ("dwMaximumWindowSize", COORD)]

        kernel32 = ctypes.windll.kernel32
        handle = kernel32.GetStdHandle(-11)
        info = CONSOLE_SCREEN_BUFFER_INFO()
        if not kernel32.GetConsoleScreenBufferInfo(handle, ctypes.byref(info)):
            raise OSError("no console info")
        top = info.srWindow.Top
        width = max(40, info.srWindow.Right - info.srWindow.Left + 1)
        height = max(10, info.srWindow.Bottom - info.srWindow.Top + 1)
        padded = [(ln[:width - 1]).ljust(width - 1) for ln in lines[:height - 1]]
        while len(padded) < height - 1:
            padded.append(" " * (width - 1))
        origin = COORD(0, top)
        kernel32.SetConsoleCursorPosition(handle, origin)
        sys.stdout.write("\n".join(padded))
        sys.stdout.flush()
        return True
    except Exception:
        return False


def _use_color(vt_ok=None):
    if os.environ.get("NO_COLOR") is not None:
        return False
    if not sys.stdout.isatty():
        return False
    if vt_ok is not None:
        return vt_ok
    return True


def _paint(text, code, color):
    return (code + text + RESET) if (color and code) else text


def _cut(text, width):
    text = str(text if text is not None else "-")
    if width <= 1:
        return text[:1]
    return text if len(text) <= width else text[:width - 1] + "~"


def _row(cells, widths, codes, color):
    parts = []
    for cell, width, code in zip(cells, widths, codes):
        padded = _cut(cell, width).ljust(width)
        parts.append(_paint(padded, code, color) if code else padded)
    return " ".join(parts).rstrip()


def _age(ts, now):
    return util.fmt_age(now - ts) if ts else "-"


def _term_size():
    try:
        sz = shutil.get_terminal_size((120, 36))
        return max(60, sz.columns), max(14, sz.lines)
    except Exception:
        return 120, 36


# ---------- rendering sections ----------

def _boss_header_line(view, now, color, width):
    lease = view.get("boss_lease")
    if not lease:
        from . import boss_lease
        lease = boss_lease.read_lease()
    hbs = view.get("hb") or {}
    cur = lease.get("boss") or "?"
    bm, ba = (cur.split("/", 1) if "/" in cur else (cur, "boss"))
    order = [x for x in (lease.get("backup_order") or []) if x and x != cur]
    nxt = order[0] if order else "none"
    # Boss usage string
    bu_str = ""
    bhb = hbs.get(bm) or {}
    bu_list = bhb.get("boss_usage") or []
    if bu_list:
        worst = min(bu_list, key=lambda x: x.get("remaining_pct") if x.get("remaining_pct") is not None else 101)
        if worst.get("remaining_pct") is not None:
            bu_str = " (%s%% %s)" % (worst["remaining_pct"], worst.get("window") or "")
    else:
        for w in bhb.get("workers") or []:
            if w.get("name") == ba and w.get("remaining_pct") is not None:
                bu_str = " (%s%%)" % w["remaining_pct"]
                break
    # Queue summary from the freshest queue_items snapshot (same source as `swarm tasks`)
    running_ids = set()
    for hb in hbs.values():
        for w in hb.get("workers") or []:
            t = w.get("task")
            if w.get("state") == "busy" and isinstance(t, dict) and t.get("id"):
                running_ids.add(t["id"])
    q_items = _freshest_queue_items(view)
    if q_items is not None:
        q_review = sum(1 for q in q_items if q.get("status") == "review")
        q_queued = sum(1 for q in q_items if q.get("status") != "review" and q.get("id") not in running_ids)
    else:
        q_review = max([int(hb.get("waiting_review") or 0) for hb in hbs.values()] or [0])
        q_queued = sum(int(v or 0) for hb in hbs.values() for v in (hb.get("queued") or {}).values())
    q_running = len(running_ids)
    text = "BOSS:  %s%s | NEXT: %s | QUEUE: %d queued, %d running, %d review" % (
        cur, bu_str, nxt, q_queued, q_running, q_review)
    return _paint(_cut(text, width), BOLD, color)


def _alerts_block(view, color, width):
    found = list(view.get("alerts") or [])
    q_items = _freshest_queue_items(view)
    if q_items is not None:
        waiting = sum(1 for q in q_items if q.get("status") == "review")
    else:
        waiting = max([int(hb.get("waiting_review") or 0) for hb in (view.get("hb") or {}).values()] or [0])
    if waiting:
        found.append({
            "severity": "warn",
            "text": "%d finished task(s) waiting for boss review" % waiting,
            "action": "Run: swarm tasks  (then swarm review/merge <id>)",
        })
    if not found:
        badge, code = SEV_BADGE["ok"]
        return [_paint("%s  All systems healthy — no alerts." % badge, code, color)]

    lines = [_paint("ALERTS (%d)" % len(found), BOLD, color)]
    body_w = max(30, width - 14)
    for a in found:
        sev = a.get("severity") or "human"
        badge, code = SEV_BADGE.get(sev, SEV_BADGE["human"])
        text = (a.get("text") or "").strip()
        action = (a.get("action") or "").strip()
        one_line = "%s  %s -> %s" % (badge, text, action) if action else ("%s  %s" % (badge, text))
        if len(one_line) <= width - 2:
            lines.append("  " + _paint(one_line, code, color))
            continue
        # Wrap problem text on line 1+, and put the full action on indented continuation line(s) — never truncate!
        t_lines = textwrap.wrap(text, width=body_w, break_long_words=False, break_on_hyphens=False) or [text]
        lines.append("  " + _paint("%s  %s" % (badge, t_lines[0]), code, color))
        indent = " " * (len(badge) + 4)
        for extra in t_lines[1:]:
            lines.append(indent + _paint(extra, code, color))
        if action:
            act_w = max(28, width - len(indent) - 3)
            a_lines = textwrap.wrap(action, width=act_w, break_long_words=False, break_on_hyphens=False) or [action]
            lines.append(indent + _paint("-> " + a_lines[0], code, color))
            for extra in a_lines[1:]:
                lines.append(indent + "   " + _paint(extra, code, color))
    return lines


def _worker_display_state(w, pc_stale):
    if pc_stale:
        return "FAULT", "PC down"
    st = w.get("state") or "idle"
    if st == "busy":
        return "WORKING", None
    if st == "disabled":
        return "DISABLED", None
    if st == "blocked":
        prob = w.get("problem") or "fault"
        if prob == "tokens":
            return "OUT OF TOKENS", None
        return "FAULT", prob
    return "IDLE", None


def _remaining_str(w):
    pct = w.get("remaining_pct")
    if pct is None:
        return "?"
    text = "%d%%" % pct
    if w.get("resets_at"):
        text += " " + util.fmt_reset(w["resets_at"])
    return text


def _workers_block(view, now, color, width):
    stale_sec = config.settings().get("peer_stale_sec", 75)
    # Dynamically size the TASK column to fit terminal width cleanly
    fixed = [12, 13, 13, 8, 7, 20, 8, 6]
    # cols: PC, AGENT, STATE, TASK(flex), ON TASK, UPTIME, USAGE / RESET, DONE/REJ, AVG
    sep_space = 8
    task_w = max(16, min(36, width - sum(fixed) - sep_space))
    widths = [fixed[0], fixed[1], fixed[2], task_w, fixed[3], fixed[4], fixed[5], fixed[6], fixed[7]]
    headers = ["PC", "AGENT", "STATE", "TASK", "ON TASK", "UPTIME", "USAGE / RESET", "DONE/REJ", "AVG"]
    lines = [_paint("WHO IS DOING WHAT", BOLD, color),
             _row(headers, widths, [BOLD] * len(headers), color)]
    hbs = view.get("hb") or {}
    any_row = False
    for machine in sorted(hbs):
        hb = hbs[machine]
        pc_stale = (now - hb.get("ts", 0)) >= stale_sec
        uptime = util.fmt_age(now - hb["started"]) if (hb.get("started") and not pc_stale) else "-"
        for w in hb.get("workers") or []:
            any_row = True
            dstate, fault_note = _worker_display_state(w, pc_stale)
            task = w.get("task")
            if task:
                t_title = task.get("title") or task.get("id") or "-"
                on_task = util.fmt_age(now - task.get("started", now))
            elif dstate == "OUT OF TOKENS":
                t_title = "(resets %s)" % util.fmt_reset(w.get("resets_at"))
                on_task = "-"
            elif fault_note:
                t_title = fault_note
                on_task = "-"
            else:
                t_title = "-"
                on_task = "-"
            ws = w.get("stats") or {}
            done_rej = "%d/%d" % (int(ws.get("done") or 0), int(ws.get("rejected") or 0))
            avg_s = ws.get("avg_s")
            avg_str = util.fmt_age(avg_s) if avg_s is not None else "-"
            cells = [machine, w.get("name") or "-", dstate, t_title, on_task, uptime,
                     _remaining_str(w), done_rej, avg_str]
            codes = [None, None, STATE_STYLE.get(dstate), None, None, None, None, None, None]
            lines.append(_row(cells, widths, codes, color))
    if not any_row:
        lines.append("  (no workers reporting yet)")
    return lines


def _machines_block(view, now, color, width):
    settings = config.settings()
    stale_sec = settings.get("peer_stale_sec", 75)
    dead_sec = settings.get("peer_dead_sec", 240)
    widths = [14, 8, 8, 6, 8, 8, 9]
    headers = ["PC", "STATUS", "HB AGE", "NET", "PULL", "PUSH", "VERSION"]
    lines = [_paint("MACHINES", BOLD, color),
             _row(headers, widths, [BOLD] * len(headers), color)]
    for machine in sorted(view.get("hb") or {}):
        hb = view["hb"][machine]
        git = hb.get("git") or {}
        age = now - hb.get("ts", 0)
        if age < stale_sec:
            st, sc = "ONLINE", GREEN
        elif age < dead_sec:
            st, sc = "STALE", BYELLOW
        else:
            st, sc = "DOWN", BRED + BOLD
        net = "ok" if hb.get("net_ok") else "DOWN"
        codes = [None, sc, sc, GREEN if net == "ok" else BRED, None, None, None]
        cells = [machine, st, util.fmt_age(age), net, _age(git.get("last_pull_ok"), now),
                 _age(git.get("last_push_ok"), now), hb.get("version") or "-"]
        lines.append(_row(cells, widths, codes, color))
    return lines


def _freshest_queue_items(view):
    """Return queue_items list from the freshest heartbeat that reported the field (or None)."""
    for hb in sorted((view.get("hb") or {}).values(), key=lambda h: h.get("ts") or 0, reverse=True):
        if "queue_items" in hb and isinstance(hb["queue_items"], list):
            return hb["queue_items"]
    return None


def _queue_block(view, color, width):
    items = _freshest_queue_items(view) or []
    if not items:
        return []
    lines = [_paint("QUEUE & REVIEW (%d)" % len(items), BOLD, color)]
    for q in items[:8]:
        tag = "[REVIEW]" if q.get("status") == "review" else "[QUEUED]"
        tc = BYELLOW if q.get("status") == "review" else CYAN
        row = "  %s  %-18s %-36s (%s)" % (
            _paint(tag, tc, color), q.get("id") or "-", _cut(q.get("title") or "", 36), q.get("target") or "-")
        lines.append(row)
    return lines


def _events_block(view, color, width, limit=6):
    seen = {}
    for _m, hb in (view.get("hb") or {}).items():
        for e in hb.get("events") or []:
            key = (e.get("ts"), e.get("machine"), e.get("text"))
            seen[key] = e
    rows = sorted(seen.values(), key=lambda e: e.get("ts") or 0, reverse=True)[:limit]
    lines = [_paint("RECENT EVENTS", BOLD, color)]
    if not rows:
        lines.append("  (none)")
    for e in rows:
        line = "  %-10s %-12s %s" % (util.fmt_clock(e.get("ts") or 0), e.get("machine") or "-", e.get("text"))
        lines.append(_cut(line, width))
    return lines


def render_lines(view, now, color, width=120, max_lines=None):
    sname = view.get("swarm") or util.swarm_name() or "default"
    me = view.get("me") or "?"
    written = view.get("written") or 0
    clock = time.strftime("%H:%M:%S", time.localtime(now))
    head = "SWARM: %s @ %s | %s (data %s ago)" % (sname, me, clock, util.fmt_age(now - written))
    blocks = [
        [_paint(_cut(head, width), BOLD, color), _boss_header_line(view, now, color, width)],
        _alerts_block(view, color, width),
        _workers_block(view, now, color, width),
        _machines_block(view, now, color, width),
    ]
    qblock = _queue_block(view, color, width)
    if qblock:
        blocks.append(qblock)
    blocks.append(_events_block(view, color, width))

    out = []
    for i, b in enumerate(blocks):
        if i > 0:
            out.append("")
        out.extend(b)
    if max_lines and len(out) > max_lines:
        out = out[:max_lines - 1] + [_paint("... (resize terminal taller to see %d more lines)" % (len(out) - max_lines + 1), DIM, color)]
    return out


def render(view, now, color, width=120, max_lines=None):
    return "\n".join(render_lines(view, now, color, width=width, max_lines=max_lines))


# ---------- commands ----------

def _view_path():
    return util.state_dir() / "view.json"


def _load_view():
    return util.load_json(_view_path(), None) or {}


def _banner(view, now, color, width):
    problems = []
    sname = util.swarm_name()
    up_cmd = ("swarm up %s" % sname) if sname else "swarm up"
    running = util.instance_running("listener")
    stale_view = max(120, config.settings().get("peer_stale_sec", 75) * 2)
    if not running or (util.state_dir() / "down").exists():
        problems.append("[!!] HUMAN  Listener not running on this PC -> run: %s" % up_cmd)
    elif view and now - (view.get("written") or 0) > stale_view:
        problems.append("[!]  ACT    Data is older than %s -> run: swarm fix" % util.fmt_age(stale_view))
    return [_paint(_cut(p, width), BRED + BOLD, color) for p in problems]


def _utf8_stdout():
    try:
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    except Exception:
        pass


def status_cmd():
    _utf8_stdout()
    vt_ok = enable_vt_mode()
    color = _use_color(vt_ok)
    width, _ = _term_size()
    now = util.now()
    view = _load_view()
    lines = _banner(view, now, color, width)
    if view:
        lines.extend(render_lines(view, now, color, width=width))
    else:
        lines.append("No data yet (listener has not written view.json). Run: swarm up")
    print("\n".join(lines))
    return 1 if view.get("alerts") else 0


def watch_cmd():
    _utf8_stdout()
    vt_ok = enable_vt_mode()
    color = _use_color(vt_ok)
    vpath = _view_path()
    last_mtime = -1.0
    last_sec = -1
    last_size = (0, 0)
    entered_alt = False
    try:
        if vt_ok:
            sys.stdout.write(ALT_SCREEN_ON + CURSOR_HIDE)
            sys.stdout.flush()
            entered_alt = True
        while True:
            now = util.now()
            sec = int(now)
            size = _term_size()
            try:
                mtime = vpath.stat().st_mtime
            except OSError:
                mtime = 0.0
            if mtime != last_mtime or sec != last_sec or size != last_size:
                last_mtime, last_sec, last_size = mtime, sec, size
                width, height = size
                view = _load_view()
                lines = _banner(view, now, color, width)
                if view:
                    lines.extend(render_lines(view, now, color, width=width, max_lines=max(8, height - len(lines) - 1)))
                else:
                    lines.append("No data yet (listener has not written view.json). Run: swarm up")
                if vt_ok:
                    # Single buffered write: cursor home + clear-to-EOL per line + clear below (no \x1b[2J scroll!)
                    frame = CURSOR_HOME + "\n".join(ln + CLEAR_EOL for ln in lines) + CLEAR_BELOW
                    sys.stdout.write(frame)
                    sys.stdout.flush()
                else:
                    if not _win32_draw_fallback(lines):
                        os.system("cls" if util.is_windows() else "clear")
                        sys.stdout.write("\n".join(lines) + "\n")
                        sys.stdout.flush()
            time.sleep(0.5)
    except KeyboardInterrupt:
        return 0
    finally:
        if entered_alt:
            sys.stdout.write(CURSOR_SHOW + ALT_SCREEN_OFF)
            sys.stdout.flush()
