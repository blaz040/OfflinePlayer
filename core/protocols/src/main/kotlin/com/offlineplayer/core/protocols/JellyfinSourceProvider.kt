package com.offlineplayer.core.protocols

import com.offlineplayer.core.model.CatalogEpisode
import com.offlineplayer.core.model.CatalogMovie
import com.offlineplayer.core.model.CatalogSeason
import com.offlineplayer.core.model.CatalogSeries
import com.offlineplayer.core.model.CatalogSnapshot
import com.offlineplayer.core.model.ConnectionTestResult
import com.offlineplayer.core.model.RemoteEntry
import com.offlineplayer.core.model.ServerConfig
import com.offlineplayer.core.model.ServerCredentials
import com.offlineplayer.core.model.SubtitleSidecar
import com.offlineplayer.core.model.naturalCompare
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/**
 * Native Jellyfin REST API connector requiring ZERO server-side plugins and ZERO transcoding.
 * Downloads original raw files via GET /Items/{itemId}/Download with HTTP Range resume support.
 */
class JellyfinSourceProvider(
    override val server: ServerConfig,
    private val credentials: ServerCredentials,
    private val client: OkHttpClient = WebDavSourceProvider.defaultOkHttpClient(),
) : MediaSourceProvider {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Volatile
    private var activeToken: String? = credentials.apiToken?.takeIf { it.isNotBlank() }

    @Volatile
    private var activeUserId: String? = server.jellyfinUserId?.takeIf { it.isNotBlank() }

    private fun baseUrl(): String = HttpEndpointResolver.resolveBaseUrl(server)

    private fun authHeaderValue(token: String?): String {
        val osName = System.getProperty("os.name").orEmpty()
            .replace(Regex("""[^A-Za-z0-9._ -]"""), "")
            .trim()
            .ifEmpty { "Device" }
        val base = "MediaBrowser Client=\"OfflinePlayer\", Device=\"$osName\", DeviceId=\"offlineplayer-$osName\", Version=\"0.3.4\""
        return if (!token.isNullOrBlank()) "$base, Token=\"$token\"" else base
    }

    private fun bodySnippet(raw: String?): String {
        val clean = raw.orEmpty().replace(Regex("""\s+"""), " ").trim()
        return if (clean.isEmpty()) "" else " - ${clean.take(180)}"
    }

    private suspend fun ensureAuthenticated(): Pair<String, String> {
        val existingToken = activeToken
        val existingUserId = activeUserId
        if (!existingToken.isNullOrBlank() && !existingUserId.isNullOrBlank()) {
            return existingToken to existingUserId
        }
        return withContext(Dispatchers.IO) {
            if (!existingToken.isNullOrBlank()) {
                val meUrl = "${baseUrl()}/Users/Me"
                val meRequest = Request.Builder()
                    .url(meUrl)
                    .header("Authorization", authHeaderValue(existingToken))
                    .header("Accept", "application/json")
                    .get()
                    .build()
                val meStatus = client.newCall(meRequest).execute().use { resp ->
                    val respBody = resp.body?.string().orEmpty()
                    if (resp.isSuccessful) {
                        val me = json.decodeFromString<JellyfinUserDto>(respBody)
                        activeUserId = me.id
                        return@withContext existingToken to me.id
                    }
                    "${resp.code}${bodySnippet(respBody)}"
                }

                // Dashboard-generated API keys have no user session, so /Users/Me returns 400.
                // Fall back to /Users and match the configured username (or pick the first user).
                val usersUrl = "${baseUrl()}/Users"
                val usersRequest = Request.Builder()
                    .url(usersUrl)
                    .header("Authorization", authHeaderValue(existingToken))
                    .header("Accept", "application/json")
                    .get()
                    .build()
                client.newCall(usersRequest).execute().use { resp ->
                    val respBody = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        throw IOException(
                            "Jellyfin token check failed at $meUrl ($meStatus) and $usersUrl (${resp.code}${bodySnippet(respBody)})"
                        )
                    }
                    val users = json.decodeFromString<List<JellyfinUserDto>>(respBody)
                    val chosen = users.firstOrNull {
                        server.username.isNotBlank() && it.name.equals(server.username.trim(), ignoreCase = true)
                    } ?: users.firstOrNull()
                        ?: throw IOException("No Jellyfin users found at $usersUrl")
                    activeUserId = chosen.id
                    return@withContext existingToken to chosen.id
                }
            }

            if (server.username.isBlank()) {
                throw IOException("Enter a Jellyfin username + password, or an API token.")
            }

            val loginUrl = "${baseUrl()}/Users/AuthenticateByName"
            val bodyJson = json.encodeToString(
                JellyfinAuthRequest.serializer(),
                JellyfinAuthRequest(
                    username = server.username.trim(),
                    password = credentials.password.orEmpty(),
                ),
            )
            val request = Request.Builder()
                .url(loginUrl)
                .header("Authorization", authHeaderValue(null))
                .header("Accept", "application/json")
                .post(bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            client.newCall(request).execute().use { resp ->
                val respBody = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IOException("Jellyfin login failed (${resp.code}) at $loginUrl${bodySnippet(respBody)}")
                }
                val auth = json.decodeFromString<JellyfinAuthResponse>(respBody)
                activeToken = auth.accessToken
                activeUserId = auth.user.id
                auth.accessToken to auth.user.id
            }
        }
    }

    override suspend fun testConnection(): ConnectionTestResult = withContext(Dispatchers.IO) {
        runCatching {
            val (token, userId) = ensureAuthenticated()
            val req = Request.Builder()
                .url("${baseUrl()}/System/Info/Public")
                .header("Authorization", authHeaderValue(token))
                .get()
                .build()
            val serverName = client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("Jellyfin /System/Info/Public failed (${resp.code})")
                runCatching {
                    json.decodeFromString<JellyfinPublicInfo>(resp.body?.string().orEmpty()).serverName
                }.getOrNull() ?: server.name
            }
            ConnectionTestResult.Success(
                message = "Connected to Jellyfin '$serverName' (direct raw download, zero transcoding)",
                supportsResume = true,
                resolvedUserId = userId,
                resolvedToken = token,
            )
        }.getOrElse { ex ->
            ConnectionTestResult.Failure(ex.message ?: "Jellyfin connection failed")
        }
    }

    override suspend fun fetchCatalog(maxDepth: Int): CatalogSnapshot = withContext(Dispatchers.IO) {
        val (token, userId) = ensureAuthenticated()
        val itemsUrl = "${baseUrl()}/Users/$userId/Items" +
            "?Recursive=true&IncludeItemTypes=Movie,Series&Fields=Overview,Path,MediaSources"
        val itemsResp = getJson<JellyfinItemsEnvelope>(itemsUrl, token)

        val movies = mutableListOf<CatalogMovie>()
        val seriesList = mutableListOf<CatalogSeries>()

        for (item in itemsResp.items) {
            when (item.type) {
                "Movie" -> {
                    val primarySource = item.mediaSources.firstOrNull()
                    val size = primarySource?.size ?: -1L
                    val fileNameHint = item.path?.replace('\\', '/')?.substringAfterLast('/')
                        ?.takeIf { it.isNotBlank() }
                        ?: "${item.name}.mkv"
                    val sidecars = extractExternalSubtitles(item.id, primarySource)
                    movies.add(
                        CatalogMovie(
                            mediaKey = "jf:${item.id}",
                            title = item.name,
                            year = item.productionYear,
                            overview = item.overview,
                            remotePath = item.id,
                            remoteItemId = item.id,
                            fileNameHint = fileNameHint,
                            sizeBytes = size,
                            sidecars = sidecars,
                        )
                    )
                }

                "Series" -> {
                    val seasonsResp = getJson<JellyfinItemsEnvelope>(
                        "${baseUrl()}/Shows/${item.id}/Seasons?UserId=$userId",
                        token,
                    )
                    val episodesResp = getJson<JellyfinItemsEnvelope>(
                        "${baseUrl()}/Shows/${item.id}/Episodes?UserId=$userId&Fields=Overview,Path,MediaSources",
                        token,
                    )
                    val seasons = seasonsResp.items
                        .sortedBy { it.indexNumber ?: 0 }
                        .map { seasonDto ->
                            val sNum = seasonDto.indexNumber ?: 1
                            val eps = episodesResp.items
                                .filter { ep ->
                                    if (ep.seasonId != null) ep.seasonId == seasonDto.id
                                    else (ep.parentIndexNumber ?: 1) == sNum
                                }
                                .sortedWith(
                                    compareBy<JellyfinItemDto> { ep ->
                                        ep.indexNumber?.takeIf { it > 0 } ?: Int.MAX_VALUE
                                    }.thenComparator { a, b -> naturalCompare(a.name, b.name) }
                                )
                                .map { ep ->
                                    val primarySource = ep.mediaSources.firstOrNull()
                                    val epFileHint = ep.path?.replace('\\', '/')?.substringAfterLast('/')
                                        ?.takeIf { it.isNotBlank() }
                                        ?: if (ep.indexNumber != null && ep.indexNumber > 0) {
                                            "%s.S%02dE%02d.mkv".format(item.name, sNum, ep.indexNumber)
                                        } else {
                                            "%s.mkv".format(ep.name)
                                        }
                                    CatalogEpisode(
                                        mediaKey = "jf:${ep.id}",
                                        seriesTitle = item.name,
                                        seasonNumber = sNum,
                                        episodeNumber = ep.indexNumber ?: 0,
                                        title = ep.name,
                                        overview = ep.overview,
                                        remotePath = ep.id,
                                        remoteItemId = ep.id,
                                        fileNameHint = epFileHint,
                                        sizeBytes = primarySource?.size ?: -1L,
                                        sidecars = extractExternalSubtitles(ep.id, primarySource),
                                    )
                                }
                            CatalogSeason(
                                seasonNumber = sNum,
                                title = seasonDto.name.ifBlank { "Season $sNum" },
                                episodes = eps,
                            )
                        }
                        .filter { it.episodes.isNotEmpty() }

                    if (seasons.isNotEmpty()) {
                        seriesList.add(
                            CatalogSeries(
                                seriesKey = "jf:${item.id}",
                                title = item.name,
                                overview = item.overview,
                                remoteItemId = item.id,
                                seasons = seasons,
                            )
                        )
                    }
                }
            }
        }

        CatalogSnapshot(
            movies = movies.sortedBy { it.title.lowercase() },
            series = seriesList.sortedBy { it.title.lowercase() },
        )
    }

    override suspend fun list(path: String): List<RemoteEntry> = withContext(Dispatchers.IO) {
        val catalog = fetchCatalog()
        val movieEntries = catalog.movies.map {
            RemoteEntry(
                path = it.remotePath,
                name = it.title,
                isDirectory = false,
                sizeBytes = it.sizeBytes,
                itemId = it.remoteItemId,
            )
        }
        val epEntries = catalog.series.flatMap { s ->
            s.seasons.flatMap { se ->
                se.episodes.map { ep ->
                    RemoteEntry(
                        path = ep.remotePath,
                        name = "${s.title} S%02dE%02d - ${ep.title}".format(ep.seasonNumber, ep.episodeNumber),
                        isDirectory = false,
                        sizeBytes = ep.sizeBytes,
                        itemId = ep.remoteItemId,
                    )
                }
            }
        }
        movieEntries + epEntries
    }

    override suspend fun stat(path: String): RemoteEntry? = withContext(Dispatchers.IO) {
        val (token, userId) = ensureAuthenticated()
        val itemId = path.trim('/').ifEmpty { return@withContext null }
        val url = "${baseUrl()}/Users/$userId/Items/$itemId"
        val req = Request.Builder()
            .url(url)
            .header("Authorization", authHeaderValue(token))
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            if (resp.code == 404) return@withContext null
            if (!resp.isSuccessful) throw IOException("Jellyfin item stat failed (${resp.code})")
            val dto = json.decodeFromString<JellyfinItemDto>(resp.body?.string().orEmpty())
            RemoteEntry(
                path = dto.id,
                name = dto.name,
                isDirectory = dto.type in listOf("Series", "Season", "Folder"),
                sizeBytes = dto.mediaSources.firstOrNull()?.size ?: -1L,
                itemId = dto.id,
            )
        }
    }

    override suspend fun openStreamFromOffset(path: String, offsetBytes: Long): RemoteStream =
        withContext(Dispatchers.IO) {
            val (token, _) = ensureAuthenticated()
            val trimmed = path.trim()
            val downloadUrl = if (trimmed.startsWith("/Videos/")) {
                "${baseUrl()}$trimmed"
            } else {
                val itemId = trimmed.trim('/')
                "${baseUrl()}/Items/$itemId/Download"
            }
            val requestBuilder = Request.Builder()
                .url(downloadUrl)
                .header("Authorization", authHeaderValue(token))
                .get()
            if (offsetBytes > 0L && !trimmed.startsWith("/Videos/")) {
                requestBuilder.header("Range", "bytes=$offsetBytes-")
            }
            val response = client.newCall(requestBuilder.build()).execute()
            if (response.code !in listOf(200, 206)) {
                val code = response.code
                response.close()
                throw IOException("Jellyfin raw download failed ($code) for '$trimmed'")
            }
            val body = response.body ?: run {
                response.close()
                throw IOException("Jellyfin download returned empty body")
            }
            val resumed = if (response.code == 206) offsetBytes else 0L
            RemoteStream(
                inputStream = body.byteStream(),
                contentLength = body.contentLength(),
                resumedFromOffset = resumed,
                closeAction = { response.close() },
            )
        }

    override suspend fun markPlayed(itemId: String): Boolean = withContext(Dispatchers.IO) {
        val (token, userId) = ensureAuthenticated()
        val request = Request.Builder()
            .url("${baseUrl()}/Users/$userId/PlayedItems/${itemId.trim('/')}")
            .header("Authorization", authHeaderValue(token))
            .post("".toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        client.newCall(request).execute().use { resp ->
            resp.isSuccessful
        }
    }

    private fun extractExternalSubtitles(
        itemId: String,
        source: JellyfinMediaSourceDto?,
    ): List<SubtitleSidecar> {
        if (source == null || source.id.isBlank()) return emptyList()
        return source.mediaStreams
            .filter { it.type.equals("Subtitle", ignoreCase = true) && it.isExternal }
            .map { stream ->
                val ext = when (stream.codec?.lowercase()) {
                    "subrip", "srt" -> "srt"
                    "webvtt", "vtt" -> "vtt"
                    "ass" -> "ass"
                    "ssa" -> "ssa"
                    else -> "srt"
                }
                val lang = stream.language?.takeIf { it.isNotBlank() } ?: "und"
                SubtitleSidecar(
                    remotePath = "/Videos/$itemId/${source.id}/Subtitles/${stream.index}/Stream.$ext",
                    language = lang,
                    format = ext,
                    fileName = "${lang}_${stream.index}.$ext",
                )
            }
    }

    private inline fun <reified T> getJson(url: String, token: String): T {
        val req = Request.Builder()
            .url(url)
            .header("Authorization", authHeaderValue(token))
            .header("Accept", "application/json")
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IOException("Jellyfin GET $url failed (${resp.code}${bodySnippet(body)})")
            return json.decodeFromString(body)
        }
    }

    @Serializable
    private data class JellyfinAuthRequest(
        @SerialName("Username") val username: String,
        @SerialName("Pw") val password: String,
    )

    @Serializable
    private data class JellyfinAuthResponse(
        @SerialName("AccessToken") val accessToken: String,
        @SerialName("User") val user: JellyfinUserDto,
    )

    @Serializable
    private data class JellyfinUserDto(
        @SerialName("Id") val id: String,
        @SerialName("Name") val name: String = "",
    )

    @Serializable
    private data class JellyfinPublicInfo(
        @SerialName("ServerName") val serverName: String = "Jellyfin",
    )

    @Serializable
    private data class JellyfinItemsEnvelope(
        @SerialName("Items") val items: List<JellyfinItemDto> = emptyList(),
    )

    @Serializable
    private data class JellyfinItemDto(
        @SerialName("Id") val id: String,
        @SerialName("Name") val name: String = "",
        @SerialName("Type") val type: String = "",
        @SerialName("Overview") val overview: String? = null,
        @SerialName("Path") val path: String? = null,
        @SerialName("ProductionYear") val productionYear: Int? = null,
        @SerialName("IndexNumber") val indexNumber: Int? = null,
        @SerialName("ParentIndexNumber") val parentIndexNumber: Int? = null,
        @SerialName("SeasonId") val seasonId: String? = null,
        @SerialName("MediaSources") val mediaSources: List<JellyfinMediaSourceDto> = emptyList(),
    )

    @Serializable
    private data class JellyfinMediaSourceDto(
        @SerialName("Id") val id: String = "",
        @SerialName("Size") val size: Long = -1L,
        @SerialName("MediaStreams") val mediaStreams: List<JellyfinMediaStreamDto> = emptyList(),
    )

    @Serializable
    private data class JellyfinMediaStreamDto(
        @SerialName("Type") val type: String = "",
        @SerialName("Index") val index: Int = 0,
        @SerialName("Codec") val codec: String? = null,
        @SerialName("Language") val language: String? = null,
        @SerialName("IsExternal") val isExternal: Boolean = false,
    )
}
