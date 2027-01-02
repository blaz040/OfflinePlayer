package com.offlineplayer.core.sync

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.offlineplayer.core.database.CredentialStore
import com.offlineplayer.core.database.DownloadDao
import com.offlineplayer.core.database.LocalMediaDao
import com.offlineplayer.core.database.LocalMediaEntity
import com.offlineplayer.core.database.PlaybackDao
import com.offlineplayer.core.database.ServerDao
import com.offlineplayer.core.database.SyncPolicyDao
import com.offlineplayer.core.model.DownloadStatus
import com.offlineplayer.core.model.ProtocolType
import com.offlineplayer.core.model.SyncPolicy
import com.offlineplayer.core.protocols.MediaSourceFactory
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

@HiltWorker
class SyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val serverDao: ServerDao,
    private val downloadDao: DownloadDao,
    private val localMediaDao: LocalMediaDao,
    private val playbackDao: PlaybackDao,
    private val syncPolicyDao: SyncPolicyDao,
    private val credentialStore: CredentialStore,
    private val downloader: ResumableDownloader,
) : CoroutineWorker(appContext, params) {

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun doWork(): Result {
        val policy = syncPolicyDao.get()?.toModel() ?: SyncPolicy()
        syncWatchedToJellyfin()
        if (policy.autoDeleteWatched) {
            cleanupWatched()
        }

        val queue = downloadDao.getRunnable()
        // Exit immediately with zero foreground notification when nothing is queued (battery-first).
        if (queue.isEmpty()) return Result.success()

        setForeground(createForegroundInfo("Preparing offline sync (${queue.size} item${if (queue.size == 1) "" else "s"})"))

        var shouldRetry = false
        for ((index, entity) in queue.withIndex()) {
            val fresh = downloadDao.getById(entity.id) ?: continue
            if (fresh.status == DownloadStatus.PAUSED.name || fresh.status == DownloadStatus.CANCELLED.name) {
                continue
            }

            val serverEntity = serverDao.getById(fresh.serverId)
            if (serverEntity == null) {
                downloadDao.recordFailure(fresh.id, DownloadStatus.FAILED.name, "Server removed")
                continue
            }

            val task = fresh.toModel()
            val resolvedTitle = task.displayTitle
            downloadDao.updateStatus(task.id, DownloadStatus.DOWNLOADING.name)
            setForeground(createForegroundInfo("Downloading $resolvedTitle (${index + 1}/${queue.size})", 0, 100))

            val server = serverEntity.toModel()
            val credentials = credentialStore.get(server.credentialRef)
            val provider = MediaSourceFactory.create(server, credentials)

            val customSave: (suspend (String, String, File) -> String)? =
                policy.downloadTreeUri?.takeIf { it.isNotBlank() }?.let { treeUri ->
                    { fileName, mimeType, sourceFile ->
                        SafStorageHelper.saveFileToTree(applicationContext, treeUri, fileName, mimeType, sourceFile)
                    }
                }

            try {
                val outcome = downloader.download(
                    provider = provider,
                    task = task,
                    minFreeSpaceMb = policy.minFreeSpaceMb,
                    customSaveAction = customSave,
                    onProgress = { downloaded, total ->
                        downloadDao.updateProgress(task.id, downloaded, total)
                        if (total > 0L) {
                            val pct = ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                            setForeground(createForegroundInfo("Downloading $resolvedTitle", pct, 100))
                        }
                    },
                )
                localMediaDao.upsert(
                    LocalMediaEntity(
                        mediaKey = task.mediaKey,
                        serverId = task.serverId,
                        mediaType = task.mediaType.name,
                        title = resolvedTitle,
                        seriesTitle = task.seriesTitle,
                        seasonNumber = task.seasonNumber,
                        episodeNumber = task.episodeNumber,
                        overview = task.overview,
                        localFilePath = outcome.finalFilePath,
                        subtitlePathsJson = json.encodeToString(outcome.subtitleLocalPaths),
                        sizeBytes = outcome.totalBytes,
                        downloadedAtEpochMs = System.currentTimeMillis(),
                        remoteItemId = task.remoteItemId,
                    )
                )
                downloadDao.deleteById(task.id)
                postCompletedNotification(resolvedTitle, task.mediaKey)
            } catch (ex: IOException) {
                val status = if (task.retryCount >= MAX_RETRIES) DownloadStatus.FAILED else DownloadStatus.QUEUED
                downloadDao.recordFailure(task.id, status.name, ex.message ?: "Network or storage error")
                if (status == DownloadStatus.QUEUED) shouldRetry = true
            } catch (ex: Throwable) {
                downloadDao.recordFailure(task.id, DownloadStatus.FAILED.name, ex.message ?: "Download failed")
            } finally {
                runCatching { provider.close() }
            }
        }

        return if (shouldRetry) Result.retry() else Result.success()
    }

    private suspend fun syncWatchedToJellyfin() {
        val unsynced = playbackDao.getUnsyncedWatched()
        if (unsynced.isEmpty()) return
        for (progress in unsynced) {
            val local = localMediaDao.getByMediaKey(progress.mediaKey) ?: continue
            val itemId = local.remoteItemId ?: continue
            val serverEntity = serverDao.getById(local.serverId) ?: continue
            val server = serverEntity.toModel()
            if (server.protocol != ProtocolType.JELLYFIN) continue
            val creds = credentialStore.get(server.credentialRef)
            val provider = MediaSourceFactory.create(server, creds)
            runCatching {
                if (provider.markPlayed(itemId)) {
                    playbackDao.markSyncedToServer(progress.mediaKey)
                }
            }
            runCatching { provider.close() }
        }
    }

    private suspend fun cleanupWatched() {
        for (watched in playbackDao.getWatched()) {
            val local = localMediaDao.getByMediaKey(watched.mediaKey) ?: continue
            SafStorageHelper.deletePathOrUri(applicationContext, local.localFilePath)
            local.toModel(null).subtitlePaths.forEach { path ->
                SafStorageHelper.deletePathOrUri(applicationContext, path)
            }
            localMediaDao.deleteByMediaKey(watched.mediaKey)
        }
    }

    private fun buildOpenAppPendingIntent(
        requestCode: Int,
        targetTab: String? = null,
        playMediaKey: String? = null,
    ): PendingIntent? {
        val launchIntent = applicationContext.packageManager
            .getLaunchIntentForPackage(applicationContext.packageName)
            ?: return null
        launchIntent.flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        if (targetTab != null) launchIntent.putExtra(SyncScheduler.EXTRA_TARGET_TAB, targetTab)
        if (playMediaKey != null) launchIntent.putExtra(SyncScheduler.EXTRA_PLAY_MEDIA_KEY, playMediaKey)
        return PendingIntent.getActivity(
            applicationContext,
            requestCode,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun postCompletedNotification(title: String, mediaKey: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val notification = NotificationCompat.Builder(applicationContext, SyncScheduler.SYNC_NOTIFICATION_CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("Downloaded: $title")
            .setContentText("Tap to watch offline")
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(buildOpenAppPendingIntent(mediaKey.hashCode(), playMediaKey = mediaKey))
            .build()
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        manager?.notify(mediaKey.hashCode(), notification)
    }

    private fun createForegroundInfo(text: String, progress: Int = 0, max: Int = 0): ForegroundInfo {
        val notification = NotificationCompat.Builder(applicationContext, SyncScheduler.SYNC_NOTIFICATION_CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("OfflinePlayer Sync")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(buildOpenAppPendingIntent(SyncScheduler.SYNC_NOTIFICATION_ID, targetTab = SyncScheduler.TAB_DOWNLOADS))
            .apply {
                if (max > 0) setProgress(max, progress, false) else setProgress(0, 0, true)
            }
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                SyncScheduler.SYNC_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            ForegroundInfo(SyncScheduler.SYNC_NOTIFICATION_ID, notification)
        }
    }

    private companion object {
        const val MAX_RETRIES = 3
    }
}
