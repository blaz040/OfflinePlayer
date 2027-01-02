---
updated: 2027-01-02T09:30:00Z
machine: pharloom
branch: master
commit: v0.3.3
overall_status: done
active_phase: Release v0.3.3 (Full Series & Episode Names Everywhere)
---

# Swarm Status

## Current Goal

Ensure series episodes always display their full name and original filename (e.g. `wano_20` / `wano_20.mkv`) across Browse, Search, Download Queue, Notifications, Offline Library, and Player on both Android and Desktop (Linux & Windows).

## Next Exact Step

Install or update Android via **Sync → Check for Updates** and Desktop Linux via `offlineplayer` (already updated locally) or `curl -fsSL https://raw.githubusercontent.com/blaz040/OfflinePlayer/master/scripts/install-linux.sh | bash` once the `v0.3.3` GitHub Actions runs complete.

## Agent Swarm Status

| Agent / Role | Model | Status | Branch / Worktree | Owned Files | Current Task | Last Checkpoint | Next Action |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| episode-full-names | Execution | done | master | `:core:model`, `:core:protocols`, `:core:sync`, `:app`, `:desktop`, docs | Shared `CatalogEpisode` & `LocalMediaItem` display helpers, `SeasonId` grouping, natural sorting, queue/UI/search fixes, unit tests | Pending `v0.3.3` verification | Shipped in `v0.3.3` |
| desktop-updater | Execution | done | master | `:desktop`, `.gitignore`, docs | `offlineplayer-version.properties`, `DesktopUpdater`, `DesktopAppUpdateCard`, 4 new tests | `3629174` (`v0.3.2`) | Done |
| jellyfin-400-fix | Orchestrator (Neon) | done | master | `:core:protocols`, `:desktop`, `:app` | `HttpEndpointResolver`, `/Users` API-key fallback, 400 error body diagnostics, 7 new tests | `3629174` (`v0.3.2`) | Done |
| queue-cleanup-v0.3.1 | Orchestrator (Neon) | done | master | Android & Desktop sync | Auto-remove completed downloads from queue | `a793ea0` | Done |

## Completed Milestones

- [x] **v0.3.3 (`versionCode = 6`)**:
  - Added `CatalogEpisode.fileStem`, `browseDisplayTitle()`, `secondaryFileName()`, `fullDisplayTitle()`, and `LocalMediaItem.displayTitle` (recovers names for legacy `· S01E00` downloads)
  - Updated `MediaCatalogParser` to populate `fileNameHint`, keep unnumbered `Season XX` folder episodes under Series with exact stem (e.g. `wano_20`), and sort naturally (`wano_2` before `wano_20`)
  - Updated `JellyfinSourceProvider` to group episodes by `SeasonId` (falling back to `parentIndexNumber`), sort naturally, and keep original filenames in `fileNameHint`
  - Preserved full episode names in `DownloadQueueManager`, `DesktopSyncEngine`, notifications, Browse search & rows, Queue cards, Offline Library search & cards, and Player titles
- [x] **v0.3.2 (`versionCode = 5`)**:
  - Fixed Jellyfin HTTP 400 errors and added Desktop (Linux & Windows) in-app updater

## Open Blockers and Decisions

- None.

## Resume Checklist

1. `git pull --ff-only`
2. Check live CI runs under https://github.com/blaz040/OfflinePlayer/actions
3. Read `docs/swarm-status.md` and `AGENT.md`.
