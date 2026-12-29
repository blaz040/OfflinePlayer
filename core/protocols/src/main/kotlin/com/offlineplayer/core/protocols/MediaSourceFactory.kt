package com.offlineplayer.core.protocols

import com.offlineplayer.core.model.ProtocolType
import com.offlineplayer.core.model.ServerConfig
import com.offlineplayer.core.model.ServerCredentials

object MediaSourceFactory {
    fun create(server: ServerConfig, credentials: ServerCredentials): MediaSourceProvider =
        when (server.protocol) {
            ProtocolType.FTP, ProtocolType.FTPS -> FtpSourceProvider(server, credentials)
            ProtocolType.SFTP -> SftpSourceProvider(server, credentials)
            ProtocolType.WEBDAV -> WebDavSourceProvider(server, credentials)
            ProtocolType.JELLYFIN -> JellyfinSourceProvider(server, credentials)
        }
}
