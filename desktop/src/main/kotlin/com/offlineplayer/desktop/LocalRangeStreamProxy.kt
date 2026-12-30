package com.offlineplayer.desktop

import com.offlineplayer.core.protocols.MediaSourceProvider
import kotlinx.coroutines.runBlocking
import java.io.Closeable
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Localhost-only (127.0.0.1) HTTP/1.1 Range streaming proxy so desktop players
 * (mpv/vlc/OS default) can play and seek directly from FTP/FTPS/SFTP/WebDAV/Jellyfin
 * with zero server-side transcoding.
 */
class LocalRangeStreamProxy : Closeable {

    private data class Session(
        val provider: MediaSourceProvider,
        val remotePath: String,
        val sizeBytes: Long,
        val fileName: String,
    )

    private val sessions = ConcurrentHashMap<String, Session>()
    private val serverSocket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
    private val executor = Executors.newCachedThreadPool { r ->
        Thread(r, "offlineplayer-stream-proxy").apply { isDaemon = true }
    }

    @Volatile
    private var running = true

    val port: Int get() = serverSocket.localPort

    init {
        executor.submit { acceptLoop() }
    }

    fun register(
        provider: MediaSourceProvider,
        remotePath: String,
        sizeBytes: Long,
        fileName: String,
    ): String {
        val token = UUID.randomUUID().toString()
        val safeName = fileName.replace(Regex("""[^A-Za-z0-9._-]"""), "_").ifBlank { "stream.mkv" }
        sessions[token] = Session(provider, remotePath, sizeBytes, safeName)
        val encoded = URLEncoder.encode(safeName, StandardCharsets.UTF_8.name()).replace("+", "%20")
        return "http://127.0.0.1:$port/stream/$token/$encoded"
    }

    private fun acceptLoop() {
        while (running) {
            val socket = runCatching { serverSocket.accept() }.getOrNull() ?: break
            executor.submit { handleClient(socket) }
        }
    }

    private fun handleClient(socket: Socket) {
        socket.use { sock ->
            sock.soTimeout = 30_000
            val reader = sock.getInputStream().bufferedReader(StandardCharsets.ISO_8859_1)
            val requestLine = reader.readLine() ?: return
            val parts = requestLine.split(' ')
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val path = parts[1].substringBefore('?')

            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0) {
                    headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
                }
            }

            val out = sock.getOutputStream()
            val match = Regex("""^/stream/([^/]+)/.+""").find(path)
            val session = match?.groupValues?.get(1)?.let { sessions[it] }
            if (session == null) {
                writeStatus(out, "404 Not Found", "text/plain", 0L, close = true)
                return
            }

            val totalSize = if (session.sizeBytes > 0L) {
                session.sizeBytes
            } else {
                runCatching { runBlocking { session.provider.stat(session.remotePath)?.sizeBytes ?: -1L } }
                    .getOrDefault(-1L)
            }

            val rangeHeader = headers["range"]
            val (start, end, isPartial) = parseRange(rangeHeader, totalSize)
            val contentType = guessVideoMime(session.fileName)

            val responseHeaders = mutableListOf(
                "Content-Type: $contentType",
                "Accept-Ranges: bytes",
                "Connection: close",
            )

            val expectedLength = when {
                isPartial && end >= start -> (end - start + 1L)
                totalSize > 0L -> (totalSize - start).coerceAtLeast(0L)
                else -> -1L
            }
            if (expectedLength >= 0L) {
                responseHeaders.add("Content-Length: $expectedLength")
            }
            if (isPartial) {
                val totalLabel = if (totalSize > 0L) totalSize.toString() else "*"
                val rangeEndLabel = if (end >= start) end.toString() else if (totalSize > 0L) (totalSize - 1L).toString() else ""
                responseHeaders.add("Content-Range: bytes $start-$rangeEndLabel/$totalLabel")
            }

            val status = if (isPartial) "206 Partial Content" else "200 OK"
            out.write(("HTTP/1.1 $status\r\n" + responseHeaders.joinToString("\r\n") + "\r\n\r\n").toByteArray(StandardCharsets.ISO_8859_1))
            out.flush()

            if (method == "HEAD") return

            runCatching {
                val remoteStream = runBlocking { session.provider.openStreamFromOffset(session.remotePath, start) }
                remoteStream.use { remote ->
                    val buffer = ByteArray(64 * 1024)
                    var remaining = expectedLength
                    while (true) {
                        val toRead = if (remaining < 0L) buffer.size else minOf(buffer.size.toLong(), remaining).toInt()
                        if (toRead <= 0) break
                        val read = remote.inputStream.read(buffer, 0, toRead)
                        if (read == -1) break
                        out.write(buffer, 0, read)
                        if (remaining >= 0L) remaining -= read
                    }
                    out.flush()
                }
            }
        }
    }

    private fun parseRange(header: String?, totalSize: Long): Triple<Long, Long, Boolean> {
        if (header.isNullOrBlank() || !header.startsWith("bytes=")) return Triple(0L, totalSize - 1L, false)
        val spec = header.removePrefix("bytes=").substringBefore(',').trim()
        val startStr = spec.substringBefore('-').trim()
        val endStr = spec.substringAfter('-', "").trim()
        val start = startStr.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
        val end = when {
            endStr.isNotEmpty() -> endStr.toLongOrNull() ?: (totalSize - 1L)
            totalSize > 0L -> totalSize - 1L
            else -> -1L
        }
        return Triple(start, end, true)
    }

    private fun writeStatus(out: OutputStream, status: String, contentType: String, contentLength: Long, close: Boolean) {
        val conn = if (close) "close" else "keep-alive"
        out.write("HTTP/1.1 $status\r\nContent-Type: $contentType\r\nContent-Length: $contentLength\r\nConnection: $conn\r\n\r\n".toByteArray())
        out.flush()
    }

    private fun guessVideoMime(fileName: String): String = when (fileName.substringAfterLast('.', "").lowercase()) {
        "mkv" -> "video/x-matroska"
        "mp4", "m4v" -> "video/mp4"
        "webm" -> "video/webm"
        "avi" -> "video/x-msvideo"
        "mov" -> "video/quicktime"
        else -> "application/octet-stream"
    }

    override fun close() {
        running = false
        runCatching { serverSocket.close() }
        sessions.values.forEach { runCatching { it.provider.close() } }
        sessions.clear()
        executor.shutdownNow()
    }
}
