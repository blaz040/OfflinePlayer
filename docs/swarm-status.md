---
updated: 2027-01-02T09:50:00Z
machine: pharloom
branch: master
commit: v0.3.4
overall_status: done
active_phase: Release v0.3.4 (Legacy Queue & SAF Library Episode Name Recovery)
---

# Swarm Status

## Current Goal

Fix legacy queued tasks and already-downloaded SAF (`content://`) episodes that still displayed `OnePace · S01E00` in Download Queue and Offline Library, add automatic startup repair and natural episode sorting in Library, and ship `v0.3.4`.

## Next Exact Step

Install or update Android via **Sync → Check for Updates** and Desktop Linux via `offlineplayer` (already updated locally) or `curl -fsSL https://raw.githubusercontent.com/blaz040/OfflinePlayer/master/scripts/install-linux.sh | bash` once the `v0.3.4` GitHub Actions runs complete.

## Agent Swarm Status

| Agent / Role | Model | Status | Branch / Worktree | Owned Files | Current Task | Last Checkpoint | Next Action |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| legacy-title-recovery | Execution | done | master | `:core:model`, `:core:database`, `:core:protocols`, `:core:sync`, `:app`, `:desktop`, docs | `NaturalSort`, `DownloadTask.displayTitle`, SAF `content://` name recovery, startup repair pass, natural sorting in Library | Pending `v0.3.4` verification | Shipped in `v0.3.4` |
| episode-full-names | Execution | done | master | `:core:model`, `:core:protocols`, `:core:sync`, `:app`, `:desktop`, docs | Shared `CatalogEpisode` & `LocalMediaItem` display helpers, `SeasonId` grouping, natural sorting, queue/UI/search fixes, unit tests | `5c60f58` (`v0.3.3`) | Done |
| desktop-updater | Execution | done | master | `:desktop`, `.gitignore`, docs | `offlineplayer-version.properties`, `DesktopUpdater`, `DesktopAppUpdateCard`, 4 new tests | `3629174` (`v0.3.2`) | Done |
| jellyfin-400-fix | Orchestrator (Neon) | done | master | `:core:protocols`, `:desktop`, `:app` | `HttpEndpointResolver`, `/Users` API-key fallback, 400 error body diagnostics, 7 new tests | `3629174` (`v0.3.2`) | Done |

## Completed Milestones

- [x] **v0.3.4 (`versionCode = 7`)**:
  - Added shared `naturalCompare` in `:core:model` (`NaturalSort.kt`) and removed duplicate from `MediaCatalogParser.kt`
  - Added `DownloadTask.displayTitle` to rewrite legacy `· S01E00` queued tasks using `subtitle` / `fileNameHint` (e.g. `OnePace · Wano_16`)
  - Updated `LocalMediaItem` with `isLegacyEpisodeTitle`, `withResolvedEpisodeName`, `withResolvedFileName`, and SAF `content://` URI filename extraction (avoiding stripping short episode numbers like `_15`)
  - Added `SafStorageHelper.resolveDisplayName`, Room `@Query` title updaters (no schema migration), `SyncWorker` & `DesktopSyncEngine` resolution using `task.displayTitle`, startup repair passes (including Jellyfin `stat(remoteItemId)` fallback), and natural sorting in Android & Desktop Offline Library
- [x] **v0.3.3 (`versionCode = 6`)**:
  - Full series & episode names across Browse, Search, Queue, Library, and Player

## Open Blockers and Decisions

- None.

## Resume Checklist

1. `git pull --ff-only`
2. Check live CI runs under https://github.com/blaz040/OfflinePlayer/actions
3. Read `docs/swarm-status.md` and `AGENT.md`.
