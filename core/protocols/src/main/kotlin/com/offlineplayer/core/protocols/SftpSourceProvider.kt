package com.offlineplayer.core.protocols

import com.offlineplayer.core.model.ConnectionTestResult
import com.offlineplayer.core.model.RemoteEntry
import com.offlineplayer.core.model.ServerConfig
import com.offlineplayer.core.model.ServerCredentials
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.sftp.FileMode
import net.schmizz.sshj.sftp.OpenMode
import net.schmizz.sshj.sftp.SFTPClient
import net.schmizz.sshj.transport.verification.HostKeyVerifier
import net.schmizz.sshj.userauth.keyprovider.KeyProvider
import net.schmizz.sshj.userauth.password.PasswordFinder
import net.schmizz.sshj.userauth.password.Resource
import org.slf4j.LoggerFactory
import java.io.IOException
import java.security.PublicKey
import java.util.EnumSet

class SftpSourceProvider(
    override val server: ServerConfig,
    private val credentials: ServerCredentials,
) : MediaSourceProvider {

    private val logger = LoggerFactory.getLogger(SftpSourceProvider::class.java)

    private fun openSsh(): SSHClient {
        CryptoProviderSetup.ensureBouncyCastle()
        val ssh = SSHClient()
        ssh.connectTimeout = CONNECT_TIMEOUT_MS
        ssh.timeout = READ_TIMEOUT_MS

        val pinned = server.hostKeyFingerprint?.trim().orEmpty()
        ssh.addHostKeyVerifier(
            object : HostKeyVerifier {
                override fun verify(hostname: String, port: Int, key: PublicKey): Boolean {
                    val actual = net.schmizz.sshj.common.SecurityUtils.getFingerprint(key)
                    if (pinned.isEmpty()) {
                        logger.warn("Accepting unpinned SSH host key for {}:{} -> {}", hostname, port, actual)
                        return true
                    }
                    return actual.equals(pinned, ignoreCase = true)
                }

                override fun findExistingAlgorithms(hostname: String, port: Int): List<String> = emptyList()
            }
        )

        ssh.connect(server.host, server.port)
        val user = server.username
        val privateKey = credentials.sshPrivateKey?.trim().orEmpty()
        if (privateKey.isNotEmpty()) {
            val passwordFinder: PasswordFinder? = credentials.sshPassphrase?.takeIf { it.isNotEmpty() }?.let { pass ->
                object : PasswordFinder {
                    override fun reqPassword(resource: Resource<*>?): CharArray = pass.toCharArray()
                    override fun shouldRetry(resource: Resource<*>?): Boolean = false
                }
            }
            val keyProvider: KeyProvider = ssh.loadKeys(privateKey, null, passwordFinder)
            ssh.authPublickey(user, keyProvider)
        } else if (!credentials.password.isNullOrEmpty()) {
            ssh.authPassword(user, credentials.password)
        } else {
            runCatching { ssh.disconnect() }
            throw IOException("SFTP requires either a password or an SSH private key")
        }
        return ssh
    }

    override suspend fun testConnection(): ConnectionTestResult = withContext(Dispatchers.IO) {
        runCatching {
            val ssh = openSsh()
            val sftp = ssh.newSFTPClient()
            try {
                val root = normalizeRemotePath(server.basePath)
                sftp.stat(root)
                ConnectionTestResult.Success(
                    message = "Connected via SFTP to $root",
                    supportsResume = true,
                )
            } finally {
                runCatching { sftp.close() }
                runCatching { ssh.disconnect() }
            }
        }.getOrElse { ex ->
            ConnectionTestResult.Failure(ex.message ?: "SFTP connection failed")
        }
    }

    override suspend fun list(path: String): List<RemoteEntry> = withContext(Dispatchers.IO) {
        val ssh = openSsh()
        val sftp: SFTPClient = ssh.newSFTPClient()
        try {
            val target = normalizeRemotePath(path)
            sftp.ls(target)
                .filter { it.name != "." && it.name != ".." }
                .map { info ->
                    val isDir = info.isDirectory || info.attributes.type == FileMode.Type.DIRECTORY
                    RemoteEntry(
                        path = joinRemotePath(target, info.name),
                        name = info.name,
                        isDirectory = isDir,
                        sizeBytes = if (isDir) -1L else info.attributes.size,
                        lastModifiedEpochMs = info.attributes.mtime * 1000L,
                    )
                }
        } finally {
            runCatching { sftp.close() }
            runCatching { ssh.disconnect() }
        }
    }

    override suspend fun stat(path: String): RemoteEntry? = withContext(Dispatchers.IO) {
        val ssh = openSsh()
        val sftp = ssh.newSFTPClient()
        try {
            val target = normalizeRemotePath(path)
            val attrs = runCatching { sftp.stat(target) }.getOrNull() ?: return@withContext null
            val isDir = attrs.type == FileMode.Type.DIRECTORY
            RemoteEntry(
                path = target,
                name = target.substringAfterLast('/'),
                isDirectory = isDir,
                sizeBytes = if (isDir) -1L else attrs.size,
                lastModifiedEpochMs = attrs.mtime * 1000L,
            )
        } finally {
            runCatching { sftp.close() }
            runCatching { ssh.disconnect() }
        }
    }

    override suspend fun openStreamFromOffset(path: String, offsetBytes: Long): RemoteStream =
        withContext(Dispatchers.IO) {
            val ssh = openSsh()
            val sftp = ssh.newSFTPClient()
            val target = normalizeRemotePath(path)
            try {
                val remoteSize = sftp.stat(target).size
                val effectiveOffset = offsetBytes.coerceAtLeast(0L).coerceAtMost(remoteSize)
                val remoteFile = sftp.open(target, EnumSet.of(OpenMode.READ))
                val stream = remoteFile.ReadAheadRemoteFileInputStream(16, effectiveOffset)
                RemoteStream(
                    inputStream = stream,
                    contentLength = (remoteSize - effectiveOffset).coerceAtLeast(0L),
                    resumedFromOffset = effectiveOffset,
                    closeAction = {
                        runCatching { remoteFile.close() }
                        runCatching { sftp.close() }
                        runCatching { ssh.disconnect() }
                    },
                )
            } catch (ex: Throwable) {
                runCatching { sftp.close() }
                runCatching { ssh.disconnect() }
                throw ex
            }
        }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 30_000
    }
}
