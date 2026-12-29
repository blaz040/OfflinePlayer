package com.offlineplayer.core.protocols

import com.offlineplayer.core.model.ConnectionTestResult
import com.offlineplayer.core.model.ProtocolType
import com.offlineplayer.core.model.RemoteEntry
import com.offlineplayer.core.model.ServerConfig
import com.offlineplayer.core.model.ServerCredentials
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPReply
import org.apache.commons.net.ftp.FTPSClient
import java.io.IOException

class FtpSourceProvider(
    override val server: ServerConfig,
    private val credentials: ServerCredentials,
) : MediaSourceProvider {

    private fun openClient(): FTPClient {
        val client = if (server.protocol == ProtocolType.FTPS || server.useTls) {
            FTPSClient("TLS", false)
        } else {
            FTPClient()
        }
        client.controlEncoding = "UTF-8"
        client.connectTimeout = CONNECT_TIMEOUT_MS
        client.defaultTimeout = READ_TIMEOUT_MS
        client.connect(server.host, server.port)
        if (!FTPReply.isPositiveCompletion(client.replyCode)) {
            client.disconnect()
            throw IOException("FTP server refused connection: ${client.replyString.trim()}")
        }
        val user = server.username.ifBlank { "anonymous" }
        val pass = credentials.password.orEmpty()
        if (!client.login(user, pass)) {
            client.disconnect()
            throw IOException("FTP login failed for user '$user': ${client.replyString.trim()}")
        }
        if (client is FTPSClient) {
            client.execPBSZ(0)
            client.execPROT("P")
        }
        client.enterLocalPassiveMode()
        client.setFileType(FTP.BINARY_FILE_TYPE)
        return client
    }

    override suspend fun testConnection(): ConnectionTestResult = withContext(Dispatchers.IO) {
        runCatching {
            val client = openClient()
            try {
                val root = normalizeRemotePath(server.basePath)
                if (!client.changeWorkingDirectory(root)) {
                    throw IOException("Cannot access directory '$root': ${client.replyString.trim()}")
                }
                val supportsResume = client.hasFeature("REST", "STREAM") || client.hasFeature("REST")
                val protocolLabel = if (server.protocol == ProtocolType.FTPS || server.useTls) "FTPS" else "FTP"
                ConnectionTestResult.Success(
                    message = "Connected via $protocolLabel to $root",
                    supportsResume = supportsResume,
                )
            } finally {
                runCatching { client.logout() }
                runCatching { client.disconnect() }
            }
        }.getOrElse { ex ->
            ConnectionTestResult.Failure(ex.message ?: "FTP connection failed")
        }
    }

    override suspend fun list(path: String): List<RemoteEntry> = withContext(Dispatchers.IO) {
        val client = openClient()
        try {
            val target = normalizeRemotePath(path)
            val files = client.listFiles(target) ?: emptyArray()
            files.filter { it.name != "." && it.name != ".." }
                .map { ftpFile ->
                    RemoteEntry(
                        path = joinRemotePath(target, ftpFile.name),
                        name = ftpFile.name,
                        isDirectory = ftpFile.isDirectory,
                        sizeBytes = if (ftpFile.isDirectory) -1L else ftpFile.size,
                        lastModifiedEpochMs = ftpFile.timestamp?.timeInMillis ?: 0L,
                    )
                }
        } finally {
            runCatching { client.logout() }
            runCatching { client.disconnect() }
        }
    }

    override suspend fun stat(path: String): RemoteEntry? = withContext(Dispatchers.IO) {
        val client = openClient()
        try {
            val target = normalizeRemotePath(path)
            val file = client.mlistFile(target)
            if (file != null) {
                return@withContext RemoteEntry(
                    path = target,
                    name = target.substringAfterLast('/'),
                    isDirectory = file.isDirectory,
                    sizeBytes = if (file.isDirectory) -1L else file.size,
                    lastModifiedEpochMs = file.timestamp?.timeInMillis ?: 0L,
                )
            }
            val parent = target.substringBeforeLast('/').ifEmpty { "/" }
            val name = target.substringAfterLast('/')
            client.listFiles(parent)
                ?.firstOrNull { it.name == name }
                ?.let {
                    RemoteEntry(
                        path = target,
                        name = it.name,
                        isDirectory = it.isDirectory,
                        sizeBytes = if (it.isDirectory) -1L else it.size,
                        lastModifiedEpochMs = it.timestamp?.timeInMillis ?: 0L,
                    )
                }
        } finally {
            runCatching { client.logout() }
            runCatching { client.disconnect() }
        }
    }

    override suspend fun openStreamFromOffset(path: String, offsetBytes: Long): RemoteStream =
        withContext(Dispatchers.IO) {
            val client = openClient()
            val target = normalizeRemotePath(path)
            val remoteSize = runCatching { client.mlistFile(target)?.size ?: -1L }.getOrDefault(-1L)
            val effectiveOffset = if (offsetBytes > 0L) {
                client.restartOffset = offsetBytes
                offsetBytes
            } else {
                0L
            }
            val stream = client.retrieveFileStream(target)
                ?: run {
                    val reply = client.replyString.trim()
                    runCatching { client.logout() }
                    runCatching { client.disconnect() }
                    throw IOException("Failed to open FTP stream for '$target': $reply")
                }
            val remaining = if (remoteSize > 0L) (remoteSize - effectiveOffset).coerceAtLeast(0L) else -1L
            RemoteStream(
                inputStream = stream,
                contentLength = remaining,
                resumedFromOffset = effectiveOffset,
                closeAction = {
                    runCatching { client.completePendingCommand() }
                    runCatching { client.logout() }
                    runCatching { client.disconnect() }
                },
            )
        }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 30_000
    }
}
