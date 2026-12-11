# Agent operating rules

Read the root README, locked product spec, engineering overview, interface blueprint, open decisions and your assigned brief before work. Original archive paths in briefs are relative to `docs/engineering/` or `docs/product/` as applicable. `docs/engineering/scripts/icu_vocab_v1.json` is the original vocabulary. Hero art is `docs/product/deliverables/Lazarus_Hero.jpg`.

- Treat the product spec as product intent; engineering plan as proposed architecture, not proven feasibility. Escalate contradictions to lead rather than silently deciding.
- Respect event-policy gate in README. Do not begin implementation until the team lead confirms authorized scope.
- Work on your own branch/worktree; only modify owned paths. Shared contracts, root Gradle settings, dependency versions, shared assets and integration are lead-owned. Request changes instead of modifying another track.
- Report build/test commands, actual results, known gaps and contract requests. Never claim phone tests ran without a phone. Keep mocks explicitly marked; no fake recognition or metrics in a demo.
- No secrets, recordings or weights in git. Verify dependency provenance/licensing and pin versions before use. Do not commit or push to other branches or merge without lead approval.
- Read `docs/OPEN_DECISIONS.md` before beginning. The three contract drafts are verbatim excerpts, not a complete approved SDK. No full Android scaffold exists yet.
