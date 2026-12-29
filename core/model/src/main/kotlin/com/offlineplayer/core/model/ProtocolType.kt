package com.offlineplayer.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class ProtocolType(val displayName: String, val defaultPort: Int, val defaultBasePath: String) {
    FTP("FTP", 21, "/"),
    FTPS("FTPS (TLS)", 21, "/"),
    SFTP("SFTP (SSH)", 22, "/"),
    WEBDAV("WebDAV", 443, "/"),
    JELLYFIN("Jellyfin API", 8096, "/"),
}
