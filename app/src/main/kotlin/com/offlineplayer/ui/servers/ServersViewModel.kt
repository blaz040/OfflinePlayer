package com.offlineplayer.ui.servers

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.offlineplayer.core.database.CredentialStore
import com.offlineplayer.core.database.ServerDao
import com.offlineplayer.core.database.ServerEntity
import com.offlineplayer.core.model.ConnectionTestResult
import com.offlineplayer.core.model.ProtocolType
import com.offlineplayer.core.model.ServerConfig
import com.offlineplayer.core.model.ServerCredentials
import com.offlineplayer.core.protocols.MediaSourceFactory
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

data class ServerFormState(
    val id: String? = null,
    val name: String = "",
    val protocol: ProtocolType = ProtocolType.SFTP,
    val host: String = "",
    val port: String = ProtocolType.SFTP.defaultPort.toString(),
    val basePath: String = "/",
    val username: String = "",
    val password: String = "",
    val sshPrivateKey: String = "",
    val sshPassphrase: String = "",
    val apiToken: String = "",
    val useTls: Boolean = false,
    val hostKeyFingerprint: String = "",
    val credentialRef: String? = null,
    val jellyfinUserId: String? = null,
)

@HiltViewModel
class ServersViewModel @Inject constructor(
    private val serverDao: ServerDao,
    private val credentialStore: CredentialStore,
) : ViewModel() {

    val servers: StateFlow<List<ServerConfig>> = serverDao.observeAll()
        .map { list -> list.map { it.toModel() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val testMessage = MutableStateFlow<String?>(null)
    val testingServerId = MutableStateFlow<String?>(null)

    fun saveServer(form: ServerFormState) {
        viewModelScope.launch {
            val id = form.id ?: UUID.randomUUID().toString()
            val credRef = form.credentialRef ?: "srv_cred_$id"
            val config = ServerConfig(
                id = id,
                name = form.name.trim().ifEmpty { "${form.protocol.displayName} ${form.host.trim()}" },
                protocol = form.protocol,
                host = form.host.trim(),
                port = form.port.toIntOrNull() ?: form.protocol.defaultPort,
                basePath = form.basePath.trim().ifEmpty { "/" },
                username = form.username.trim(),
                useTls = form.useTls || form.protocol == ProtocolType.FTPS,
                hostKeyFingerprint = form.hostKeyFingerprint.trim().ifEmpty { null },
                credentialRef = credRef,
                jellyfinUserId = form.jellyfinUserId,
            )
            val existing = credentialStore.get(credRef)
            val credentials = ServerCredentials(
                password = form.password.ifEmpty { existing.password },
                sshPrivateKey = form.sshPrivateKey.ifEmpty { existing.sshPrivateKey },
                sshPassphrase = form.sshPassphrase.ifEmpty { existing.sshPassphrase },
                apiToken = form.apiToken.ifEmpty { existing.apiToken },
            )
            credentialStore.save(credRef, credentials)
            serverDao.upsert(ServerEntity.fromModel(config))
            testMessage.value = "Saved ${config.name}"
        }
    }

    fun deleteServer(server: ServerConfig) {
        viewModelScope.launch {
            serverDao.deleteById(server.id)
            credentialStore.delete(server.credentialRef)
        }
    }

    fun testConnection(server: ServerConfig) {
        viewModelScope.launch {
            testingServerId.value = server.id
            testMessage.value = "Testing ${server.name}..."
            val credentials = credentialStore.get(server.credentialRef)
            val provider = MediaSourceFactory.create(server, credentials)
            try {
                when (val result = provider.testConnection()) {
                    is ConnectionTestResult.Success -> {
                        if (result.resolvedUserId != null || result.resolvedToken != null) {
                            val updatedServer = server.copy(
                                jellyfinUserId = result.resolvedUserId ?: server.jellyfinUserId,
                            )
                            serverDao.upsert(ServerEntity.fromModel(updatedServer))
                            if (result.resolvedToken != null) {
                                credentialStore.save(
                                    server.credentialRef,
                                    credentials.copy(apiToken = result.resolvedToken),
                                )
                            }
                        }
                        val resumeNote = if (result.supportsResume) "Resume supported" else "Resume unavailable"
                        testMessage.value = "${result.message} ($resumeNote)"
                    }

                    is ConnectionTestResult.Failure -> {
                        testMessage.value = "Failed: ${result.reason}"
                    }
                }
            } finally {
                runCatching { provider.close() }
                testingServerId.value = null
            }
        }
    }

    fun clearMessage() {
        testMessage.value = null
    }
}
