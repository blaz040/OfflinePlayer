package com.offlineplayer.ui.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.offlineplayer.core.database.LocalMediaDao
import com.offlineplayer.core.database.PlaybackDao
import com.offlineplayer.core.database.PlaybackProgressEntity
import com.offlineplayer.core.model.LocalMediaItem
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class PlayerViewModel @Inject constructor(
    private val localMediaDao: LocalMediaDao,
    private val playbackDao: PlaybackDao,
) : ViewModel() {

    private val _media = MutableStateFlow<LocalMediaItem?>(null)
    val media: StateFlow<LocalMediaItem?> = _media

    fun load(mediaKey: String) {
        viewModelScope.launch {
            val entity = localMediaDao.getByMediaKey(mediaKey) ?: return@launch
            val progress = playbackDao.getByMediaKey(mediaKey)
            _media.value = entity.toModel(progress)
        }
    }

    fun saveProgress(mediaKey: String, positionMs: Long, durationMs: Long) {
        if (durationMs <= 0L) return
        val watched = positionMs.toFloat() / durationMs.toFloat() >= 0.90f
        viewModelScope.launch {
            playbackDao.upsert(
                PlaybackProgressEntity(
                    mediaKey = mediaKey,
                    positionMs = if (watched) 0L else positionMs.coerceAtLeast(0L),
                    durationMs = durationMs,
                    watched = watched,
                    updatedAtEpochMs = System.currentTimeMillis(),
                )
            )
        }
    }
}
