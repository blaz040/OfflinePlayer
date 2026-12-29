package com.offlineplayer.core.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import com.offlineplayer.core.protocols.MediaSourceProvider
import com.offlineplayer.core.protocols.RemoteStream
import kotlinx.coroutines.runBlocking
import java.io.IOException

/**
 * Lightweight Media3 DataSource that streams directly from FTP/FTPS/SFTP/WebDAV/Jellyfin
 * with zero server-side transcoding and HTTP/FTP/SFTP byte-offset seeking.
 */
@OptIn(UnstableApi::class)
class RemoteMediaDataSource(
    private val provider: MediaSourceProvider,
    private val remotePath: String,
    private val knownTotalBytes: Long = -1L,
) : BaseDataSource(/* isNetwork = */ true) {

    private var activeStream: RemoteStream? = null
    private var currentUri: Uri? = null
    private var bytesRemaining: Long = C.LENGTH_UNSET.toLong()
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        currentUri = dataSpec.uri
        transferInitializing(dataSpec)
        val offset = dataSpec.position.coerceAtLeast(0L)
        val stream = try {
            runBlocking { provider.openStreamFromOffset(remotePath, offset) }
        } catch (ex: IOException) {
            throw ex
        } catch (ex: Throwable) {
            throw IOException("Failed to open remote stream: ${ex.message}", ex)
        }
        activeStream = stream

        val length = when {
            dataSpec.length != C.LENGTH_UNSET.toLong() -> dataSpec.length
            stream.contentLength > 0L -> stream.contentLength
            knownTotalBytes > 0L -> (knownTotalBytes - offset).coerceAtLeast(0L)
            else -> C.LENGTH_UNSET.toLong()
        }
        bytesRemaining = length
        opened = true
        transferStarted(dataSpec)
        return length
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT
        val stream = activeStream ?: return C.RESULT_END_OF_INPUT
        val maxRead = if (bytesRemaining == C.LENGTH_UNSET.toLong()) {
            length
        } else {
            minOf(length.toLong(), bytesRemaining).toInt()
        }
        val read = stream.inputStream.read(buffer, offset, maxRead)
        if (read == -1) return C.RESULT_END_OF_INPUT
        if (bytesRemaining != C.LENGTH_UNSET.toLong()) {
            bytesRemaining -= read
        }
        bytesTransferred(read)
        return read
    }

    override fun getUri(): Uri? = currentUri

    override fun close() {
        currentUri = null
        try {
            activeStream?.close()
        } finally {
            activeStream = null
            if (opened) {
                opened = false
                transferEnded()
            }
        }
    }
}
