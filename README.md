# OfflinePlayer

Lightweight, **battery-first** Android app for selectively syncing movies, individual episodes, or whole seasons from self-hosted servers for offline playback — with **zero server-side transcoding**.

## Core Goals

- **Low battery consumption (priority #1):** Strict `WorkManager` constraints (Wi-Fi only, charging by default, battery-not-low), zero persistent background polling, Doze-friendly scheduling, and radio-batched transfers.
- **Direct file sync (FTP/FTPS, SFTP, WebDAV first):** Unified `MediaSourceProvider` supporting resumable byte-offset downloads over FTP/FTPS, SFTP, and WebDAV, plus planned native Jellyfin REST API integration (`GET /Items/{itemId}/Download`) with no server plugin required.
- **Zero server-side transcoding:** All decoding runs on the phone using Jetpack Media3 (ExoPlayer) hardware `MediaCodec` first, with a bundled FFmpeg software audio decoder fallback.
- **Selective offline library:** Browse movies and series, download a single movie, a single episode, or a whole season, and optionally auto-delete watched episodes.

## Roadmap

- **Phase 0 (Done):** Project plan, Obsidian vault architecture docs, git repository setup, and `swarm-status-sync` skill.
- **Phase 1 (Done):** Kotlin/Compose/Gradle scaffold, encrypted connection manager, FTP/FTPS + SFTP + WebDAV + Jellyfin REST connectors, remote browser, and selective download queue (movie / episode / whole season).
- **Phase 2 (Done):** Battery-first `WorkManager` scheduled sync engine, resumable `.part` transfers, free-space guard, atomic rename, and whole-season batch downloads.
- **Phase 3 (Done):** Built-in Jetpack Media3 player (hardware video + Jellyfin FFmpeg audio fallback, embedded/sidecar subtitles, local resume state, track/speed picker, AMOLED dark UI).
- **Phase 4 (Next):** Jellyfin watched-state sync-back and smart rules ("keep next N unwatched").
- **Phase 5:** Battery profiling (Battery Historian / Perfetto), Doze verification, and signed release APK.

## Download & Install (v0.3.3)

**Public repository & GitHub Releases (recommended for any computer or phone):**  
https://github.com/blaz040/OfflinePlayer/releases

### Android APK (with In-App Auto-Updater)
Signed, R8-minified release APK (**12 MB**, Android 8.0+ / API 26+, includes `libffmpegJNI.so` for all 4 ABIs):

- **Latest Release / Auto-Update:** https://github.com/blaz040/OfflinePlayer/releases/latest
- **Nextcloud (phone sync):** `Apps/OfflinePlayer-v0.3.3.apk`
- **Local repo release folder:** `releases/OfflinePlayer-v0.3.3.apk` (gitignored)
- **GitHub Actions CI:** `.github/workflows/build-apk.yml` automatically signs every build with the repo's release keystore secrets, uploads it as an Actions Artifact, and publishes `OfflinePlayer-v<version>.apk` + `update-manifest.json` to `ci-latest` (on `master` push) and `v*` releases (on tags).
- **In-app updates:** Shows the installed version in **Library** and **Sync -> App Version & Updates**, checks GitHub automatically (max once every 12h), and downloads/installs updates in place with optional auto-download.

```bash
adb install -r releases/OfflinePlayer-v0.3.3.apk
```

### Desktop — Linux (x64, with In-App Updater)
One-command install / update (**no Java required**, self-contained bundle with launcher entry & icon):

```bash
curl -fsSL https://raw.githubusercontent.com/blaz040/OfflinePlayer/master/scripts/install-linux.sh | bash
```

Uninstall (preserves your config & downloaded videos):

```bash
curl -fsSL https://raw.githubusercontent.com/blaz040/OfflinePlayer/master/scripts/install-linux.sh | bash -s -- --uninstall
```

Manual download options:
- **GitHub Releases (`.tar.gz` / `.deb`):** https://github.com/blaz040/OfflinePlayer/releases/latest
- **Nextcloud:** `Apps/OfflinePlayer-v0.3.3-linux-x64.tar.gz`
- **In-app updates:** Shows `v0.3.3` in the navigation rail and **Sync -> App Version & Updates**, checks GitHub Releases automatically (max once every 12h), extracts the `.tar.gz` update, atomically swaps the user install directory, and relaunches (or opens the folder for system `.deb` installs).
- **Playback:** automatically uses `mpv` (with sidecar subtitles) → `vlc` → `xdg-open`, and streams remote FTP/SFTP/WebDAV/Jellyfin items through a `127.0.0.1` HTTP Range proxy (`LocalRangeStreamProxy`)

### Desktop — Windows (x64, with In-App Updater)
- **GitHub Releases (`.msi` installer / portable `.zip`):** https://github.com/blaz040/OfflinePlayer/releases/latest
- **Nextcloud (previous portable ZIP):** `Apps/OfflinePlayer-v0.2.0-windows-x64.zip`
- **In-app updates:** Checks GitHub Releases (max once every 12h), downloads the `.msi` installer (or portable `.zip` fallback), and launches `msiexec /i` cleanly on **Install & Quit**.
- **GitHub Actions CI:** `.github/workflows/build-desktop.yml` builds native Linux `.deb`/`.tar.gz` and Windows `.msi`/`.zip` on every push to `master` or `v*` tag

## Build & Test

Requires **JDK 17+** and **Android SDK 35** (`local.properties` with `sdk.dir=/path/to/Android/Sdk`):

```bash
./gradlew :core:model:test :core:protocols:test :core:sync:testDebugUnitTest :app:assembleRelease :app:assembleDebug
```

Debug APK output: `app/build/outputs/apk/debug/app-debug.apk`  
Release APK output: `app/build/outputs/apk/release/app-release.apk` (uses `~/.config/offlineplayer/signing.properties` or `OFFLINEPLAYER_KEYSTORE_*` env vars when present; falls back to debug signing otherwise).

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
