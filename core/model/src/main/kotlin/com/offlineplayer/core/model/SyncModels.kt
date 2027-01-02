package com.offlineplayer.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    PAUSED,
    COMPLETED,
    FAILED,
    CANCELLED,
}

@Serializable
data class DownloadTask(
    val id: String,
    val serverId: String,
    val mediaKey: String,
    val title: String,
    val subtitle: String? = null,
    val mediaType: MediaType,
    val seriesTitle: String? = null,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val overview: String? = null,
    val remotePath: String,
    val remoteItemId: String? = null,
    val fileNameHint: String? = null,
    val totalBytes: Long = -1L,
    val downloadedBytes: Long = 0L,
    val remoteEtag: String? = null,
    val remoteModifiedEpochMs: Long = 0L,
    val partPath: String,
    val finalPath: String,
    val sidecarRemotePaths: List<SubtitleSidecar> = emptyList(),
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val retryCount: Int = 0,
    val lastError: String? = null,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val updatedAtEpochMs: Long = System.currentTimeMillis(),
) {
    val progressFraction: Float
        get() = when {
            status == DownloadStatus.COMPLETED -> 1f
            totalBytes > 0L -> (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            else -> 0f
        }

    val displayTitle: String
        get() {
            if (mediaType != MediaType.EPISODE) return title
            val trimmedTitle = title.trim()
            val match = legacyEpisodeTitleRegex.matchEntire(trimmedTitle) ?: return title
            val prefix = match.groupValues[1].trim()
            val epNum = match.groupValues[3].toIntOrNull() ?: 0
            val candidate = subtitle?.trim()?.takeIf { it.isNotEmpty() }
                ?: fileNameHint
                    ?.replace('\\', '/')
                    ?.substringAfterLast('/')
                    ?.substringBeforeLast('.')
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                ?: return title
            if (trimmedTitle.contains(candidate, ignoreCase = true) || !hasExtraEpisodeTokens(candidate, prefix, trimmedTitle)) {
                return title
            }
            return if (epNum == 0) {
                if (prefix.isNotEmpty() && !candidate.contains(prefix, ignoreCase = true)) {
                    "$prefix · $candidate"
                } else {
                    candidate
                }
            } else {
                "$trimmedTitle · $candidate"
            }
        }

    private companion object {
        val legacyEpisodeTitleRegex = Regex("""^(.*?)\s*·\s*S(\d+)E(\d+)$""")
        val tokenRegex = Regex("""[a-z0-9]+""")
        val seasonEpTokenRegex = Regex("""^s\d+e\d+$""")

        fun hasExtraEpisodeTokens(candidate: String, prefix: String, existingTitle: String): Boolean {
            val knownTokens = tokenRegex.findAll("$prefix $existingTitle".lowercase())
                .map { it.value }
                .toSet()
            return tokenRegex.findAll(candidate.lowercase())
                .map { it.value }
                .filterNot { seasonEpTokenRegex.matches(it) }
                .any { it !in knownTokens }
        }
    }
}

@Serializable
data class SyncPolicy(
    val enabled: Boolean = true,
    val intervalHours: Long = 12L,
    val wifiOnly: Boolean = true,
    val chargingOnly: Boolean = true,
    val batteryNotLow: Boolean = true,
    val deviceIdleOnly: Boolean = false,
    val minFreeSpaceMb: Long = 2048L,
    val autoDeleteWatched: Boolean = false,
    val keepNextUnwatchedCount: Int = 3,
    val downloadTreeUri: String? = null,
    val autoCheckUpdates: Boolean = true,
    val autoDownloadUpdates: Boolean = false,
)
