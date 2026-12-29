package com.offlineplayer.core.sync

import com.offlineplayer.core.model.DownloadTask
import com.offlineplayer.core.protocols.MediaSourceProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

data class DownloadOutcome(
    val finalFilePath: String,
    val totalBytes: Long,
    val subtitleLocalPaths: List<String>,
)

@Singleton
class ResumableDownloader(
    private val freeSpaceProvider: () -> Long,
) {
    @Inject
    constructor(storagePaths: StoragePaths) : this(freeSpaceProvider = { storagePaths.availableBytes() })

    suspend fun download(
        provider: MediaSourceProvider,
        task: DownloadTask,
        minFreeSpaceMb: Long,
        customSaveAction: (suspend (fileName: String, mimeType: String, sourceFile: File) -> String)? = null,
        onProgress: suspend (downloadedBytes: Long, totalBytes: Long) -> Unit,
    ): DownloadOutcome = withContext(Dispatchers.IO) {
        val minReserveBytes = minFreeSpaceMb.coerceAtLeast(0L) * 1024L * 1024L
        if (freeSpaceProvider() < minReserveBytes) {
            throw IOException("Low storage: less than $minFreeSpaceMb MB free")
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
        val resumeOffset = if (remoteSize > 0L && existingBytes >= remoteSize) {
            0L
        } else {
            existingBytes
        }

        val stream = provider.openStreamFromOffset(task.remotePath, resumeOffset)
        var writtenBytes = if (stream.resumedFromOffset > 0L) stream.resumedFromOffset else 0L
        val resolvedTotal = when {
            remoteSize > 0L -> remoteSize
            stream.contentLength > 0L -> writtenBytes + stream.contentLength
            else -> -1L
        }

        if (stream.resumedFromOffset == 0L && partFile.exists()) {
            partFile.delete()
        }

        var lastNotifyTime = 0L
        var lastNotifyBytes = writtenBytes

        stream.use { remote ->
            FileOutputStream(partFile, stream.resumedFromOffset > 0L).use { out ->
                val buffer = ByteArray(BUFFER_SIZE_BYTES)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = remote.inputStream.read(buffer)
                    if (read == -1) break
                    out.write(buffer, 0, read)
                    writtenBytes += read

                    val now = System.currentTimeMillis()
                    if (now - lastNotifyTime >= PROGRESS_INTERVAL_MS || writtenBytes - lastNotifyBytes >= PROGRESS_BYTE_STEP) {
                        onProgress(writtenBytes, resolvedTotal)
                        lastNotifyTime = now
                        lastNotifyBytes = writtenBytes
                    }
                }
                out.flush()
            }
        }

        if (resolvedTotal > 0L && writtenBytes < resolvedTotal) {
            throw IOException("Incomplete transfer: got $writtenBytes of $resolvedTotal bytes")
        }

        val finalFilePath: String
        val savedTotalBytes = writtenBytes
        if (customSaveAction != null) {
            finalFilePath = customSaveAction(
                finalFile.name,
                SafStorageHelper.guessMimeType(finalFile.name),
                partFile,
            )
            runCatching { partFile.delete() }
        } else {
            if (finalFile.exists()) finalFile.delete()
            if (!partFile.renameTo(finalFile)) {
                partFile.copyTo(finalFile, overwrite = true)
                partFile.delete()
            }
            finalFilePath = finalFile.absolutePath
        }

        onProgress(savedTotalBytes, savedTotalBytes)

        val localSubs = downloadSidecars(provider, task, finalFile, customSaveAction)
        DownloadOutcome(
            finalFilePath = finalFilePath,
            totalBytes = if (customSaveAction != null) savedTotalBytes else finalFile.length(),
            subtitleLocalPaths = localSubs,
        )
    }

    private suspend fun downloadSidecars(
        provider: MediaSourceProvider,
        task: DownloadTask,
        videoFile: File,
        customSaveAction: (suspend (fileName: String, mimeType: String, sourceFile: File) -> String)?,
    ): List<String> {
        val videoStem = videoFile.nameWithoutExtension
        val parent = videoFile.parentFile ?: return emptyList()
        val saved = mutableListOf<String>()
        for (sidecar in task.sidecarRemotePaths) {
            runCatching {
                val safeLang = sidecar.language.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.ifEmpty { "und" }
                val subFileName = "${videoStem}.${safeLang}.${sidecar.format}"
                val target = File(parent, subFileName)
                provider.openStreamFromOffset(sidecar.remotePath, 0L).use { remote ->
                    FileOutputStream(target, false).use { out ->
                        remote.inputStream.copyTo(out, bufferSize = 32 * 1024)
                    }
                }
                if (customSaveAction != null) {
                    val uri = customSaveAction(
                        subFileName,
                        SafStorageHelper.guessMimeType(subFileName),
                        target,
                    )
                    runCatching { target.delete() }
                    saved.add(uri)
                } else {
                    saved.add(target.absolutePath)
                }
            }
        }
        return saved
    }

    private companion object {
        const val BUFFER_SIZE_BYTES = 128 * 1024
        const val PROGRESS_INTERVAL_MS = 600L
        const val PROGRESS_BYTE_STEP = 1024L * 1024L
    }
}
