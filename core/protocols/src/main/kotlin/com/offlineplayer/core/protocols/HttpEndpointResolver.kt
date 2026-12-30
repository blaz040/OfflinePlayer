package com.offlineplayer.core.protocols

import com.offlineplayer.core.model.ProtocolType
import com.offlineplayer.core.model.ServerConfig
import java.net.URI

object HttpEndpointResolver {

    /**
     * Resolves an HTTP/HTTPS origin (`scheme://host[:port]`) from a ServerConfig,
     * handling pasted full URLs (e.g. `https://jellyfin.example.com/jf` or
     * `http://192.168.1.5:8096`) cleanly without duplicating ports or sending
     * plain HTTP to HTTPS reverse proxies.
     */
    fun resolveOrigin(server: ServerConfig): String {
        val (scheme, host, port, _) = parseParts(server)
        val omitPort = (scheme == "http" && port == 80) || (scheme == "https" && port == 443)
        return if (omitPort) "$scheme://$host" else "$scheme://$host:$port"
    }

    /**
     * Resolves the full HTTP/HTTPS base URL including any subpath embedded in `server.host`
     * or configured in `server.basePath`, with no trailing slash.
     */
    fun resolveBaseUrl(server: ServerConfig): String {
        val (scheme, host, port, embeddedPath) = parseParts(server)
        val omitPort = (scheme == "http" && port == 80) || (scheme == "https" && port == 443)
        val origin = if (omitPort) "$scheme://$host" else "$scheme://$host:$port"
        val pathPart = embeddedPath.trim('/').ifEmpty { server.basePath.trim().trim('/') }
        return if (pathPart.isEmpty()) origin else "$origin/$pathPart"
    }

    private data class EndpointParts(
        val scheme: String,
        val host: String,
        val port: Int,
        val embeddedPath: String,
    )

    private fun parseParts(server: ServerConfig): EndpointParts {
        val raw = server.host.trim()
        val hasHttpsPrefix = raw.startsWith("https://", ignoreCase = true)
        val hasHttpPrefix = raw.startsWith("http://", ignoreCase = true)
        val fallbackScheme = if (server.useTls) "https" else "http"
        val candidate = if (hasHttpsPrefix || hasHttpPrefix) raw else "$fallbackScheme://$raw"

        val parsed = runCatching { URI(candidate) }.getOrNull()
        if (parsed != null && !parsed.host.isNullOrBlank()) {
            val scheme = parsed.scheme.lowercase()
            val port = when {
                parsed.port > 0 -> parsed.port
                hasHttpsPrefix && server.port == server.protocol.defaultPort -> 443
                hasHttpPrefix && server.protocol == ProtocolType.WEBDAV && server.port == server.protocol.defaultPort -> 80
                server.port > 0 -> server.port
                scheme == "https" -> 443
                else -> 80
            }
            return EndpointParts(
                scheme = scheme,
                host = parsed.host,
                port = port,
                embeddedPath = parsed.rawPath.orEmpty(),
            )
        }

        val cleanedHost = raw
            .removePrefix("https://")
            .removePrefix("http://")
            .substringBefore('/')
            .trimEnd('/')
        val scheme = when {
            hasHttpsPrefix -> "https"
            hasHttpPrefix -> "http"
            else -> fallbackScheme
        }
        val embeddedPath = raw
            .removePrefix("https://")
            .removePrefix("http://")
            .substringAfter('/', missingDelimiterValue = "")
        val port = when {
            hasHttpsPrefix && server.port == server.protocol.defaultPort -> 443
            hasHttpPrefix && server.protocol == ProtocolType.WEBDAV && server.port == server.protocol.defaultPort -> 80
            server.port > 0 -> server.port
            scheme == "https" -> 443
            else -> 80
        }
        return EndpointParts(scheme = scheme, host = cleanedHost, port = port, embeddedPath = embeddedPath)
    }
}
