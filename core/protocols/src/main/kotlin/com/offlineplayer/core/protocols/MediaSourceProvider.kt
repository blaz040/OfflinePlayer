package com.offlineplayer.core.protocols

import com.offlineplayer.core.model.CatalogSnapshot
import com.offlineplayer.core.model.ConnectionTestResult
import com.offlineplayer.core.model.RemoteEntry
import com.offlineplayer.core.model.ServerConfig
import java.io.Closeable
import java.io.InputStream

data class RemoteStream(
    val inputStream: InputStream,
    val contentLength: Long,
    val resumedFromOffset: Long,
    private val closeAction: () -> Unit = {},
) : Closeable {
    override fun close() {
        runCatching { inputStream.close() }
        runCatching { closeAction() }
    }
}

interface MediaSourceProvider : Closeable {
    val server: ServerConfig

    suspend fun testConnection(): ConnectionTestResult

    suspend fun list(path: String): List<RemoteEntry>

    suspend fun stat(path: String): RemoteEntry?

    suspend fun openStreamFromOffset(path: String, offsetBytes: Long = 0L): RemoteStream

    suspend fun markPlayed(itemId: String): Boolean = false

    suspend fun fetchCatalog(maxDepth: Int = 5): CatalogSnapshot {
        val allFiles = mutableListOf<RemoteEntry>()
        val nfoByDir = mutableMapOf<String, String>()
        val queue = ArrayDeque<Pair<String, Int>>()
        val visited = mutableSetOf<String>()
        val root = normalizeRemotePath(server.basePath)
        queue.add(root to 0)
        visited.add(root)

        while (queue.isNotEmpty()) {
            val (dir, depth) = queue.removeFirst()
            val entries = list(dir)
            for (entry in entries) {
                val normalized = normalizeRemotePath(entry.path)
                if (entry.isDirectory) {
                    if (depth < maxDepth && visited.add(normalized)) {
                        queue.add(normalized to depth + 1)
                    }
                } else {
                    allFiles.add(entry.copy(path = normalized))
                    if (entry.name.equals("movie.nfo", ignoreCase = true) ||
                        entry.name.equals("tvshow.nfo", ignoreCase = true)
                    ) {
                        val parentDir = normalized.substringBeforeLast('/', missingDelimiterValue = "/")
                        nfoByDir.putIfAbsent(parentDir, normalized)
                    }
                }
            }
        }
        return MediaCatalogParser.parse(allFiles)
    }

    override fun close() = Unit
}

internal fun normalizeRemotePath(path: String): String {
    val trimmed = path.trim().replace('\\', '/')
    if (trimmed.isEmpty() || trimmed == "/") return "/"
    val collapsed = trimmed.replace(Regex("/+"), "/").trimEnd('/')
    return if (collapsed.startsWith("/")) collapsed else "/$collapsed"
}

internal fun joinRemotePath(base: String, name: String): String {
    val cleanBase = normalizeRemotePath(base)
    val cleanName = name.trim().trim('/')
    return if (cleanBase == "/") "/$cleanName" else "$cleanBase/$cleanName"
}
