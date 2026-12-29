package com.offlineplayer.core.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.offlineplayer.core.model.LocalMediaItem
import com.offlineplayer.core.protocols.MediaSourceProvider
import java.io.File

/**
 * Hardware-first Media3 player factory.
 * Uses Android MediaCodec for video (minimal battery drain) and Jellyfin's prebuilt
 * FFmpeg software audio decoder extension for AC3/E-AC3/DTS/TrueHD/FLAC fallback.
 */
object OfflinePlayerFactory {

    @OptIn(UnstableApi::class)
    fun create(context: Context): ExoPlayer {
        val renderersFactory = DefaultRenderersFactory(context)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true)

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        return ExoPlayer.Builder(context, renderersFactory)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
    }

    fun toPlayableUri(pathOrUri: String): Uri =
        if (pathOrUri.startsWith("content://") || pathOrUri.startsWith("file://")) {
            Uri.parse(pathOrUri)
        } else {
            Uri.fromFile(File(pathOrUri))
        }

    fun buildMediaItem(item: LocalMediaItem): MediaItem {
        val subtitles = item.subtitlePaths.mapNotNull { subPath ->
            val isContentUri = subPath.startsWith("content://")
            if (!isContentUri && !File(subPath).exists()) return@mapNotNull null

            val uri = toPlayableUri(subPath)
            val decodedName = Uri.decode(subPath).substringAfterLast('/').lowercase()
            val ext = decodedName.substringAfterLast('.', "")
            val mime = when (ext) {
                "srt" -> MimeTypes.APPLICATION_SUBRIP
                "vtt" -> MimeTypes.TEXT_VTT
                "ass", "ssa" -> MimeTypes.TEXT_SSA
                else -> MimeTypes.APPLICATION_SUBRIP
            }
            val lang = decodedName.substringBeforeLast('.')
                .substringAfterLast('.', missingDelimiterValue = "und")
                .ifBlank { "und" }

            MediaItem.SubtitleConfiguration.Builder(uri)
                .setMimeType(mime)
                .setLanguage(lang)
                .setLabel(lang.uppercase())
                .build()
        }

        return MediaItem.Builder()
            .setMediaId(item.mediaKey)
            .setUri(toPlayableUri(item.localFilePath))
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(item.title)
                    .build()
            )
            .setSubtitleConfigurations(subtitles)
            .build()
    }

    @OptIn(UnstableApi::class)
    fun buildRemoteMediaSource(
        provider: MediaSourceProvider,
        remotePath: String,
        sizeBytes: Long,
        title: String,
    ): MediaSource {
        val dataSourceFactory = DataSource.Factory {
            RemoteMediaDataSource(
                provider = provider,
                remotePath = remotePath,
                knownTotalBytes = sizeBytes,
            )
        }
        val mediaItem = MediaItem.Builder()
            .setMediaId("stream:$remotePath")
            .setUri(Uri.parse("offlineplayer-stream://remote/${Uri.encode(remotePath)}"))
            .setMediaMetadata(MediaMetadata.Builder().setTitle(title).build())
            .build()
        return ProgressiveMediaSource.Factory(dataSourceFactory).createMediaSource(mediaItem)
    }
}
