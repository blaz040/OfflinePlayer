package com.offlineplayer.core.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.offlineplayer.core.model.SyncPolicy
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SyncScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val workManager: WorkManager
        get() = WorkManager.getInstance(context)

    fun applyPolicy(policy: SyncPolicy) {
        if (!policy.enabled) {
            workManager.cancelUniqueWork(PERIODIC_SYNC_WORK)
            return
        }
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (policy.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .setRequiresCharging(policy.chargingOnly)
            .setRequiresBatteryNotLow(policy.batteryNotLow)
            .setRequiresDeviceIdle(policy.deviceIdleOnly)
            .setRequiresStorageNotLow(true)
            .build()

        val interval = policy.intervalHours.coerceAtLeast(1L)
        val request = PeriodicWorkRequestBuilder<SyncWorker>(interval, TimeUnit.HOURS)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .build()

        workManager.enqueueUniquePeriodicWork(
            PERIODIC_SYNC_WORK,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }

    fun triggerImmediateSync(wifiOnly: Boolean = false) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()

        workManager.enqueueUniqueWork(
            IMMEDIATE_SYNC_WORK,
            ExistingWorkPolicy.KEEP,
            request,
        )
    }

    companion object {
        const val PERIODIC_SYNC_WORK = "offlineplayer_periodic_sync"
        const val IMMEDIATE_SYNC_WORK = "offlineplayer_immediate_sync"
        const val SYNC_NOTIFICATION_CHANNEL = "offlineplayer_sync"
        const val SYNC_NOTIFICATION_ID = 4101

        const val EXTRA_TARGET_TAB = "com.offlineplayer.EXTRA_TARGET_TAB"
        const val EXTRA_PLAY_MEDIA_KEY = "com.offlineplayer.EXTRA_PLAY_MEDIA_KEY"
        const val TAB_DOWNLOADS = "downloads"
        const val TAB_LIBRARY = "library"
    }
}
