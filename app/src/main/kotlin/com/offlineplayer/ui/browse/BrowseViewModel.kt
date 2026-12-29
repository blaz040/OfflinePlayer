package com.offlineplayer.ui.browse

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.offlineplayer.core.database.CredentialStore
import com.offlineplayer.core.database.ServerDao
import com.offlineplayer.core.database.SyncPolicyDao
import com.offlineplayer.core.model.CatalogEpisode
import com.offlineplayer.core.model.CatalogMovie
import com.offlineplayer.core.model.CatalogSeason
import com.offlineplayer.core.model.CatalogSnapshot
import com.offlineplayer.core.model.ServerConfig
import com.offlineplayer.core.model.SyncPolicy
import com.offlineplayer.core.protocols.MediaSourceFactory
import com.offlineplayer.core.sync.DownloadQueueManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class BrowseViewModel @Inject constructor(
    private val serverDao: ServerDao,
    private val credentialStore: CredentialStore,
    private val syncPolicyDao: SyncPolicyDao,
    private val downloadQueueManager: DownloadQueueManager,
) : ViewModel() {

    val servers: StateFlow<List<ServerConfig>> = serverDao.observeAll()
        .map { list -> list.map { it.toModel() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val selectedServerId = MutableStateFlow<String?>(null)
    val catalog = MutableStateFlow<CatalogSnapshot?>(null)
    val isLoading = MutableStateFlow(false)
    val statusMessage = MutableStateFlow<String?>(null)

    fun selectAndLoad(server: ServerConfig) {
        selectedServerId.value = server.id
        viewModelScope.launch {
            isLoading.value = true
            statusMessage.value = null
            val creds = credentialStore.get(server.credentialRef)
            val provider = MediaSourceFactory.create(server, creds)
            try {
                catalog.value = provider.fetchCatalog()
            } catch (ex: Throwable) {
                catalog.value = null
                statusMessage.value = "Failed to load catalog: ${ex.message}"
            } finally {
                runCatching { provider.close() }
                isLoading.value = false
            }
        }
    }

    fun queueMovie(movie: CatalogMovie, startNow: Boolean) {
        val serverId = selectedServerId.value ?: return
        viewModelScope.launch {
            val policy = syncPolicyDao.get()?.toModel() ?: SyncPolicy()
            downloadQueueManager.enqueueMovie(serverId, movie, startImmediately = startNow, wifiOnly = policy.wifiOnly)
            statusMessage.value = if (startNow) "Downloading '${movie.title}'" else "Queued '${movie.title}' for scheduled sync"
        }
    }

    fun queueEpisode(seriesTitle: String, episode: CatalogEpisode, startNow: Boolean) {
        val serverId = selectedServerId.value ?: return
        viewModelScope.launch {
            val policy = syncPolicyDao.get()?.toModel() ?: SyncPolicy()
            downloadQueueManager.enqueueEpisode(serverId, seriesTitle, episode, startImmediately = startNow, wifiOnly = policy.wifiOnly)
            val code = "S%02dE%02d".format(episode.seasonNumber, episode.episodeNumber)
            statusMessage.value = if (startNow) "Downloading $seriesTitle $code" else "Queued $seriesTitle $code for sync"
        }
    }

    fun queueSeason(seriesTitle: String, season: CatalogSeason, startNow: Boolean) {
        val serverId = selectedServerId.value ?: return
        viewModelScope.launch {
            val policy = syncPolicyDao.get()?.toModel() ?: SyncPolicy()
            val count = downloadQueueManager.enqueueSeason(serverId, seriesTitle, season, startImmediately = startNow, wifiOnly = policy.wifiOnly)
            statusMessage.value = if (count == 0) {
                "All episodes in ${season.title} are already queued or offline."
            } else {
                "Queued $count episode(s) from $seriesTitle · ${season.title}"
            }
        }
    }
}
