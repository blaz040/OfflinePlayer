---
updated: YYYY-MM-DDTHH:MM:SSZ
machine: <hostname-or-label>
branch: master
commit: <short-sha>
overall_status: in-progress # planning-complete | in-progress | paused | blocked | done
active_phase: Phase X - <Short Phase Title>
---

# Swarm Status

## Current Goal

<One or two sentences describing what the team is currently building or verifying.>

## Next Exact Step

<Single concrete command or task the next agent session should execute first.>

## Agent Swarm Status

| Agent / Role | Model | Status | Branch / Worktree | Owned Files | Current Task | Last Checkpoint | Next Action |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| coordinator | <model> | done | master | docs/swarm-status.md | <task> | <sha or summary> | <next step> |

## Completed Milestones

- [x] <Milestone description> (`<short-sha>`)

## Open Blockers and Decisions

- <Blocker, missing dependency, or open question awaiting user input>

## Resume Checklist

1. `git pull --ff-only`
2. Read `docs/swarm-status.md` and `AGENT.md`.
3. Verify required tools/SDKs are installed.
4. Continue from `## Next Exact Step`.
