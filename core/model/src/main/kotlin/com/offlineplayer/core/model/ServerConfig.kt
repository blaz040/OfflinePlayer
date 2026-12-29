package com.offlineplayer.core.model

import kotlinx.serialization.Serializable

@Serializable
data class ServerConfig(
    val id: String,
    val name: String,
    val protocol: ProtocolType,
    val host: String,
    val port: Int = protocol.defaultPort,
    val basePath: String = protocol.defaultBasePath,
    val username: String = "",
    val useTls: Boolean = protocol == ProtocolType.FTPS || protocol == ProtocolType.WEBDAV,
    val hostKeyFingerprint: String? = null,
    val credentialRef: String,
    val jellyfinUserId: String? = null,
)

@Serializable
data class ServerCredentials(
    val password: String? = null,
    val sshPrivateKey: String? = null,
    val sshPassphrase: String? = null,
    val apiToken: String? = null,
)

sealed interface ConnectionTestResult {
    data class Success(
        val message: String,
        val supportsResume: Boolean,
        val resolvedUserId: String? = null,
        val resolvedToken: String? = null,
    ) : ConnectionTestResult

    data class Failure(val reason: String) : ConnectionTestResult
}
