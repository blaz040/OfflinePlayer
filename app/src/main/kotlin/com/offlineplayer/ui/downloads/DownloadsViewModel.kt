package com.offlineplayer.ui.downloads

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.offlineplayer.core.database.DownloadDao
import com.offlineplayer.core.database.SyncPolicyDao
import com.offlineplayer.core.database.SyncPolicyEntity
import com.offlineplayer.core.model.DownloadStatus
import com.offlineplayer.core.model.DownloadTask
import com.offlineplayer.core.model.SyncPolicy
import com.offlineplayer.core.sync.DownloadQueueManager
import com.offlineplayer.core.sync.SyncScheduler
import com.offlineplayer.update.AppUpdater
import com.offlineplayer.update.ReleaseUpdateInfo
import com.offlineplayer.update.UpdateState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

@HiltViewModel
class DownloadsViewModel @Inject constructor(
    downloadDao: DownloadDao,
    private val syncPolicyDao: SyncPolicyDao,
    private val queueManager: DownloadQueueManager,
    private val syncScheduler: SyncScheduler,
    private val appUpdater: AppUpdater,
) : ViewModel() {

    val tasks: StateFlow<List<DownloadTask>> = downloadDao.observeAll()
        .map { list -> list.map { it.toModel() }.filter { it.status != DownloadStatus.COMPLETED } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val policy: StateFlow<SyncPolicy> = syncPolicyDao.observe()
        .map { it?.toModel() ?: SyncPolicy() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SyncPolicy())

    val updateState: StateFlow<UpdateState> = appUpdater.state
    val currentVersionName: String = appUpdater.currentVersionName
    val currentVersionCode: Int = appUpdater.currentVersionCode

    fun updatePolicy(updated: SyncPolicy) {
        viewModelScope.launch {
            syncPolicyDao.upsert(SyncPolicyEntity.fromModel(updated))
            syncScheduler.applyPolicy(updated)
        }
    }

    fun checkForUpdates() {
        viewModelScope.launch {
            appUpdater.checkForUpdate(autoDownload = policy.value.autoDownloadUpdates)
        }
    }

    fun downloadUpdate(info: ReleaseUpdateInfo) {
        viewModelScope.launch {
            appUpdater.downloadAndInstall(info)
        }
    }

    fun retryInstall(info: ReleaseUpdateInfo, apkFile: File) {
        appUpdater.triggerInstall(info, apkFile)
    }

    fun syncNow() {
        syncScheduler.triggerImmediateSync(wifiOnly = false)
    }

    fun pause(taskId: String) = viewModelScope.launch { queueManager.pause(taskId) }
    fun resume(taskId: String) = viewModelScope.launch { queueManager.resume(taskId) }
    fun cancel(taskId: String) = viewModelScope.launch { queueManager.cancel(taskId) }
    fun cleanupWatched() = viewModelScope.launch { queueManager.cleanupWatchedMedia() }
}
