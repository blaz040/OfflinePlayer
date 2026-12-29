package com.offlineplayer.core.protocols

import com.offlineplayer.core.model.ConnectionTestResult
import com.offlineplayer.core.model.RemoteEntry
import com.offlineplayer.core.model.ServerConfig
import com.offlineplayer.core.model.ServerCredentials
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.IOException
import java.io.StringReader
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

class WebDavSourceProvider(
    override val server: ServerConfig,
    private val credentials: ServerCredentials,
    private val client: OkHttpClient = defaultOkHttpClient(),
) : MediaSourceProvider {

    private val authHeader: String? =
        if (server.username.isNotBlank() || !credentials.password.isNullOrEmpty()) {
            Credentials.basic(server.username, credentials.password.orEmpty())
        } else {
            null
        }

    private fun buildUrl(path: String): String {
        val scheme = if (server.useTls) "https" else "http"
        val cleanHost = server.host.trim()
            .removePrefix("https://")
            .removePrefix("http://")
            .trimEnd('/')
        val normalized = normalizeRemotePath(path)
        val encodedSegments = normalized.split('/')
            .filter { it.isNotEmpty() }
            .joinToString("/") { segment ->
                java.net.URLEncoder.encode(segment, StandardCharsets.UTF_8.name()).replace("+", "%20")
            }
        val base = "$scheme://$cleanHost:${server.port}"
        return if (encodedSegments.isEmpty()) "$base/" else "$base/$encodedSegments"
    }

    private fun Request.Builder.withAuth(): Request.Builder = apply {
        if (authHeader != null) header("Authorization", authHeader)
    }

    override suspend fun testConnection(): ConnectionTestResult = withContext(Dispatchers.IO) {
        runCatching {
            val root = normalizeRemotePath(server.basePath)
            val entries = list(root)
            ConnectionTestResult.Success(
                message = "Connected via WebDAV ($root, ${entries.size} entries)",
                supportsResume = true,
            )
        }.getOrElse { ex ->
            ConnectionTestResult.Failure(ex.message ?: "WebDAV connection failed")
        }
    }

    override suspend fun list(path: String): List<RemoteEntry> = withContext(Dispatchers.IO) {
        val target = normalizeRemotePath(path)
        val url = buildUrl(target).let { if (it.endsWith('/')) it else "$it/" }
        val propfindBody = """
            <?xml version="1.0" encoding="utf-8" ?>
            <d:propfind xmlns:d="DAV:">
              <d:prop>
                <d:displayname/>
                <d:resourcetype/>
                <d:getcontentlength/>
                <d:getlastmodified/>
                <d:getetag/>
              </d:prop>
            </d:propfind>
        """.trimIndent().toRequestBody("application/xml; charset=utf-8".toMediaType())

        val request = Request.Builder()
            .url(url)
            .withAuth()
            .header("Depth", "1")
            .method("PROPFIND", propfindBody)
            .build()

        client.newCall(request).execute().use { response ->
            if (response.code !in listOf(200, 207)) {
                throw IOException("WebDAV PROPFIND failed (${response.code}) for $target")
            }
            val xml = response.body?.string().orEmpty()
            WebDavXmlParser.parseMultiStatus(xml, requestedPath = target)
        }
    }

    override suspend fun stat(path: String): RemoteEntry? = withContext(Dispatchers.IO) {
        val target = normalizeRemotePath(path)
        val request = Request.Builder()
            .url(buildUrl(target))
            .withAuth()
            .head()
            .build()
        client.newCall(request).execute().use { response ->
            if (response.code == 404) return@withContext null
            if (!response.isSuccessful) {
                throw IOException("WebDAV HEAD failed (${response.code}) for $target")
            }
            val contentLength = response.header("Content-Length")?.toLongOrNull() ?: -1L
            val lastModified = response.header("Last-Modified")?.let(::parseHttpDate) ?: 0L
            val etag = response.header("ETag")
            RemoteEntry(
                path = target,
                name = target.substringAfterLast('/'),
                isDirectory = false,
                sizeBytes = contentLength,
                lastModifiedEpochMs = lastModified,
                etag = etag,
            )
        }
    }

    override suspend fun openStreamFromOffset(path: String, offsetBytes: Long): RemoteStream =
        withContext(Dispatchers.IO) {
            val target = normalizeRemotePath(path)
            val requestBuilder = Request.Builder()
                .url(buildUrl(target))
                .withAuth()
                .get()
            if (offsetBytes > 0L) {
                requestBuilder.header("Range", "bytes=$offsetBytes-")
            }
            val response = client.newCall(requestBuilder.build()).execute()
            if (response.code !in listOf(200, 206)) {
                val code = response.code
                response.close()
                throw IOException("WebDAV GET failed ($code) for $target")
            }
            val body = response.body ?: run {
                response.close()
                throw IOException("WebDAV GET returned empty body for $target")
            }
            val resumed = if (response.code == 206) offsetBytes else 0L
            RemoteStream(
                inputStream = body.byteStream(),
                contentLength = body.contentLength(),
                resumedFromOffset = resumed,
                closeAction = { response.close() },
            )
        }

    companion object {
        fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }
}

internal object WebDavXmlParser {
    private const val DAV_NS = "DAV:"

    fun parseMultiStatus(xml: String, requestedPath: String): List<RemoteEntry> {
        if (xml.isBlank()) return emptyList()
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            runCatching { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        }
        val doc = factory.newDocumentBuilder().parse(InputSource(StringReader(xml)))
        val responses = doc.getElementsByTagNameNS(DAV_NS, "response")
        val normalizedRequested = normalizeRemotePath(requestedPath)

        val entries = mutableListOf<RemoteEntry>()
        for (i in 0 until responses.length) {
            val node = responses.item(i) as? Element ?: continue
            val hrefRaw = node.firstChildText(DAV_NS, "href") ?: continue
            val decodedPath = decodeHrefPath(hrefRaw)
            if (normalizeRemotePath(decodedPath) == normalizedRequested) continue

            val resourceType = node.getElementsByTagNameNS(DAV_NS, "resourcetype").item(0) as? Element
            val isDir = resourceType?.getElementsByTagNameNS(DAV_NS, "collection")?.length ?: 0 > 0
            val displayName = node.firstChildText(DAV_NS, "displayname")
                ?.takeIf { it.isNotBlank() }
                ?: decodedPath.trimEnd('/').substringAfterLast('/')
            val size = if (isDir) -1L else node.firstChildText(DAV_NS, "getcontentlength")?.toLongOrNull() ?: -1L
            val lastMod = node.firstChildText(DAV_NS, "getlastmodified")?.let(::parseHttpDate) ?: 0L
            val etag = node.firstChildText(DAV_NS, "getetag")

            entries.add(
                RemoteEntry(
                    path = normalizeRemotePath(decodedPath),
                    name = displayName,
                    isDirectory = isDir,
                    sizeBytes = size,
                    lastModifiedEpochMs = lastMod,
                    etag = etag,
                )
            )
        }
        return entries
    }

    private fun Element.firstChildText(ns: String, localName: String): String? {
        val list = getElementsByTagNameNS(ns, localName)
        if (list.length == 0) return null
        return list.item(0)?.textContent?.trim()
    }

    private fun decodeHrefPath(href: String): String {
        val pathPart = if (href.startsWith("http://") || href.startsWith("https://")) {
            runCatching { href.toHttpUrl().encodedPath }.getOrDefault(href)
        } else {
            href
        }
        return URLDecoder.decode(pathPart, StandardCharsets.UTF_8.name())
    }
}

internal fun parseHttpDate(value: String): Long =
    runCatching { ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }
        .getOrDefault(0L)
