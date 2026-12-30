package com.offlineplayer.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.offlineplayer.core.database.LocalMediaDao
import com.offlineplayer.core.database.PlaybackDao
import com.offlineplayer.core.database.PlaybackProgressEntity
import com.offlineplayer.core.model.LocalMediaItem
import com.offlineplayer.core.sync.DownloadQueueManager
import com.offlineplayer.update.AppUpdater
import com.offlineplayer.update.ReleaseUpdateInfo
import com.offlineplayer.update.UpdateState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class LibraryViewModel @Inject constructor(
    localMediaDao: LocalMediaDao,
    private val playbackDao: PlaybackDao,
    private val queueManager: DownloadQueueManager,
    private val appUpdater: AppUpdater,
) : ViewModel() {

    val appVersionLabel: String = "v${appUpdater.currentVersionName}"
    val updateState: StateFlow<UpdateState> = appUpdater.state

    val items: StateFlow<List<LocalMediaItem>> = combine(
        localMediaDao.observeAll(),
        playbackDao.observeAll(),
    ) { media, progressList ->
        val progressMap = progressList.associateBy { it.mediaKey }
        media.map { it.toModel(progressMap[it.mediaKey]) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun downloadUpdate(info: ReleaseUpdateInfo) {
        viewModelScope.launch { appUpdater.downloadAndInstall(info) }
    }

    fun toggleWatched(item: LocalMediaItem) {
        viewModelScope.launch {
            playbackDao.upsert(
                PlaybackProgressEntity(
                    mediaKey = item.mediaKey,
                    positionMs = if (!item.watched) item.durationMs else 0L,
                    durationMs = item.durationMs,
                    watched = !item.watched,
                    updatedAtEpochMs = System.currentTimeMillis(),
                )
            )
        }
    }

    fun deleteLocal(mediaKey: String) {
        viewModelScope.launch {
            queueManager.deleteLocalMedia(mediaKey)
        }
    }
}
