---
name: swarm-status-sync
description: >-
  Records the status of every active agent or swarm worker into
  docs/swarm-status.md and commits and pushes it to git so work can be resumed
  seamlessly on another computer or after a quota/session pause. Use when
  checkpointing swarm progress, finishing a milestone, pausing work, handing off
  to another machine, or resuming a previous swarm session.
---

# Swarm Status Sync

Keep a machine-readable, human-friendly snapshot of every agent and swarm
worker in `docs/swarm-status.md` inside this git repository so any computer
(or a fresh session after a quota refresh) can pick up work cleanly.

## When to Use

- Completing a project milestone or phase
- Before pausing, ending a session, or switching computers
- When an agent or swarm worker is blocked or approaching a quota limit
- At the start of a session on another computer to resume previous work

## Writing or Updating Status

1. **Inspect live repository and agent state:**
   - Check git state: `git branch --show-current`, `git status -s`, and
     `git log -n 3 --oneline`.
   - If running in an active `/swarm` session, call `swarm` with
     `action: "status"`.
   - If using standard subagents, call `manage_subagents` with
     `Action: "list"`.
2. **Update `docs/swarm-status.md`:**
   - Follow [swarm-status-template.md](./resources/swarm-status-template.md).
   - Keep frontmatter accurate: `updated` (ISO-8601 UTC or local date with
     offset), `machine`, `branch`, `commit`, `overall_status`, and
     `active_phase`.
   - Record every agent/worker with its role, model, status (`working`,
     `waiting`, `blocked`, `paused`, `pending`, `done`), branch/worktree, owned
     files, current task, last checkpoint, and exact next action.
   - Update `## Next Exact Step` with a single unambiguous starting action.
   - **Never** write credentials, tokens, private keys, or real server
     passwords into `docs/swarm-status.md`.
3. **Validate, commit, and push:**
   - Run [commit_swarm_status.sh](./scripts/commit_swarm_status.sh):
     ```bash
     .agents/skills/swarm-status-sync/scripts/commit_swarm_status.sh
     ```
   - Optional flags:
     - `--no-push` — validate and commit locally without pushing
     - `--file <path>` — target a custom status file (default:
       `docs/swarm-status.md`)
     - `--message <msg>` — override the commit message

## Resuming on Another Computer

1. Pull the latest changes:
   ```bash
   git pull --ff-only
   ```
2. Read `docs/swarm-status.md` completely.
3. Run any checks listed under `## Resume Checklist` and verify the local
   toolchain matches what the active phase requires.
4. Continue directly from `## Next Exact Step`.
5. Once the next checkpoint is reached, update `docs/swarm-status.md` and run
   `commit_swarm_status.sh` again.

## Validation

Confirm the checkpoint landed cleanly:

- `git status -s` shows no uncommitted changes for `docs/swarm-status.md`.
- `git log -n 1 --oneline` shows the `chore(swarm): ...` commit.
- If pushing was enabled, the commit is present on `origin/<branch>`.
