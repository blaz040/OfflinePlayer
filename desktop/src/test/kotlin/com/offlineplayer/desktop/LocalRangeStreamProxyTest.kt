package com.offlineplayer.desktop

import com.offlineplayer.core.model.ConnectionTestResult
import com.offlineplayer.core.model.ProtocolType
import com.offlineplayer.core.model.RemoteEntry
import com.offlineplayer.core.model.ServerConfig
import com.offlineplayer.core.protocols.MediaSourceProvider
import com.offlineplayer.core.protocols.RemoteStream
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URI

class LocalRangeStreamProxyTest {

    private class MemoryProvider(private val bytes: ByteArray) : MediaSourceProvider {
        override val server = ServerConfig("s", "mem", ProtocolType.SFTP, "127.0.0.1", credentialRef = "c")
        override suspend fun testConnection(): ConnectionTestResult = ConnectionTestResult.Success("ok", true)
        override suspend fun list(path: String): List<RemoteEntry> = emptyList()
        override suspend fun stat(path: String): RemoteEntry =
            RemoteEntry(path, "clip.mkv", false, bytes.size.toLong())
        override suspend fun openStreamFromOffset(path: String, offsetBytes: Long): RemoteStream {
            val start = offsetBytes.toInt().coerceIn(0, bytes.size)
            val slice = bytes.copyOfRange(start, bytes.size)
            return RemoteStream(ByteArrayInputStream(slice), slice.size.toLong(), start.toLong())
        }
    }

    @Test
    fun servesHeadFullGetRange206AndRejectsInvalidToken() {
        val data = "0123456789ABCDEF".toByteArray()
        LocalRangeStreamProxy().use { proxy ->
            val url = proxy.register(MemoryProvider(data), "/clip.mkv", data.size.toLong(), "clip.mkv")

            val headConn = URI(url).toURL().openConnection() as HttpURLConnection
            headConn.requestMethod = "HEAD"
            assertEquals(200, headConn.responseCode)
            assertEquals("bytes", headConn.getHeaderField("Accept-Ranges"))
            assertEquals(data.size.toString(), headConn.getHeaderField("Content-Length"))
            headConn.disconnect()

            val rangeConn = URI(url).toURL().openConnection() as HttpURLConnection
            rangeConn.setRequestProperty("Range", "bytes=4-9")
            assertEquals(206, rangeConn.responseCode)
            assertEquals("bytes 4-9/16", rangeConn.getHeaderField("Content-Range"))
            assertEquals("456789", rangeConn.inputStream.bufferedReader().readText())
            rangeConn.disconnect()

            val badConn = URI("http://127.0.0.1:${proxy.port}/stream/invalid-token/clip.mkv").toURL().openConnection() as HttpURLConnection
            assertEquals(404, badConn.responseCode)
            badConn.disconnect()
        }
    }
}
