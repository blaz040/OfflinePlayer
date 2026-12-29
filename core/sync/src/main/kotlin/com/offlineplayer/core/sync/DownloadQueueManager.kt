package com.offlineplayer.core.sync

import android.content.Context
import com.offlineplayer.core.database.DownloadDao
import com.offlineplayer.core.database.DownloadTaskEntity
import com.offlineplayer.core.database.LocalMediaDao
import com.offlineplayer.core.database.PlaybackDao
import com.offlineplayer.core.model.CatalogEpisode
import com.offlineplayer.core.model.CatalogMovie
import com.offlineplayer.core.model.CatalogSeason
import com.offlineplayer.core.model.DownloadStatus
import com.offlineplayer.core.model.DownloadTask
import com.offlineplayer.core.model.MediaType
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DownloadQueueManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val downloadDao: DownloadDao,
    private val localMediaDao: LocalMediaDao,
    private val playbackDao: PlaybackDao,
    private val storagePaths: StoragePaths,
    private val syncScheduler: SyncScheduler,
) {
    suspend fun enqueueMovie(
        serverId: String,
        movie: CatalogMovie,
        startImmediately: Boolean,
        wifiOnly: Boolean = true,
    ) = withContext(Dispatchers.IO) {
        if (downloadDao.getActiveByMediaKey(movie.mediaKey) != null) return@withContext
        val taskId = UUID.randomUUID().toString()
        val finalFile = storagePaths.targetFileFor(serverId, movie.mediaKey, movie.remotePath, movie.fileNameHint)
        val partFile = storagePaths.partFileFor(taskId)
        val task = DownloadTask(
            id = taskId,
            serverId = serverId,
            mediaKey = movie.mediaKey,
            title = movie.title,
            subtitle = movie.year?.toString(),
            mediaType = MediaType.MOVIE,
            overview = movie.overview,
            remotePath = movie.remotePath,
            remoteItemId = movie.remoteItemId,
            fileNameHint = movie.fileNameHint,
            totalBytes = movie.sizeBytes,
            remoteEtag = movie.etag,
            remoteModifiedEpochMs = movie.lastModifiedEpochMs,
            partPath = partFile.absolutePath,
            finalPath = finalFile.absolutePath,
            sidecarRemotePaths = movie.sidecars,
            status = DownloadStatus.QUEUED,
        )
        downloadDao.upsert(DownloadTaskEntity.fromModel(task))
        if (startImmediately) syncScheduler.triggerImmediateSync(wifiOnly = wifiOnly)
    }

    suspend fun enqueueEpisode(
        serverId: String,
        seriesTitle: String,
        episode: CatalogEpisode,
        startImmediately: Boolean,
        wifiOnly: Boolean = true,
    ) = withContext(Dispatchers.IO) {
        if (downloadDao.getActiveByMediaKey(episode.mediaKey) != null) return@withContext
        val task = buildEpisodeTask(serverId, seriesTitle, episode)
        downloadDao.upsert(DownloadTaskEntity.fromModel(task))
        if (startImmediately) syncScheduler.triggerImmediateSync(wifiOnly = wifiOnly)
    }

    suspend fun enqueueSeason(
        serverId: String,
        seriesTitle: String,
        season: CatalogSeason,
        startImmediately: Boolean,
        wifiOnly: Boolean = true,
    ): Int = withContext(Dispatchers.IO) {
        val entities = season.episodes.mapNotNull { ep ->
            if (downloadDao.getActiveByMediaKey(ep.mediaKey) != null) null
            else if (localMediaDao.getByMediaKey(ep.mediaKey) != null) null
            else DownloadTaskEntity.fromModel(buildEpisodeTask(serverId, seriesTitle, ep))
        }
        if (entities.isNotEmpty()) {
            downloadDao.upsertAll(entities)
            if (startImmediately) syncScheduler.triggerImmediateSync(wifiOnly = wifiOnly)
        }
        entities.size
    }

    private fun buildEpisodeTask(
        serverId: String,
        seriesTitle: String,
        ep: CatalogEpisode,
    ): DownloadTask {
        val taskId = UUID.randomUUID().toString()
        val finalFile = storagePaths.targetFileFor(serverId, ep.mediaKey, ep.remotePath, ep.fileNameHint)
        val partFile = storagePaths.partFileFor(taskId)
        val code = "S%02dE%02d".format(ep.seasonNumber, ep.episodeNumber)
        return DownloadTask(
            id = taskId,
            serverId = serverId,
            mediaKey = ep.mediaKey,
            title = "$seriesTitle · $code",
            subtitle = ep.title,
            mediaType = MediaType.EPISODE,
            seriesTitle = seriesTitle,
            seasonNumber = ep.seasonNumber,
            episodeNumber = ep.episodeNumber,
            overview = ep.overview,
            remotePath = ep.remotePath,
            remoteItemId = ep.remoteItemId,
            fileNameHint = ep.fileNameHint,
            totalBytes = ep.sizeBytes,
            remoteEtag = ep.etag,
            remoteModifiedEpochMs = ep.lastModifiedEpochMs,
            partPath = partFile.absolutePath,
            finalPath = finalFile.absolutePath,
            sidecarRemotePaths = ep.sidecars,
            status = DownloadStatus.QUEUED,
        )
    }

    suspend fun pause(taskId: String) = withContext(Dispatchers.IO) {
        downloadDao.updateStatus(taskId, DownloadStatus.PAUSED.name)
    }

    suspend fun resume(taskId: String, wifiOnly: Boolean = false) = withContext(Dispatchers.IO) {
        downloadDao.updateStatus(taskId, DownloadStatus.QUEUED.name)
        syncScheduler.triggerImmediateSync(wifiOnly = wifiOnly)
    }

    suspend fun cancel(taskId: String) = withContext(Dispatchers.IO) {
        val entity = downloadDao.getById(taskId)
        entity?.partPath?.let { runCatching { File(it).delete() } }
        downloadDao.deleteById(taskId)
    }

    suspend fun deleteLocalMedia(mediaKey: String) = withContext(Dispatchers.IO) {
        val local = localMediaDao.getByMediaKey(mediaKey)
        if (local != null) {
            SafStorageHelper.deletePathOrUri(context, local.localFilePath)
            local.toModel(null).subtitlePaths.forEach { path ->
                SafStorageHelper.deletePathOrUri(context, path)
            }
            localMediaDao.deleteByMediaKey(mediaKey)
        }
    }

    suspend fun cleanupWatchedMedia(): Int = withContext(Dispatchers.IO) {
        val watched = playbackDao.getWatched()
        var deleted = 0
        for (item in watched) {
            if (localMediaDao.getByMediaKey(item.mediaKey) != null) {
                deleteLocalMedia(item.mediaKey)
                deleted++
            }
        }
        deleted
    }
}
