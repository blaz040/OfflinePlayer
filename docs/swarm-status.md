---
updated: 2026-12-30T20:05:00Z
machine: pharloom
branch: master
commit: v0.3.2
overall_status: done
active_phase: Release v0.3.2 (Jellyfin HTTP 400 Fix + Desktop In-App Updater)
---

# Swarm Status

## Current Goal

Ship `v0.3.2` combining:
1. Fix for the HTTP `400` error when connecting to Jellyfin (PC & Android) via `HttpEndpointResolver`, `/Users/Me` → `/Users` API-key fallback, blank-username validation, and server error body snippets.
2. Desktop (Linux & Windows) in-app version display and GitHub Releases updater (`DesktopUpdater`, `DesktopAppUpdateCard`, self-apply atomic swap on Linux / `msiexec` launch on Windows, 12h throttle).

## Next Exact Step

Install or update Android via **Sync → Check for Updates** and Desktop Linux via `offlineplayer` (already updated locally) or `curl -fsSL https://raw.githubusercontent.com/blaz040/OfflinePlayer/master/scripts/install-linux.sh | bash` once the `v0.3.2` GitHub Actions runs complete.

## Agent Swarm Status

| Agent / Role | Model | Status | Branch / Worktree | Owned Files | Current Task | Last Checkpoint | Next Action |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| jellyfin-400-fix | Orchestrator (Neon) | done | master | `:core:protocols`, `:desktop`, `:app` | `HttpEndpointResolver`, `/Users` API-key fallback, 400 error body diagnostics, 7 new tests | 30/30 tests pass; Linux & APK rebuilt | Shipped in `v0.3.2` |
| desktop-updater | Execution | done | master | `:desktop`, `.gitignore`, docs | `offlineplayer-version.properties`, `DesktopUpdater`, `DesktopAppUpdateCard`, 4 new tests | 34/34 tests pass; Linux reinstalled | Published in `v0.3.2` |
| queue-cleanup-v0.3.1 | Orchestrator (Neon) | done | master | Android & Desktop sync | Auto-remove completed downloads from queue | `a793ea0` | Done |

## Completed Milestones

- [x] **v0.3.2 (`versionCode = 5`)**:
  - Added `HttpEndpointResolver` (`resolveOrigin` + `resolveBaseUrl`) handling pasted `https://` / `http://` URLs, explicit ports, and reverse-proxy subpaths without sending plain HTTP to HTTPS or duplicating ports
  - Updated `JellyfinSourceProvider` to fall back from `GET /Users/Me` to `GET /Users` when using static Dashboard API keys (fixes HTTP `400`), validate blank username when no token is given, send `Accept: application/json`, and include the target URL + response snippet on non-2xx errors
  - Updated `WebDavSourceProvider` to reuse `HttpEndpointResolver`
  - Added Desktop in-app updater (`DesktopUpdater.kt`, `DesktopAppInfo` from generated `offlineplayer-version.properties`, `DesktopVersionComparator`, `DesktopReleaseParser`, `DesktopAppUpdateCard` in `SyncPane`, rail version label, dismissible update banner, `DesktopUpdaterTest`)
  - Linux self-update copies staged files onto the install filesystem before atomic swap and relaunches; Windows launches downloaded `.msi` via `msiexec /i` and exits cleanly
  - Ignored `.kotlin/` in `.gitignore`

## Open Blockers and Decisions

- None.

## Resume Checklist

1. `git pull --ff-only`
2. Check live CI runs under https://github.com/blaz040/OfflinePlayer/actions
3. Read `docs/swarm-status.md` and `AGENT.md`.
