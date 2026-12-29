package com.offlineplayer.ui.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.offlineplayer.core.database.CredentialStore
import com.offlineplayer.core.database.LocalMediaDao
import com.offlineplayer.core.database.PlaybackDao
import com.offlineplayer.core.database.PlaybackProgressEntity
import com.offlineplayer.core.database.ServerDao
import com.offlineplayer.core.model.LocalMediaItem
import com.offlineplayer.core.protocols.MediaSourceFactory
import com.offlineplayer.core.protocols.MediaSourceProvider
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class RemoteStreamTarget(
    val title: String,
    val remotePath: String,
    val sizeBytes: Long,
    val provider: MediaSourceProvider,
)

@HiltViewModel
class PlayerViewModel @Inject constructor(
    private val localMediaDao: LocalMediaDao,
    private val playbackDao: PlaybackDao,
    private val serverDao: ServerDao,
    private val credentialStore: CredentialStore,
    private val streamRequestStore: StreamRequestStore,
) : ViewModel() {

    private val _media = MutableStateFlow<LocalMediaItem?>(null)
    val media: StateFlow<LocalMediaItem?> = _media

    private val _remoteTarget = MutableStateFlow<RemoteStreamTarget?>(null)
    val remoteTarget: StateFlow<RemoteStreamTarget?> = _remoteTarget

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    fun loadOffline(mediaKey: String) {
        viewModelScope.launch {
            _remoteTarget.value = null
            _error.value = null
            val entity = localMediaDao.getByMediaKey(mediaKey) ?: run {
                _error.value = "Offline media not found."
                return@launch
            }
            val progress = playbackDao.getByMediaKey(mediaKey)
            _media.value = entity.toModel(progress)
        }
    }

    fun loadRemoteStream(streamId: String) {
        viewModelScope.launch {
            _media.value = null
            _error.value = null
            val request = streamRequestStore.get(streamId) ?: run {
                _error.value = "Stream session expired."
                return@launch
            }
            val serverEntity = serverDao.getById(request.serverId) ?: run {
                _error.value = "Server no longer exists."
                return@launch
            }
            val server = serverEntity.toModel()
            val creds = credentialStore.get(server.credentialRef)
            val provider = MediaSourceFactory.create(server, creds)
            _remoteTarget.value = RemoteStreamTarget(
                title = request.title,
                remotePath = request.remotePath,
                sizeBytes = request.sizeBytes,
                provider = provider,
            )
            streamRequestStore.remove(streamId)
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

    override fun onCleared() {
        runCatching { _remoteTarget.value?.provider?.close() }
        super.onCleared()
    }
}
