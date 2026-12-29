# Agent Instructions — OfflinePlayer

## Repository & Vault Locations

- **Git repo:** `https://github.com/blaz040/OfflinePlayer.git` (local workspace: `/home/hornet/Projects/offlinePlayer`)
- **Obsidian vault docs (Nextcloud-synced):** `/data/hdd/NextCloud/Notes/App plans/OfflinePlayer/`
  - Main plan: `OfflinePlayer Plan.md`
  - Follow the vault's Obsidian Markdown conventions (YAML frontmatter `type`/`updated`, `cssclasses: [wide-diagrams]` for Mermaid diagrams, tall `flowchart TB` diagrams, headings without `:` `#` `|` `^`, and `[[wikilinks]]`).

## Core Architectural Constraints

1. **Battery life is priority #1:** Never introduce persistent background polling or wakelock-heavy services. Use `WorkManager` with unmetered/charging/battery-not-low constraints and a `dataSync` foreground service only while bytes are actively transferring.
2. **Zero server-side transcoding:** The user's Jellyfin server has no GPU. Always pull original raw files via FTP/FTPS, SFTP, WebDAV, or Jellyfin REST `GET /Items/{itemId}/Download` (`Range` header resume) and decode client-side via Media3 hardware `MediaCodec` + FFmpeg audio fallback.
3. **Phase 1 protocol focus:** FTP/FTPS (`commons-net`), SFTP (`sshj`), and WebDAV (`sardine-android` / OkHttp) behind a unified `MediaSourceProvider` interface.
4. **No secrets in git or docs:** Store server credentials strictly in Android Keystore / EncryptedSharedPreferences on-device.

## Swarm Status & Cross-Machine Continuity

Use the workspace skill `.agents/skills/swarm-status-sync/SKILL.md` to checkpoint agent progress into `docs/swarm-status.md` and push it to git after every milestone, before pauses, or before switching computers.
