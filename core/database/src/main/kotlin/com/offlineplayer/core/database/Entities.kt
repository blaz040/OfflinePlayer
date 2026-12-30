package com.offlineplayer.core.database

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.offlineplayer.core.model.DownloadStatus
import com.offlineplayer.core.model.DownloadTask
import com.offlineplayer.core.model.LocalMediaItem
import com.offlineplayer.core.model.MediaType
import com.offlineplayer.core.model.ProtocolType
import com.offlineplayer.core.model.ServerConfig
import com.offlineplayer.core.model.SubtitleSidecar
import com.offlineplayer.core.model.SyncPolicy
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val dbJson = Json { ignoreUnknownKeys = true }

@Entity(tableName = "servers")
data class ServerEntity(
    @PrimaryKey val id: String,
    val name: String,
    val protocol: String,
    val host: String,
    val port: Int,
    val basePath: String,
    val username: String,
    val useTls: Boolean,
    val hostKeyFingerprint: String?,
    val credentialRef: String,
    val jellyfinUserId: String?,
) {
    fun toModel(): ServerConfig = ServerConfig(
        id = id,
        name = name,
        protocol = ProtocolType.valueOf(protocol),
        host = host,
        port = port,
        basePath = basePath,
        username = username,
        useTls = useTls,
        hostKeyFingerprint = hostKeyFingerprint,
        credentialRef = credentialRef,
        jellyfinUserId = jellyfinUserId,
    )

    companion object {
        fun fromModel(model: ServerConfig): ServerEntity = ServerEntity(
            id = model.id,
            name = model.name,
            protocol = model.protocol.name,
            host = model.host,
            port = model.port,
            basePath = model.basePath,
            username = model.username,
            useTls = model.useTls,
            hostKeyFingerprint = model.hostKeyFingerprint,
            credentialRef = model.credentialRef,
            jellyfinUserId = model.jellyfinUserId,
        )
    }
}

@Entity(tableName = "download_tasks")
data class DownloadTaskEntity(
    @PrimaryKey val id: String,
    val serverId: String,
    val mediaKey: String,
    val title: String,
    val subtitle: String?,
    val mediaType: String,
    val seriesTitle: String?,
    val seasonNumber: Int?,
    val episodeNumber: Int?,
    val overview: String?,
    val remotePath: String,
    val remoteItemId: String?,
    val fileNameHint: String? = null,
    val totalBytes: Long,
    val downloadedBytes: Long,
    val remoteEtag: String?,
    val remoteModifiedEpochMs: Long,
    val partPath: String,
    val finalPath: String,
    val sidecarsJson: String,
    val status: String,
    val retryCount: Int,
    val lastError: String?,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
) {
    fun toModel(): DownloadTask {
        val sidecars = runCatching {
            dbJson.decodeFromString<List<SubtitleSidecar>>(sidecarsJson)
        }.getOrDefault(emptyList())
        return DownloadTask(
            id = id,
            serverId = serverId,
            mediaKey = mediaKey,
            title = title,
            subtitle = subtitle,
            mediaType = MediaType.valueOf(mediaType),
            seriesTitle = seriesTitle,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            overview = overview,
            remotePath = remotePath,
            remoteItemId = remoteItemId,
            fileNameHint = fileNameHint,
            totalBytes = totalBytes,
            downloadedBytes = downloadedBytes,
            remoteEtag = remoteEtag,
            remoteModifiedEpochMs = remoteModifiedEpochMs,
            partPath = partPath,
            finalPath = finalPath,
            sidecarRemotePaths = sidecars,
            status = DownloadStatus.valueOf(status),
            retryCount = retryCount,
            lastError = lastError,
            createdAtEpochMs = createdAtEpochMs,
            updatedAtEpochMs = updatedAtEpochMs,
        )
    }

    companion object {
        fun fromModel(model: DownloadTask): DownloadTaskEntity = DownloadTaskEntity(
            id = model.id,
            serverId = model.serverId,
            mediaKey = model.mediaKey,
            title = model.title,
            subtitle = model.subtitle,
            mediaType = model.mediaType.name,
            seriesTitle = model.seriesTitle,
            seasonNumber = model.seasonNumber,
            episodeNumber = model.episodeNumber,
            overview = model.overview,
            remotePath = model.remotePath,
            remoteItemId = model.remoteItemId,
            fileNameHint = model.fileNameHint,
            totalBytes = model.totalBytes,
            downloadedBytes = model.downloadedBytes,
            remoteEtag = model.remoteEtag,
            remoteModifiedEpochMs = model.remoteModifiedEpochMs,
            partPath = model.partPath,
            finalPath = model.finalPath,
            sidecarsJson = dbJson.encodeToString(model.sidecarRemotePaths),
            status = model.status.name,
            retryCount = model.retryCount,
            lastError = model.lastError,
            createdAtEpochMs = model.createdAtEpochMs,
            updatedAtEpochMs = model.updatedAtEpochMs,
        )
    }
}

@Entity(tableName = "sync_policy")
data class SyncPolicyEntity(
    @PrimaryKey val id: Int = 1,
    val enabled: Boolean,
    val intervalHours: Long,
    val wifiOnly: Boolean,
    val chargingOnly: Boolean,
    val batteryNotLow: Boolean,
    val deviceIdleOnly: Boolean,
    val minFreeSpaceMb: Long,
    val autoDeleteWatched: Boolean,
    val keepNextUnwatchedCount: Int,
    val downloadTreeUri: String? = null,
    val autoCheckUpdates: Boolean = true,
    val autoDownloadUpdates: Boolean = false,
) {
    fun toModel(): SyncPolicy = SyncPolicy(
        enabled = enabled,
        intervalHours = intervalHours,
        wifiOnly = wifiOnly,
        chargingOnly = chargingOnly,
        batteryNotLow = batteryNotLow,
        deviceIdleOnly = deviceIdleOnly,
        minFreeSpaceMb = minFreeSpaceMb,
        autoDeleteWatched = autoDeleteWatched,
        keepNextUnwatchedCount = keepNextUnwatchedCount,
        downloadTreeUri = downloadTreeUri,
        autoCheckUpdates = autoCheckUpdates,
        autoDownloadUpdates = autoDownloadUpdates,
    )

    companion object {
        fun fromModel(model: SyncPolicy): SyncPolicyEntity = SyncPolicyEntity(
            id = 1,
            enabled = model.enabled,
            intervalHours = model.intervalHours,
            wifiOnly = model.wifiOnly,
            chargingOnly = model.chargingOnly,
            batteryNotLow = model.batteryNotLow,
            deviceIdleOnly = model.deviceIdleOnly,
            minFreeSpaceMb = model.minFreeSpaceMb,
            autoDeleteWatched = model.autoDeleteWatched,
            keepNextUnwatchedCount = model.keepNextUnwatchedCount,
            downloadTreeUri = model.downloadTreeUri,
            autoCheckUpdates = model.autoCheckUpdates,
            autoDownloadUpdates = model.autoDownloadUpdates,
        )
    }
}

@Entity(tableName = "local_media")
data class LocalMediaEntity(
    @PrimaryKey val mediaKey: String,
    val serverId: String,
    val mediaType: String,
    val title: String,
    val seriesTitle: String?,
    val seasonNumber: Int?,
    val episodeNumber: Int?,
    val overview: String?,
    val localFilePath: String,
    val subtitlePathsJson: String,
    val sizeBytes: Long,
    val downloadedAtEpochMs: Long,
    val remoteItemId: String? = null,
) {
    fun toModel(progress: PlaybackProgressEntity?): LocalMediaItem {
        val subs = runCatching {
            dbJson.decodeFromString<List<String>>(subtitlePathsJson)
        }.getOrDefault(emptyList())
        return LocalMediaItem(
            mediaKey = mediaKey,
            serverId = serverId,
            mediaType = MediaType.valueOf(mediaType),
            title = title,
            seriesTitle = seriesTitle,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            overview = overview,
            localFilePath = localFilePath,
            subtitlePaths = subs,
            sizeBytes = sizeBytes,
            downloadedAtEpochMs = downloadedAtEpochMs,
            positionMs = progress?.positionMs ?: 0L,
            durationMs = progress?.durationMs ?: 0L,
            watched = progress?.watched ?: false,
            remoteItemId = remoteItemId,
        )
    }
}

@Entity(tableName = "playback_progress")
data class PlaybackProgressEntity(
    @PrimaryKey val mediaKey: String,
    val positionMs: Long,
    val durationMs: Long,
    val watched: Boolean,
    val updatedAtEpochMs: Long,
    val syncedToServer: Boolean = false,
)
