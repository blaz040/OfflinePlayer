package com.offlineplayer.desktop

import com.offlineplayer.core.model.DownloadTask
import com.offlineplayer.core.model.LocalMediaItem
import com.offlineplayer.core.model.ServerConfig
import com.offlineplayer.core.model.ServerCredentials
import com.offlineplayer.core.model.SyncPolicy
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions

@Serializable
data class DesktopPersistedState(
    val servers: List<ServerConfig> = emptyList(),
    val tasks: List<DownloadTask> = emptyList(),
    val localMedia: List<LocalMediaItem> = emptyList(),
    val policy: SyncPolicy = SyncPolicy(),
    val downloadDir: String? = null,
)

class DesktopStateStore(
    private val baseDir: File = DesktopPlatform.configDir(),
) {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
    }

    private val stateFile = File(baseDir, "state.json")
    private val credentialsFile = File(baseDir, "credentials.json")

    @Synchronized
    fun loadState(): DesktopPersistedState {
        if (!stateFile.exists()) return DesktopPersistedState()
        return runCatching {
            json.decodeFromString<DesktopPersistedState>(stateFile.readText())
        }.getOrDefault(DesktopPersistedState())
    }

    @Synchronized
    fun saveState(state: DesktopPersistedState) {
        writeAtomic(stateFile, json.encodeToString(state), restrictPermissions = false)
    }

    @Synchronized
    fun loadCredentialsMap(): Map<String, ServerCredentials> {
        if (!credentialsFile.exists()) return emptyMap()
        return runCatching {
            json.decodeFromString<Map<String, ServerCredentials>>(credentialsFile.readText())
        }.getOrDefault(emptyMap())
    }

    @Synchronized
    fun getCredentials(credentialRef: String): ServerCredentials =
        loadCredentialsMap()[credentialRef] ?: ServerCredentials()

    @Synchronized
    fun saveCredentials(credentialRef: String, credentials: ServerCredentials) {
        val next = loadCredentialsMap().toMutableMap()
        next[credentialRef] = credentials
        writeAtomic(credentialsFile, json.encodeToString(next), restrictPermissions = true)
    }

    @Synchronized
    fun deleteCredentials(credentialRef: String) {
        val next = loadCredentialsMap().toMutableMap()
        if (next.remove(credentialRef) != null) {
            writeAtomic(credentialsFile, json.encodeToString(next), restrictPermissions = true)
        }
    }

    private fun writeAtomic(target: File, content: String, restrictPermissions: Boolean) {
        target.parentFile?.mkdirs()
        val temp = File(target.parentFile, "${target.name}.tmp")
        temp.writeText(content)
        if (restrictPermissions) {
            restrictPosixOwnerOnly(temp)
        }
        runCatching {
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        }.onFailure {
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        if (restrictPermissions) {
            restrictPosixOwnerOnly(target)
        }
    }

    private fun restrictPosixOwnerOnly(file: File) {
        runCatching {
            Files.setPosixFilePermissions(file.toPath(), PosixFilePermissions.fromString("rw-------"))
        }
    }
}
