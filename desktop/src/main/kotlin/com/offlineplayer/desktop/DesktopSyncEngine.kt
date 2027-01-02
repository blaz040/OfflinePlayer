package com.offlineplayer.desktop

import com.offlineplayer.core.model.CatalogEpisode
import com.offlineplayer.core.model.CatalogMovie
import com.offlineplayer.core.model.CatalogSeason
import com.offlineplayer.core.model.CatalogSnapshot
import com.offlineplayer.core.model.ConnectionTestResult
import com.offlineplayer.core.model.DownloadStatus
import com.offlineplayer.core.model.DownloadTask
import com.offlineplayer.core.model.LocalMediaItem
import com.offlineplayer.core.model.MediaType
import com.offlineplayer.core.model.ProtocolType
import com.offlineplayer.core.model.ServerConfig
import com.offlineplayer.core.model.ServerCredentials
import com.offlineplayer.core.model.SyncPolicy
import com.offlineplayer.core.protocols.MediaSourceFactory
import com.offlineplayer.core.protocols.MediaSourceProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID

class DesktopSyncEngine(
    private val store: DesktopStateStore = DesktopStateStore(),
    private val providerFactory: (ServerConfig, ServerCredentials) -> MediaSourceProvider = MediaSourceFactory::create,
    private val freeSpaceProvider: (File) -> Long = { dir -> dir.usableSpace },
    private val acPowerCheck: () -> Boolean = DesktopPlatform::isOnAcPower,
    private val notifier: (String, String) -> Unit = DesktopPlatform::sendNotification,
) : Closeable {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var syncJob: Job? = null
    private var schedulerJob: Job? = null

    private val initial = store.loadState()
    private val normalizedTasks = initial.tasks
        .filterNot { it.status == DownloadStatus.COMPLETED }
        .map { task ->
            val resolved = task.displayTitle
            if (resolved != task.title) task.copy(title = resolved) else task
        }
    private val normalizedLocalMedia = initial.localMedia.map { item ->
        val resolved = item.displayTitle
        if (resolved != item.title) item.copy(title = resolved) else item
    }
    private val legacyStateChanged =
        normalizedTasks != initial.tasks.filterNot { it.status == DownloadStatus.COMPLETED } ||
            normalizedLocalMedia != initial.localMedia

    val servers: StateFlow<List<ServerConfig>> = MutableStateFlow(initial.servers)
    val tasks: StateFlow<List<DownloadTask>> = MutableStateFlow(normalizedTasks)
    val localMedia: StateFlow<List<LocalMediaItem>> = MutableStateFlow(normalizedLocalMedia)
    val policy: StateFlow<SyncPolicy> = MutableStateFlow(initial.policy)
    val downloadDir: StateFlow<File> = MutableStateFlow(
        initial.downloadDir?.takeIf { it.isNotBlank() }?.let { File(it) } ?: DesktopPlatform.defaultDownloadDir()
    )
    val isSyncing: StateFlow<Boolean> = MutableStateFlow(false)
    val statusMessage: StateFlow<String?> = MutableStateFlow(null)

    private val syncedPlayedKeys = mutableSetOf<String>()

    init {
        if (legacyStateChanged) {
            persist()
        }
        repairLegacyEpisodeTitlesAsync()
        restartScheduler()
    }

    private fun repairLegacyEpisodeTitlesAsync() {
        val legacyCandidates = localMedia.value.filter {
            it.mediaType == MediaType.EPISODE &&
                LocalMediaItem.isLegacyEpisodeTitle(it.title) &&
                !it.remoteItemId.isNullOrBlank()
        }
        if (legacyCandidates.isEmpty()) return

        scope.launch {
            val providers = mutableMapOf<String, MediaSourceProvider?>()
            try {
                var changed = false
                val updated = localMedia.value.map { item ->
                    val remoteId = item.remoteItemId
                    if (item.mediaType != MediaType.EPISODE ||
                        !LocalMediaItem.isLegacyEpisodeTitle(item.title) ||
                        remoteId.isNullOrBlank()
                    ) {
                        item
                    } else {
                        val provider = providers.getOrPut(item.serverId) {
                            servers.value.firstOrNull { it.id == item.serverId }?.let { srv ->
                                runCatching { providerFactory(srv, store.getCredentials(srv.credentialRef)) }.getOrNull()
                            }
                        }
                        val remoteName = provider?.let { p ->
                            runCatching { p.stat(remoteId)?.name }.getOrNull()
                        }
                        val repaired = item.withResolvedEpisodeName(remoteName)
                        if (repaired != item.title) {
                            changed = true
                            item.copy(title = repaired)
                        } else {
                            item
                        }
                    }
                }
                if (changed) {
                    (localMedia as MutableStateFlow).value = updated
                    persist()
                }
            } finally {
                providers.values.filterNotNull().forEach { provider ->
                    runCatching { provider.close() }
                }
            }
        }
    }

    private fun persist() {
        store.saveState(
            DesktopPersistedState(
                servers = servers.value,
                tasks = tasks.value,
                localMedia = localMedia.value,
                policy = policy.value,
                downloadDir = downloadDir.value.absolutePath,
            )
        )
    }

    private fun emitMessage(msg: String?) {
        (statusMessage as MutableStateFlow).value = msg
    }

    fun clearMessage() = emitMessage(null)

    fun saveServer(config: ServerConfig, credentials: ServerCredentials) {
        val existingCreds = store.getCredentials(config.credentialRef)
        val mergedCreds = ServerCredentials(
            password = credentials.password?.takeIf { it.isNotEmpty() } ?: existingCreds.password,
            sshPrivateKey = credentials.sshPrivateKey?.takeIf { it.isNotEmpty() } ?: existingCreds.sshPrivateKey,
            sshPassphrase = credentials.sshPassphrase?.takeIf { it.isNotEmpty() } ?: existingCreds.sshPassphrase,
            apiToken = credentials.apiToken?.takeIf { it.isNotEmpty() } ?: existingCreds.apiToken,
        )
        store.saveCredentials(config.credentialRef, mergedCreds)
        val next = servers.value.filterNot { it.id == config.id } + config
        (servers as MutableStateFlow).value = next.sortedBy { it.name.lowercase() }
        persist()
        emitMessage("Saved ${config.name}")
    }

    fun deleteServer(server: ServerConfig) {
        (servers as MutableStateFlow).value = servers.value.filterNot { it.id == server.id }
        store.deleteCredentials(server.credentialRef)
        persist()
        emitMessage("Deleted ${server.name}")
    }

    suspend fun testConnection(server: ServerConfig): ConnectionTestResult = withContext(Dispatchers.IO) {
        val creds = store.getCredentials(server.credentialRef)
        val provider = providerFactory(server, creds)
        try {
            val result = provider.testConnection()
            if (result is ConnectionTestResult.Success && (result.resolvedUserId != null || result.resolvedToken != null)) {
                val updated = server.copy(jellyfinUserId = result.resolvedUserId ?: server.jellyfinUserId)
                val nextCreds = if (result.resolvedToken != null) creds.copy(apiToken = result.resolvedToken) else creds
                saveServer(updated, nextCreds)
            }
            result
        } finally {
            runCatching { provider.close() }
        }
    }

    suspend fun fetchCatalog(server: ServerConfig): CatalogSnapshot = withContext(Dispatchers.IO) {
        val creds = store.getCredentials(server.credentialRef)
        val provider = providerFactory(server, creds)
        try {
            provider.fetchCatalog()
        } finally {
            runCatching { provider.close() }
        }
    }

    fun createProviderFor(serverId: String): MediaSourceProvider? {
        val srv = servers.value.firstOrNull { it.id == serverId } ?: return null
        return providerFactory(srv, store.getCredentials(srv.credentialRef))
    }

    fun updatePolicy(nextPolicy: SyncPolicy) {
        (policy as MutableStateFlow).value = nextPolicy
        persist()
        restartScheduler()
        emitMessage("Sync policy updated")
    }

    fun setDownloadDir(dir: File) {
        dir.mkdirs()
        (downloadDir as MutableStateFlow).value = dir
        persist()
        emitMessage("Download folder set to ${dir.absolutePath}")
    }

    fun resetDownloadDir() {
        setDownloadDir(DesktopPlatform.defaultDownloadDir())
    }

    fun enqueueMovie(serverId: String, movie: CatalogMovie, startNow: Boolean) {
        if (tasks.value.any { it.mediaKey == movie.mediaKey && it.status in listOf(DownloadStatus.QUEUED, DownloadStatus.DOWNLOADING, DownloadStatus.PAUSED) }) {
            emitMessage("'${movie.title}' is already queued")
            return
        }
        val id = UUID.randomUUID().toString()
        val task = DownloadTask(
            id = id,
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
            partPath = partFileFor(id).absolutePath,
            finalPath = targetFileFor(serverId, movie.mediaKey, movie.remotePath, movie.fileNameHint).absolutePath,
            sidecarRemotePaths = movie.sidecars,
            status = DownloadStatus.QUEUED,
        )
        (tasks as MutableStateFlow).value = tasks.value + task
        persist()
        emitMessage(if (startNow) "Downloading '${movie.title}'" else "Queued '${movie.title}' for scheduled sync")
        if (startNow) triggerSyncNow()
    }

    fun enqueueEpisode(serverId: String, seriesTitle: String, episode: CatalogEpisode, startNow: Boolean) {
        if (tasks.value.any { it.mediaKey == episode.mediaKey && it.status in listOf(DownloadStatus.QUEUED, DownloadStatus.DOWNLOADING, DownloadStatus.PAUSED) }) {
            return
        }
        val task = buildEpisodeTask(serverId, seriesTitle, episode)
        (tasks as MutableStateFlow).value = tasks.value + task
        persist()
        val label = episode.fullDisplayTitle(seriesTitle)
        emitMessage(if (startNow) "Downloading $label" else "Queued $label for scheduled sync")
        if (startNow) triggerSyncNow()
    }

    fun enqueueSeason(serverId: String, seriesTitle: String, season: CatalogSeason, startNow: Boolean): Int {
        val existingActive = tasks.value
            .filter { it.status in listOf(DownloadStatus.QUEUED, DownloadStatus.DOWNLOADING, DownloadStatus.PAUSED) }
            .map { it.mediaKey }.toSet()
        val existingOffline = localMedia.value.map { it.mediaKey }.toSet()

        val added = season.episodes
            .filter { it.mediaKey !in existingActive && it.mediaKey !in existingOffline }
            .map { buildEpisodeTask(serverId, seriesTitle, it) }

        if (added.isNotEmpty()) {
            (tasks as MutableStateFlow).value = tasks.value + added
            persist()
            emitMessage("Queued ${added.size} episode(s) from $seriesTitle · ${season.title}")
            if (startNow) triggerSyncNow()
        } else {
            emitMessage("All episodes in ${season.title} are already queued or offline.")
        }
        return added.size
    }

    private fun buildEpisodeTask(serverId: String, seriesTitle: String, ep: CatalogEpisode): DownloadTask {
        val id = UUID.randomUUID().toString()
        return DownloadTask(
            id = id,
            serverId = serverId,
            mediaKey = ep.mediaKey,
            title = ep.fullDisplayTitle(seriesTitle),
            subtitle = ep.secondaryFileName() ?: ep.title,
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
            partPath = partFileFor(id).absolutePath,
            finalPath = targetFileFor(serverId, ep.mediaKey, ep.remotePath, ep.fileNameHint).absolutePath,
            sidecarRemotePaths = ep.sidecars,
            status = DownloadStatus.QUEUED,
        )
    }

    fun pauseTask(taskId: String) {
        updateTask(taskId) { it.copy(status = DownloadStatus.PAUSED, updatedAtEpochMs = System.currentTimeMillis()) }
        persist()
    }

    fun resumeTask(taskId: String) {
        updateTask(taskId) { it.copy(status = DownloadStatus.QUEUED, lastError = null, updatedAtEpochMs = System.currentTimeMillis()) }
        persist()
        triggerSyncNow()
    }

    fun cancelTask(taskId: String) {
        tasks.value.firstOrNull { it.id == taskId }?.partPath?.let { runCatching { File(it).delete() } }
        (tasks as MutableStateFlow).value = tasks.value.filterNot { it.id == taskId }
        persist()
    }

    fun toggleWatched(mediaKey: String) {
        (localMedia as MutableStateFlow).value = localMedia.value.map { item ->
            if (item.mediaKey == mediaKey) {
                val nowWatched = !item.watched
                if (nowWatched) syncedPlayedKeys.remove(mediaKey)
                item.copy(watched = nowWatched)
            } else {
                item
            }
        }
        persist()
    }

    fun deleteLocalMedia(mediaKey: String) {
        val target = localMedia.value.firstOrNull { it.mediaKey == mediaKey } ?: return
        runCatching { File(target.localFilePath).delete() }
        target.subtitlePaths.forEach { runCatching { File(it).delete() } }
        (localMedia as MutableStateFlow).value = localMedia.value.filterNot { it.mediaKey == mediaKey }
        persist()
        emitMessage("Deleted '${target.title}'")
    }

    fun cleanupWatchedMedia(): Int {
        val watched = localMedia.value.filter { it.watched }
        watched.forEach { deleteLocalMedia(it.mediaKey) }
        return watched.size
    }

    fun triggerSyncNow() {
        if (syncJob?.isActive == true) return
        syncJob = scope.launch { runSyncPass() }
    }

    suspend fun runSyncPass() = withContext(Dispatchers.IO) {
        if (isSyncing.value) return@withContext
        (isSyncing as MutableStateFlow).value = true
        try {
            syncWatchedToJellyfin()
            if (policy.value.autoDeleteWatched) {
                cleanupWatchedMedia()
            }

            val runnable = tasks.value.filter { it.status == DownloadStatus.QUEUED || it.status == DownloadStatus.DOWNLOADING }
            for (snapshot in runnable) {
                val current = tasks.value.firstOrNull { it.id == snapshot.id } ?: continue
                if (current.status == DownloadStatus.PAUSED || current.status == DownloadStatus.CANCELLED) continue

                val server = servers.value.firstOrNull { it.id == current.serverId }
                if (server == null) {
                    updateTask(current.id) { it.copy(status = DownloadStatus.FAILED, lastError = "Server removed") }
                    persist()
                    continue
                }

                updateTask(current.id) { it.copy(status = DownloadStatus.DOWNLOADING, lastError = null) }
                persist()

                val provider = providerFactory(server, store.getCredentials(server.credentialRef))
                try {
                    val outcome = downloadTask(provider, current, policy.value.minFreeSpaceMb)
                    val resolvedTitle = current.displayTitle
                    val item = LocalMediaItem(
                        mediaKey = current.mediaKey,
                        serverId = current.serverId,
                        mediaType = current.mediaType,
                        title = resolvedTitle,
                        seriesTitle = current.seriesTitle,
                        seasonNumber = current.seasonNumber,
                        episodeNumber = current.episodeNumber,
                        overview = current.overview,
                        localFilePath = outcome.first,
                        subtitlePaths = outcome.third,
                        sizeBytes = outcome.second,
                        downloadedAtEpochMs = System.currentTimeMillis(),
                        remoteItemId = current.remoteItemId,
                    )
                    (localMedia as MutableStateFlow).value =
                        listOf(item) + localMedia.value.filterNot { it.mediaKey == item.mediaKey }
                    (tasks as MutableStateFlow).value = tasks.value.filterNot { it.id == current.id }
                    persist()
                    notifier("Downloaded: $resolvedTitle", "Ready to watch offline")
                } catch (ce: CancellationException) {
                    throw ce
                } catch (ex: Throwable) {
                    updateTask(current.id) {
                        it.copy(
                            status = DownloadStatus.FAILED,
                            retryCount = it.retryCount + 1,
                            lastError = ex.message ?: "Download failed",
                            updatedAtEpochMs = System.currentTimeMillis(),
                        )
                    }
                    persist()
                } finally {
                    runCatching { provider.close() }
                }
            }
        } finally {
            (isSyncing as MutableStateFlow).value = false
        }
    }

    internal suspend fun downloadTask(
        provider: MediaSourceProvider,
        task: DownloadTask,
        minFreeSpaceMb: Long,
    ): Triple<String, Long, List<String>> = withContext(Dispatchers.IO) {
        val rootDir = downloadDir.value.apply { mkdirs() }
        val minReserve = minFreeSpaceMb.coerceAtLeast(0L) * 1024L * 1024L
        if (freeSpaceProvider(rootDir) < minReserve) {
            throw IOException("Low disk space: less than $minFreeSpaceMb MB free")
        }

        val partFile = File(task.partPath).apply { parentFile?.mkdirs() }
        val finalFile = File(task.finalPath).apply { parentFile?.mkdirs() }

        val remoteStat = runCatching { provider.stat(task.remotePath) }.getOrNull()
        val remoteSize = remoteStat?.sizeBytes?.takeIf { it > 0L } ?: task.totalBytes
        val remoteChanged = (task.remoteEtag != null && remoteStat?.etag != null && task.remoteEtag != remoteStat.etag) ||
            (task.remoteModifiedEpochMs > 0L && remoteStat != null && remoteStat.lastModifiedEpochMs > 0L &&
                task.remoteModifiedEpochMs != remoteStat.lastModifiedEpochMs)

        if (remoteChanged && partFile.exists()) {
            partFile.delete()
        }

        val existingBytes = if (partFile.exists()) partFile.length() else 0L
        val resumeOffset = if (remoteSize > 0L && existingBytes >= remoteSize) 0L else existingBytes

        val stream = provider.openStreamFromOffset(task.remotePath, resumeOffset)
        var writtenBytes = if (stream.resumedFromOffset > 0L) stream.resumedFromOffset else 0L
        val resolvedTotal = when {
            remoteSize > 0L -> remoteSize
            stream.contentLength > 0L -> writtenBytes + stream.contentLength
            else -> -1L
        }

        if (stream.resumedFromOffset == 0L && partFile.exists()) partFile.delete()

        var lastProgressUpdate = 0L
        stream.use { remote ->
            FileOutputStream(partFile, stream.resumedFromOffset > 0L).use { out ->
                val buffer = ByteArray(128 * 1024)
                while (true) {
                    val latest = tasks.value.firstOrNull { it.id == task.id }
                    if (latest != null && (latest.status == DownloadStatus.PAUSED || latest.status == DownloadStatus.CANCELLED)) {
                        throw CancellationException("Paused")
                    }
                    val read = remote.inputStream.read(buffer)
                    if (read == -1) break
                    out.write(buffer, 0, read)
                    writtenBytes += read

                    val now = System.currentTimeMillis()
                    if (now - lastProgressUpdate >= 500L) {
                        updateTask(task.id) { it.copy(downloadedBytes = writtenBytes, totalBytes = resolvedTotal) }
                        lastProgressUpdate = now
                    }
                }
                out.flush()
            }
        }

        if (resolvedTotal > 0L && writtenBytes < resolvedTotal) {
            throw IOException("Incomplete transfer: got $writtenBytes of $resolvedTotal bytes")
        }

        if (finalFile.exists()) finalFile.delete()
        if (!partFile.renameTo(finalFile)) {
            partFile.copyTo(finalFile, overwrite = true)
            partFile.delete()
        }

        val localSubs = mutableListOf<String>()
        val parent = finalFile.parentFile
        if (parent != null) {
            for (sidecar in task.sidecarRemotePaths) {
                runCatching {
                    val safeLang = sidecar.language.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.ifEmpty { "und" }
                    val subFile = File(parent, "${finalFile.nameWithoutExtension}.$safeLang.${sidecar.format}")
                    provider.openStreamFromOffset(sidecar.remotePath, 0L).use { remote ->
                        FileOutputStream(subFile, false).use { out ->
                            remote.inputStream.copyTo(out, bufferSize = 32 * 1024)
                        }
                    }
                    localSubs.add(subFile.absolutePath)
                }
            }
        }
        Triple(finalFile.absolutePath, finalFile.length(), localSubs)
    }

    private suspend fun syncWatchedToJellyfin() {
        for (item in localMedia.value) {
            if (!item.watched || item.mediaKey in syncedPlayedKeys) continue
            val itemId = item.remoteItemId ?: continue
            val server = servers.value.firstOrNull { it.id == item.serverId } ?: continue
            if (server.protocol != ProtocolType.JELLYFIN) continue
            val provider = providerFactory(server, store.getCredentials(server.credentialRef))
            runCatching {
                if (provider.markPlayed(itemId)) {
                    syncedPlayedKeys.add(item.mediaKey)
                }
            }
            runCatching { provider.close() }
        }
    }

    private fun restartScheduler() {
        schedulerJob?.cancel()
        val currentPolicy = policy.value
        if (!currentPolicy.enabled) return
        val intervalMs = currentPolicy.intervalHours.coerceAtLeast(1L) * 3_600_000L
        schedulerJob = scope.launch {
            while (isActive) {
                delay(intervalMs)
                val p = policy.value
                if (!p.enabled) continue
                if (p.chargingOnly && !acPowerCheck()) continue
                if (tasks.value.any { it.status == DownloadStatus.QUEUED }) {
                    runSyncPass()
                }
            }
        }
    }

    private fun partFileFor(taskId: String): File = File(File(downloadDir.value, ".parts"), "$taskId.part")

    private fun targetFileFor(serverId: String, mediaKey: String, remotePath: String, fileNameHint: String?): File {
        val serverDir = File(downloadDir.value, sanitize(serverId))
        val sourceName = fileNameHint?.takeIf { it.isNotBlank() } ?: remotePath.substringAfterLast('/')
        val ext = sourceName.substringAfterLast('.', "mkv").lowercase().filter { it.isLetterOrDigit() }.ifEmpty { "mkv" }
        val hash = Integer.toHexString(mediaKey.hashCode())
        val base = sanitize(sourceName.substringBeforeLast('.')).take(64).ifEmpty { "media" }
        return File(serverDir, "${base}_$hash.$ext")
    }

    private fun sanitize(input: String): String =
        input.replace(Regex("""[^A-Za-z0-9._-]"""), "_").trim('_')

    private fun updateTask(id: String, transform: (DownloadTask) -> DownloadTask) {
        (tasks as MutableStateFlow).value = tasks.value.map { if (it.id == id) transform(it) else it }
    }

    override fun close() {
        schedulerJob?.cancel()
        syncJob?.cancel()
        scope.cancel()
    }
}
