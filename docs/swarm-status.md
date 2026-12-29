---
updated: 2026-12-29T12:33:00Z
machine: pharloom
branch: master
commit: f0bd95e
overall_status: done
active_phase: Release v0.1.0 Built, Signed, Tested & Delivered
---

# Swarm Status

## Current Goal

Ship a production-grade, R8-minified, signed, downloadable Android APK (`OfflinePlayer-v0.1.0.apk`) covering FTP/FTPS, SFTP (with Android BouncyCastle/EdDSA fix), WebDAV, and native Jellyfin REST API (direct raw downloads, external subtitles, watched sync-back), battery-first `WorkManager` sync, and a lightweight Media3 player with FFmpeg audio decoding.

## Next Exact Step

Install `OfflinePlayer-v0.1.0.apk` on your Android phone (from Nextcloud `Apps/OfflinePlayer-v0.1.0.apk` or `releases/OfflinePlayer-v0.1.0.apk`), connect your FTP/SFTP/WebDAV or Jellyfin server, and verify live downloads & playback. Optional next phase: smart "keep next N unwatched" rule and Perfetto/Battery Historian Doze profiling.

## Agent Swarm Status

| Agent / Role | Model | Status | Branch / Worktree | Owned Files | Current Task | Last Checkpoint | Next Action |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| planning-coordinator | Gemini Neon (High) | done | master | `README.md`, `AGENT.md`, `docs/swarm-status.md`, `.agents/skills/swarm-status-sync/`, Obsidian `App plans/OfflinePlayer/` | Architecture plan, vault docs, and swarm-status-sync skill | `1cf9d73` | Done |
| android-scaffold | Gemini Neon (High) | done | master | `settings.gradle.kts`, `build.gradle.kts`, `gradle/`, `gradlew`, `:core:model`, `:core:database` | Kotlin 2.1 / AGP 8.7.3 / Compose / Hilt / Room / EncryptedSharedPreferences scaffold | `f0bd95e` | Done |
| protocol-connectors | Gemini Neon (High) | done | master | `:core:protocols` | Unified `MediaSourceProvider`, FTP/FTPS, SFTP (BouncyCastle + EdDSA), WebDAV, Jellyfin REST API (raw downloads, external subs, `markPlayed`), parser + 8 unit tests | 8/8 tests pass | Done |
| sync-engine | Gemini Neon (High) | done | master | `:core:sync` | Battery-first `WorkManager` scheduler, `ResumableDownloader`, `DownloadQueueManager`, `SyncWorker` (incl. Jellyfin watched sync-back) + 5 unit tests | 5/5 tests pass | Done |
| media-player | Gemini Neon (High) | done | master | `:core:player`, `:app` UI | Media3 + Jellyfin FFmpeg audio (`libffmpegJNI.so` all 4 ABIs), adaptive launcher icon, edit server, browse badges/search/expandable series, grouped library, immersive fullscreen + PiP | `OfflinePlayer-v0.1.0.apk` (12 MB, v2 signed) | Done |
| release-engineer | Gemini Neon (High) | done | master | `app/build.gradle.kts`, `app/proguard-rules.pro`, `.github/workflows/build-apk.yml` | Local release keystore (`~/.config/offlineplayer/`), R8 minify + resource shrink, v2 APK verification, Nextcloud delivery, GitHub Actions CI | Delivered to `NextCloud/Apps/` | Done |

## Completed Milestones

- [x] Phase 0: Repository plan, Obsidian vault docs, `swarm-status-sync` skill (`1cf9d73`)
- [x] Phase 1–3: Multi-module Android app with FTP/FTPS, SFTP, WebDAV, Jellyfin REST, `WorkManager` sync, Media3 + FFmpeg audio (`f0bd95e`)
- [x] Production Hardening & Release v0.1.0:
  - Fixed Android `sshj` runtime crypto via bundled `bcprov-jdk18on` + `eddsa` (`CryptoProviderSetup`)
  - Added Jellyfin external subtitle extraction/download, clean `fileNameHint`, and `markPlayed` watched sync-back
  - Added R8/ProGuard keep rules for FFmpeg audio renderer, `sshj`, BouncyCastle, and `kotlinx.serialization`
  - Added custom adaptive teal/AMOLED launcher icon, edit-server flow, browse search/badges/expandable series, grouped library with Continue Watching, immersive fullscreen + PiP + `ON_STOP` battery pause
  - Seeded default battery-first `SyncPolicy` on first launch and added Android 13+ notification permission request
  - Added `.github/workflows/build-apk.yml` for automated APK artifact builds
  - **13/13 unit tests passed** (`CryptoProviderSetupTest`, `JellyfinSourceProviderTest`, `MediaCatalogParserTest`, `WebDavSourceProviderTest`, `ResumableDownloaderTest`)
  - **Signed R8 release APK verified (v2 signature, `libffmpegJNI.so` for 4 ABIs, 12 MB):**
    - `/data/hdd/NextCloud/Apps/OfflinePlayer-v0.1.0.apk`
    - `releases/OfflinePlayer-v0.1.0.apk`

## Open Blockers and Decisions

- **Git push pending:** Earlier `git push origin master` permission was denied, so commits are local-only on `master`. Push manually when ready (which will also trigger the GitHub Actions APK workflow).
- **Local release keystore:** Stored outside git at `~/.config/offlineplayer/release.keystore` (keep backed up if you want seamless in-place APK upgrades later).

## Resume Checklist

1. `git pull --ff-only` (after pushing local commits)
2. Read `docs/swarm-status.md` and `AGENT.md`.
3. Install `OfflinePlayer-v0.1.0.apk` on a real phone to test live servers & battery usage.
4. Continue from `## Next Exact Step`.
