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
