package com.offlineplayer.core.protocols

import com.offlineplayer.core.model.ConnectionTestResult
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
    fun fetchesMoviesSeriesSeasonsAndExternalSubtitlesFromRestApi() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "Items": [
                    {
                      "Id": "mov-1",
                      "Name": "Arrival",
                      "Type": "Movie",
                      "Path": "/media/Movies/Arrival (2016)/Arrival.2016.mkv",
                      "ProductionYear": 2016,
                      "Overview": "Linguist meets aliens.",
                      "MediaSources": [{
                        "Id": "src-1",
                        "Size": 2500000,
                        "MediaStreams": [{
                          "Type": "Subtitle",
                          "Index": 2,
                          "Codec": "subrip",
                          "Language": "sl",
                          "IsExternal": true
                        }]
                      }]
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
                      "Path": "/media/Shows/Andor/Season 01/Andor.S01E01.mkv",
                      "IndexNumber": 1,
                      "ParentIndexNumber": 1,
                      "MediaSources": [{"Id": "ep-src-1", "Size": 900000}]
                    }
                  ]
                }
                """.trimIndent()
            )
        )

        val catalog = provider.fetchCatalog()
        assertEquals(1, catalog.movies.size)
        val movie = catalog.movies.first()
        assertEquals("Arrival", movie.title)
        assertEquals("Arrival.2016.mkv", movie.fileNameHint)
        assertEquals(2500000L, movie.sizeBytes)
        assertEquals(1, movie.sidecars.size)
        assertEquals("/Videos/mov-1/src-1/Subtitles/2/Stream.srt", movie.sidecars.first().remotePath)
        assertEquals("sl", movie.sidecars.first().language)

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

    @Test
    fun downloadsExternalSubtitleStreamAndMarksPlayed() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("SUBCONTENT"))
        provider.openStreamFromOffset("/Videos/mov-1/src-1/Subtitles/2/Stream.srt", 0L).use { stream ->
            assertEquals("SUBCONTENT", stream.inputStream.bufferedReader().readText())
        }
        assertEquals("/Videos/mov-1/src-1/Subtitles/2/Stream.srt", server.takeRequest().path)

        server.enqueue(MockResponse().setResponseCode(200))
        assertTrue(provider.markPlayed("mov-1"))
        val playedReq = server.takeRequest()
        assertEquals("POST", playedReq.method)
        assertEquals("/Users/user-123/PlayedItems/mov-1", playedReq.path)
    }

    @Test
    fun resolvesUserViaUsersListWhenApiKeyGets400OnUsersMe() = runTest {
        val apiKeyConfig = ServerConfig(
            id = "jf-key",
            name = "API Key Jellyfin",
            protocol = ProtocolType.JELLYFIN,
            host = server.hostName,
            port = server.port,
            basePath = "/",
            username = "blaz",
            useTls = false,
            credentialRef = "cred-key",
            jellyfinUserId = null,
        )
        val keyProvider = JellyfinSourceProvider(apiKeyConfig, ServerCredentials(apiToken = "static-api-key"))
        server.enqueue(MockResponse().setResponseCode(400).setBody("User context required"))
        server.enqueue(
            MockResponse().setBody(
                """[{"Id":"u-other","Name":"guest"},{"Id":"u-blaz","Name":"Blaz"}]"""
            )
        )
        server.enqueue(MockResponse().setBody("""{"ServerName":"MyNAS"}"""))

        val result = keyProvider.testConnection()
        assertTrue(result is ConnectionTestResult.Success)
        assertEquals("u-blaz", (result as ConnectionTestResult.Success).resolvedUserId)
        assertEquals("/Users/Me", server.takeRequest().path)
        assertEquals("/Users", server.takeRequest().path)
        assertEquals("/System/Info/Public", server.takeRequest().path)
    }

    @Test
    fun rejectsBlankUsernameWithoutTokenWithClearMessage() = runTest {
        val emptyConfig = ServerConfig(
            id = "jf-empty",
            name = "Empty",
            protocol = ProtocolType.JELLYFIN,
            host = server.hostName,
            port = server.port,
            username = "",
            useTls = false,
            credentialRef = "cred-empty",
        )
        val emptyProvider = JellyfinSourceProvider(emptyConfig, ServerCredentials())
        val result = emptyProvider.testConnection()
        assertTrue(result is ConnectionTestResult.Failure)
        assertTrue((result as ConnectionTestResult.Failure).reason.contains("username"))
    }

    @Test
    fun includesServerBodySnippetOnHttp400Failure() = runTest {
        val loginConfig = ServerConfig(
            id = "jf-login",
            name = "Login",
            protocol = ProtocolType.JELLYFIN,
            host = server.hostName,
            port = server.port,
            username = "blaz",
            useTls = false,
            credentialRef = "cred-login",
        )
        val loginProvider = JellyfinSourceProvider(loginConfig, ServerCredentials(password = "pw"))
        server.enqueue(MockResponse().setResponseCode(400).setBody("Missing Authorization Header"))

        val result = loginProvider.testConnection()
        assertTrue(result is ConnectionTestResult.Failure)
        val reason = (result as ConnectionTestResult.Failure).reason
        assertTrue(reason.contains("400"))
        assertTrue(reason.contains("Missing Authorization Header"))
    }

    @Test
    fun preservesFullEpisodeNamesAndGroupsBySeasonIdWithNaturalOrder() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "Items": [
                    {
                      "Id": "ser-op",
                      "Name": "One Piece",
                      "Type": "Series"
                    }
                  ]
                }
                """.trimIndent()
            )
        )
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "Items": [
                    {"Id": "sea-wano", "Name": "Wano", "IndexNumber": 1},
                    {"Id": "sea-egghead", "Name": "Egghead", "IndexNumber": 1}
                  ]
                }
                """.trimIndent()
            )
        )
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "Items": [
                    {
                      "Id": "ep-10",
                      "Name": "wano_10",
                      "SeasonId": "sea-wano",
                      "Path": "/media/One Piece/Wano/wano_10.mkv",
                      "MediaSources": [{"Id": "s10", "Size": 1000}]
                    },
                    {
                      "Id": "ep-20",
                      "Name": "wano_20",
                      "SeasonId": "sea-wano",
                      "Path": "/media/One Piece/Wano/wano_20.mkv",
                      "MediaSources": [{"Id": "s20", "Size": 2000}]
                    },
                    {
                      "Id": "ep-2",
                      "Name": "wano_2",
                      "SeasonId": "sea-wano",
                      "Path": "/media/One Piece/Wano/wano_2.mkv",
                      "MediaSources": [{"Id": "s2", "Size": 1500}]
                    },
                    {
                      "Id": "ep-e1",
                      "Name": "egghead_1",
                      "SeasonId": "sea-egghead",
                      "Path": "/media/One Piece/Egghead/egghead_1.mkv",
                      "MediaSources": [{"Id": "se1", "Size": 1200}]
                    }
                  ]
                }
                """.trimIndent()
            )
        )

        val catalog = provider.fetchCatalog()
        val series = catalog.series.single()
        assertEquals(2, series.seasons.size)
        val wano = series.seasons.first { it.title == "Wano" }
        assertEquals(listOf("wano_2", "wano_10", "wano_20"), wano.episodes.map { it.title })
        assertEquals(listOf("wano_2.mkv", "wano_10.mkv", "wano_20.mkv"), wano.episodes.map { it.fileNameHint })
        assertEquals(listOf("wano_2", "wano_10", "wano_20"), wano.episodes.map { it.browseDisplayTitle() })
        val egghead = series.seasons.first { it.title == "Egghead" }
        assertEquals(listOf("egghead_1"), egghead.episodes.map { it.title })
    }
}
