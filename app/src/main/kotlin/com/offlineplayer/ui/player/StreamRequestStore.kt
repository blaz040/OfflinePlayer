package com.offlineplayer.ui.player

import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

data class RemoteStreamRequest(
    val serverId: String,
    val title: String,
    val remotePath: String,
    val sizeBytes: Long,
)

@Singleton
class StreamRequestStore @Inject constructor() {
    private val requests = ConcurrentHashMap<String, RemoteStreamRequest>()

    fun put(request: RemoteStreamRequest): String {
        val id = UUID.randomUUID().toString()
        requests[id] = request
        return id
    }

    fun get(id: String): RemoteStreamRequest? = requests[id]

    fun remove(id: String) {
        requests.remove(id)
    }
}
