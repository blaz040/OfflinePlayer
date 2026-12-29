package com.offlineplayer.core.protocols

import com.offlineplayer.core.model.ProtocolType
import com.offlineplayer.core.model.ServerConfig
import com.offlineplayer.core.model.ServerCredentials
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class JellyfinSourceProviderTest {

    private lateinit var server: MockWebServer
    private lateinit var provider: JellyfinSourceProvider

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val config = ServerConfig(
            id = "jf-1",
            name = "Home Jellyfin",
            protocol = ProtocolType.JELLYFIN,
            host = server.hostName,
            port = server.port,
            basePath = "/",
            username = "blaz",
            useTls = false,
            credentialRef = "cred-jf",
            jellyfinUserId = "user-123",
        )
        provider = JellyfinSourceProvider(config, ServerCredentials(apiToken = "tok-xyz"))
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun fetchesMoviesAndSeriesSeasonsFromRestApi() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "Items": [
                    {
                      "Id": "mov-1",
                      "Name": "Arrival",
                      "Type": "Movie",
                      "ProductionYear": 2016,
                      "Overview": "Linguist meets aliens.",
                      "MediaSources": [{"Size": 2500000}]
                    },
                    {
                      "Id": "ser-1",
                      "Name": "Andor",
                      "Type": "Series",
                      "Overview": "Rebellion begins."
                    }
                  ]
                }
                """.trimIndent()
            )
        )
        server.enqueue(
            MockResponse().setBody(
                """{"Items": [{"Id": "sea-1", "Name": "Season 1", "IndexNumber": 1}]}"""
            )
        )
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "Items": [
                    {
                      "Id": "ep-1",
                      "Name": "Kassa",
                      "IndexNumber": 1,
                      "ParentIndexNumber": 1,
                      "MediaSources": [{"Size": 900000}]
                    }
                  ]
                }
                """.trimIndent()
            )
        )

        val catalog = provider.fetchCatalog()
        assertEquals(1, catalog.movies.size)
        assertEquals("Arrival", catalog.movies.first().title)
        assertEquals(2500000L, catalog.movies.first().sizeBytes)
        assertEquals(1, catalog.series.size)
        assertEquals("Andor", catalog.series.first().title)
        assertEquals("Kassa", catalog.series.first().seasons.first().episodes.first().title)

        val req1 = server.takeRequest()
        assertTrue(req1.getHeader("Authorization")?.contains("Token=\"tok-xyz\"") == true)
    }

    @Test
    fun downloadsRawOriginalFileWithRangeHeader() = runTest {
        server.enqueue(MockResponse().setResponseCode(206).setBody("RAWBYTES"))

        provider.openStreamFromOffset("mov-1", offsetBytes = 1024L).use { stream ->
            assertEquals(1024L, stream.resumedFromOffset)
            assertEquals("RAWBYTES", stream.inputStream.bufferedReader().readText())
        }

        val req = server.takeRequest()
        assertEquals("/Items/mov-1/Download", req.path)
        assertEquals("bytes=1024-", req.getHeader("Range"))
    }
}
