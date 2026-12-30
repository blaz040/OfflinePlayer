package com.offlineplayer

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.offlineplayer.core.database.DownloadDao
import com.offlineplayer.core.database.SyncPolicyDao
import com.offlineplayer.core.database.SyncPolicyEntity
import com.offlineplayer.core.model.SyncPolicy
import com.offlineplayer.core.protocols.CryptoProviderSetup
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
