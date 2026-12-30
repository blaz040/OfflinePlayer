package com.offlineplayer.core.protocols

import com.offlineplayer.core.model.ProtocolType
import com.offlineplayer.core.model.ServerConfig
import org.junit.Assert.assertEquals
import org.junit.Test

class HttpEndpointResolverTest {

    @Test
    fun resolvesPlainHostAndPort() {
        val srv = ServerConfig(
            id = "1",
            name = "LAN",
            protocol = ProtocolType.JELLYFIN,
            host = "192.168.1.5",
            port = 8096,
            basePath = "/",
            useTls = false,
            credentialRef = "c1",
        )
        assertEquals("http://192.168.1.5:8096", HttpEndpointResolver.resolveBaseUrl(srv))
    }

    @Test
    fun honorsPastedHttpsUrlWithoutAppendingDefaultPort8096() {
        val srv = ServerConfig(
            id = "2",
            name = "Proxy",
            protocol = ProtocolType.JELLYFIN,
            host = "https://jellyfin.example.com",
            port = 8096,
            basePath = "/",
            useTls = false,
            credentialRef = "c2",
        )
        assertEquals("https://jellyfin.example.com", HttpEndpointResolver.resolveBaseUrl(srv))
    }

    @Test
    fun preservesEmbeddedSubpathAndExplicitPort() {
        val srv = ServerConfig(
            id = "3",
            name = "Sub",
            protocol = ProtocolType.JELLYFIN,
            host = "http://192.168.1.5:8096/jellyfin/",
            port = 8096,
            basePath = "/",
            useTls = false,
            credentialRef = "c3",
        )
        assertEquals("http://192.168.1.5:8096/jellyfin", HttpEndpointResolver.resolveBaseUrl(srv))
    }

    @Test
    fun omitsDefaultHttpsPort443() {
        val srv = ServerConfig(
            id = "4",
            name = "TLS",
            protocol = ProtocolType.WEBDAV,
            host = "dav.example.com",
            port = 443,
            basePath = "/dav",
            useTls = true,
            credentialRef = "c4",
        )
        assertEquals("https://dav.example.com", HttpEndpointResolver.resolveOrigin(srv))
        assertEquals("https://dav.example.com/dav", HttpEndpointResolver.resolveBaseUrl(srv))
    }
}
