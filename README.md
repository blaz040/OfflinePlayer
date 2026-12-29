# OfflinePlayer

Lightweight, **battery-first** Android app for selectively syncing movies, individual episodes, or whole seasons from self-hosted servers for offline playback — with **zero server-side transcoding**.

## Core Goals

- **Low battery consumption (priority #1):** Strict `WorkManager` constraints (Wi-Fi only, charging by default, battery-not-low), zero persistent background polling, Doze-friendly scheduling, and radio-batched transfers.
- **Direct file sync (FTP/FTPS, SFTP, WebDAV first):** Unified `MediaSourceProvider` supporting resumable byte-offset downloads over FTP/FTPS, SFTP, and WebDAV, plus planned native Jellyfin REST API integration (`GET /Items/{itemId}/Download`) with no server plugin required.
- **Zero server-side transcoding:** All decoding runs on the phone using Jetpack Media3 (ExoPlayer) hardware `MediaCodec` first, with a bundled FFmpeg software audio decoder fallback.
- **Selective offline library:** Browse movies and series, download a single movie, a single episode, or a whole season, and optionally auto-delete watched episodes.

## Roadmap

- **Phase 0 (Done):** Project plan, Obsidian vault architecture docs, git repository setup, and `swarm-status-sync` skill.
- **Phase 1:** Kotlin/Compose/Gradle scaffold, encrypted connection manager, FTP/FTPS + SFTP + WebDAV connectors, remote browser, and selective download queue.
- **Phase 2:** Battery-first `WorkManager` scheduled sync engine, resumable `.part` transfers, storage quotas, and whole-season batch downloads.
- **Phase 3:** Built-in Jetpack Media3 player (hardware video + FFmpeg audio fallback, embedded/sidecar subtitles, local resume state, AMOLED dark UI).
- **Phase 4:** Native Jellyfin REST API source (library browsing, direct raw file download, optional watched-state sync) and smart rules ("keep next N unwatched").
- **Phase 5:** Battery profiling (Battery Historian / Perfetto), Doze verification, and APK release.

## Documentation

- **Obsidian Vault Plan (local Nextcloud Notes):** `App plans/OfflinePlayer/OfflinePlayer Plan.md`
  - Features: `Features/Feature - Overview.md`, `Features/Feature - Protocols and Jellyfin Integration.md`, `Features/Feature - Battery-First Sync and Scheduler.md`, `Features/Feature - Client-Side Media Player.md`
  - Architecture: `Knowledge/Knowledge - Architecture and Tech Stack.md`
  - Decisions: `Decisions/Decision - Zero Transcoding and Direct Download.md`, `Decisions/Decision - Repo and Cross-Machine Swarm Continuity.md`
- **Agent Instructions:** [AGENT.md](AGENT.md)
- **Live Swarm / Continuation Status:** [docs/swarm-status.md](docs/swarm-status.md)

## Cross-Machine Agent Continuation

This repository ships the workspace skill [swarm-status-sync](.agents/skills/swarm-status-sync/SKILL.md) so agents on any computer can checkpoint and resume work cleanly:

1. Pull latest state: `git pull --ff-only`
2. Read [docs/swarm-status.md](docs/swarm-status.md) and continue from `## Next Exact Step`.
3. After a milestone or before pausing, update `docs/swarm-status.md` and run:
   ```bash
   .agents/skills/swarm-status-sync/scripts/commit_swarm_status.sh
   ```
