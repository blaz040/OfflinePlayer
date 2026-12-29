package com.offlineplayer.core.protocols

import com.offlineplayer.core.model.ProtocolType
import com.offlineplayer.core.model.ServerConfig
import com.offlineplayer.core.model.ServerCredentials
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class WebDavSourceProviderTest {

    private lateinit var server: MockWebServer
    private lateinit var provider: WebDavSourceProvider

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val config = ServerConfig(
            id = "srv-1",
            name = "Test WebDAV",
            protocol = ProtocolType.WEBDAV,
            host = server.hostName,
            port = server.port,
            basePath = "/media",
            username = "user",
            useTls = false,
            credentialRef = "cred-1",
        )
        provider = WebDavSourceProvider(config, ServerCredentials(password = "pass"))
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun listsEntriesFromPropfindMultiStatus() = runTest {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <d:multistatus xmlns:d="DAV:">
              <d:response>
                <d:href>/media/</d:href>
                <d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop></d:propstat>
              </d:response>
              <d:response>
                <d:href>/media/Movies/</d:href>
                <d:propstat><d:prop>
                  <d:displayname>Movies</d:displayname>
                  <d:resourcetype><d:collection/></d:resourcetype>
                </d:prop></d:propstat>
              </d:response>
              <d:response>
                <d:href>/media/Sample.mkv</d:href>
                <d:propstat><d:prop>
                  <d:displayname>Sample.mkv</d:displayname>
                  <d:resourcetype/>
                  <d:getcontentlength>4096</d:getcontentlength>
                  <d:getetag>"abc123"</d:getetag>
                </d:prop></d:propstat>
              </d:response>
            </d:multistatus>
        """.trimIndent()
        server.enqueue(MockResponse().setResponseCode(207).setBody(xml))

        val entries = provider.list("/media")
        assertEquals(2, entries.size)
        assertTrue(entries[0].isDirectory)
        assertEquals("Movies", entries[0].name)
        assertFalse(entries[1].isDirectory)
        assertEquals(4096L, entries[1].sizeBytes)
        assertEquals("\"abc123\"", entries[1].etag)

        val recorded = server.takeRequest()
        assertEquals("PROPFIND", recorded.method)
        assertEquals("1", recorded.getHeader("Depth"))
    }

    @Test
    fun resumesDownloadUsingHttpRangeHeader() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setBody("WORLD")
                .addHeader("Content-Range", "bytes 5-9/10")
        )

        provider.openStreamFromOffset("/media/test.bin", offsetBytes = 5L).use { stream ->
            assertEquals(5L, stream.resumedFromOffset)
            assertEquals("WORLD", stream.inputStream.bufferedReader().readText())
        }

        val recorded = server.takeRequest()
        assertEquals("bytes=5-", recorded.getHeader("Range"))
    }
}
