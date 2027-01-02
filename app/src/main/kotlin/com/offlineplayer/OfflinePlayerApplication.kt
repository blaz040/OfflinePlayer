package com.offlineplayer

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.offlineplayer.core.database.CredentialStore
import com.offlineplayer.core.database.DownloadDao
import com.offlineplayer.core.database.LocalMediaDao
import com.offlineplayer.core.database.ServerDao
import com.offlineplayer.core.database.SyncPolicyDao
import com.offlineplayer.core.database.SyncPolicyEntity
import com.offlineplayer.core.model.LocalMediaItem
import com.offlineplayer.core.model.MediaType
import com.offlineplayer.core.model.SyncPolicy
import com.offlineplayer.core.protocols.CryptoProviderSetup
import com.offlineplayer.core.protocols.MediaSourceFactory
import com.offlineplayer.core.protocols.MediaSourceProvider
import com.offlineplayer.core.sync.SafStorageHelper
import com.offlineplayer.core.sync.SyncScheduler
import com.offlineplayer.update.AppUpdater
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class OfflinePlayerApplication : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var downloadDao: DownloadDao

    @Inject
    lateinit var localMediaDao: LocalMediaDao

    @Inject
    lateinit var serverDao: ServerDao

    @Inject
    lateinit var credentialStore: CredentialStore

    @Inject
    lateinit var syncPolicyDao: SyncPolicyDao

    @Inject
    lateinit var syncScheduler: SyncScheduler

    @Inject
    lateinit var appUpdater: AppUpdater

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        CryptoProviderSetup.ensureBouncyCastle()
        createSyncNotificationChannel()
        seedDefaultSyncPolicy()
    }

    private fun seedDefaultSyncPolicy() {
        appScope.launch {
            downloadDao.deleteCompleted()
            repairLegacyEpisodeTitles()
            val existing = syncPolicyDao.get()
            val policy = if (existing == null) {
                SyncPolicy().also { syncPolicyDao.upsert(SyncPolicyEntity.fromModel(it)) }
            } else {
                existing.toModel()
            }
            syncScheduler.applyPolicy(policy)
            if (policy.autoCheckUpdates) {
                appUpdater.checkIfDue(autoDownload = policy.autoDownloadUpdates)
            }
        }
    }

    private suspend fun repairLegacyEpisodeTitles() {
        runCatching {
            for (entity in downloadDao.getAll()) {
                val task = entity.toModel()
                val repaired = task.displayTitle
                if (repaired != task.title) {
                    downloadDao.updateTitle(task.id, repaired)
                }
            }
        }

        val providers = mutableMapOf<String, MediaSourceProvider?>()
        try {
            val allLocal = runCatching { localMediaDao.getAll() }.getOrDefault(emptyList())
            for (entity in allLocal) {
                val model = entity.toModel(null)
                if (model.mediaType != MediaType.EPISODE || !LocalMediaItem.isLegacyEpisodeTitle(model.title)) {
                    continue
                }
                val fileName = runCatching {
                    SafStorageHelper.resolveDisplayName(this@OfflinePlayerApplication, model.localFilePath)
                }.getOrNull()
                var repaired = model.withResolvedFileName(fileName)

                val remoteId = model.remoteItemId
                if (LocalMediaItem.isLegacyEpisodeTitle(repaired) && !remoteId.isNullOrBlank()) {
                    val provider = providers.getOrPut(model.serverId) {
                        runCatching {
                            val server = serverDao.getById(model.serverId)?.toModel() ?: return@runCatching null
                            val creds = credentialStore.get(server.credentialRef)
                            MediaSourceFactory.create(server, creds)
                        }.getOrNull()
                    }
                    val remoteName = provider?.let { p ->
                        runCatching { p.stat(remoteId)?.name }.getOrNull()
                    }
                    if (!remoteName.isNullOrBlank()) {
                        repaired = model.withResolvedEpisodeName(remoteName)
                    }
                }

                if (repaired != model.title) {
                    runCatching { localMediaDao.updateTitle(model.mediaKey, repaired) }
                }
            }
        } finally {
            providers.values.filterNotNull().forEach { provider ->
                runCatching { provider.close() }
            }
        }
    }

    private fun createSyncNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                SyncScheduler.SYNC_NOTIFICATION_CHANNEL,
                "Offline Sync",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Active media downloads only (no background polling)"
                setShowBadge(false)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }
}
