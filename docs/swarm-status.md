---
updated: 2026-12-29T12:03:00Z
machine: pharloom
branch: master
commit: 1cf9d73
overall_status: in-progress
active_phase: Phase 1-3 Complete (APK builds & tests pass) -> Ready for Phase 4-5
---

# Swarm Status

## Current Goal

Deliver a compiling, tested multi-module Android app (OfflinePlayer) covering FTP/FTPS, SFTP, WebDAV, and direct Jellyfin REST downloads, battery-first `WorkManager` scheduled sync with resumable `.part` transfers, and a lightweight client-side Media3 player with FFmpeg audio fallback.

## Next Exact Step

Install `app/build/outputs/apk/debug/app-debug.apk` on a real Android device/emulator to verify live FTP/SFTP/WebDAV/Jellyfin downloads and playback, then implement **Phase 4** (Jellyfin watched-state sync-back + "keep next N unwatched" smart rule) and **Phase 5** (Perfetto/Battery Historian Doze profiling).

## Agent Swarm Status

| Agent / Role | Model | Status | Branch / Worktree | Owned Files | Current Task | Last Checkpoint | Next Action |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| planning-coordinator | Gemini Neon (High) | done | master | `README.md`, `AGENT.md`, `docs/swarm-status.md`, `.agents/skills/swarm-status-sync/`, Obsidian `App plans/OfflinePlayer/` | Architecture plan, vault docs, and swarm-status-sync skill | `1cf9d73` | Done |
| android-scaffold | Gemini Neon (High) | done | master | `settings.gradle.kts`, `build.gradle.kts`, `gradle/`, `gradlew`, `:core:model`, `:core:database` | Kotlin 2.1 / AGP 8.7.3 / Compose / Hilt / Room / EncryptedSharedPreferences scaffold | `BUILD SUCCESSFUL` | Done |
| protocol-connectors | Gemini Neon (High) | done | master | `:core:protocols` | `MediaSourceProvider`, FTP/FTPS, SFTP, WebDAV, Jellyfin REST API, catalog/`.nfo` parser + 6 unit tests | 6/6 tests pass | Add integration tests against real FTP/SFTP servers |
| sync-engine | Gemini Neon (High) | done | master | `:core:sync` | `WorkManager` battery-first scheduler, `ResumableDownloader`, `DownloadQueueManager`, `SyncWorker` | Compiled in debug APK | Implement "keep next N unwatched" smart rule |
| media-player | Gemini Neon (High) | done | master | `:core:player`, `:app` UI | Jetpack Media3 + Jellyfin FFmpeg audio decoder, AMOLED dark Compose UI (Library, Browse, Sync, Servers, Player) | `app-debug.apk` (32 MB) built | Device testing + PiP controls polish |

## Completed Milestones

- [x] Phase 0: Repository plan, Obsidian vault docs, `swarm-status-sync` skill (`1cf9d73`)
- [x] Phase 1: Multi-module Gradle scaffold, Room + Android Keystore credential store, `MediaSourceProvider` for FTP/FTPS, SFTP, WebDAV, and Jellyfin REST API (zero plugin, zero transcoding), remote browser with 1-tap movie/episode/whole-season queue
- [x] Phase 2: Battery-first `WorkManager` scheduler (Wi-Fi/charging/battery-not-low/idle constraints), resumable `.part` downloader with free-space guard & atomic rename, `dataSync` foreground service strictly during active transfers
- [x] Phase 3: Built-in Jetpack Media3 (ExoPlayer) + `org.jellyfin.media3:media3-ffmpeg-decoder:1.5.0+1` (`libffmpegJNI.so`), sidecar subtitles, resume position in Room, track/speed pickers, AMOLED dark theme
- [x] Toolchain installed in user-space (`temurin-17`, Gradle 8.9, Android SDK 35) and verified:
  - `./gradlew :core:protocols:test` — **6/6 passed** (`JellyfinSourceProviderTest`, `MediaCatalogParserTest`, `WebDavSourceProviderTest`)
  - `./gradlew :app:assembleDebug` — **BUILD SUCCESSFUL** (`app/build/outputs/apk/debug/app-debug.apk`, 32 MB)

## Open Blockers and Decisions

- **Git push pending:** Earlier `git push origin master` permission was denied, so commits are currently local-only on `master`. Push manually when ready.
- **Next enhancements (Phase 4–5):**
  - Jellyfin watched-state sync-back when online + "keep next N unwatched" auto-sync rule.
  - Real-device battery profiling under forced Doze (`adb shell dumpsys deviceidle force-idle`).
  - Optional `libmpv` evaluation only if complex ASS/PGS subtitles need it.

## Resume Checklist

1. `git pull --ff-only` (after pushing local commits)
2. Read `docs/swarm-status.md` and `AGENT.md`.
3. Ensure JDK 17+ and Android SDK 35 are configured (`local.properties` points to `sdk.dir`).
4. Run `./gradlew :core:model:test :core:protocols:test :app:assembleDebug`.
5. Continue from `## Next Exact Step`.
