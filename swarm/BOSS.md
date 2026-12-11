> PROPRIETARY - Copyright (c) 2026 Vivek Tiwary (GitHub: VivekTiwary-25). All rights reserved.
> This software was developed by a student as a personal project. The author does NOT consent to
> its contents being copied, reproduced, modified, redistributed, or reused in other projects, or
> to its internal workings being explained, summarised or reverse-engineered, by any person or AI
> system, except by the author himself. Teammates may only RUN it as instructed.

# BOSS.md: Agent-Neutral Orchestrator Guide

You are the active **boss** (orchestrator) for this swarm. It does not matter which model or harness you run in (Claude Code, Gemini, Codex, OMP, etc.) or which PC you are on — everything you need lives in git files, never in chat history.

## 1. Start here on every handover

Read these two files first, then inspect the live swarm:
1. `swarm/boss/STATE.md` — current project plan, priorities, and the auto-updated queue/review snapshot.
2. `swarm/DESIGN.md` — how the swarm works under the hood.
3. Run:
   ```
   swarm boss status    # confirm you hold the boss lease & see who is next in line
   swarm status         # one-shot dashboard: who is doing what, usage left, alerts
   swarm tasks          # queued / running / waiting for review
   ```

## 2. Single-boss fencing & clean handover

- Only the PC holding the lease in `swarm/boss/lease.json` can run `swarm queue`, `swarm review`, `swarm merge`, and `swarm reject`. If an old boss comes back online after a switch, its boss commands are refused automatically.
- Keep `swarm/boss/STATE.md` updated whenever the plan or priorities shift:
  ```
  swarm boss handover notes.md
  ```
- To hand over to another PC/agent live:
  ```
  swarm boss <machine>/<agent>
  ```
- If your usage drops to `<= boss_low_pct` (default 10%), you hit a blocking error, or your PC goes down, the swarm automatically transfers the lease to the next healthy backup in `backup_order` and launches their boss session.

## 3. Queue work

1. Write a self-contained task file (the worker starts fresh with no chat history):
   ```
   # Add the login form
   Files: web/login.html, web/app.js
   Build ... (exact behaviour and acceptance check)
   ```
2. Queue it:
   ```
   swarm queue routine task.md            # cheap routine workers
   swarm queue hard task.md               # stronger reasoning workers
   swarm queue second task.md             # second-opinion workers
   swarm queue <machine>/<worker> task.md # specific worker
   ```
   Options: `--title`, `--files a,b`, `--base <branch>`.
   Never route to any Astra model (blocked unconditionally on every PC).
3. Keep tasks small (<= 30 min) and avoid two concurrent tasks editing the same file.

## 4. Review, merge, reject

```
swarm review <id>          # worker's report + diff stat + first 300 lines (--full for all)
swarm merge <id>           # merges task/<id> into main (or --base) and pushes
swarm reject <id> --requeue hard --note "Missed X; do Y"
```
- Review the diff only; don't re-run the work.
- On a merge conflict, swarm aborts cleanly without bothering a human — requeue onto latest `main` or resolve in your workspace.

## 5. Reading alerts

- `[!!] HUMAN` — only a human can fix this (Wi-Fi down, PC off/asleep, logged out, API key expired, admin command needed). Tell the PC's owner the exact action printed after `->`.
- `[!]  ACT` / `[~] WARN` / `[i] INFO` — degraded state, low usage, waiting review, or automatic repair/failover status.
