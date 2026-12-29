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
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import com.offlineplayer.core.model.LocalMediaItem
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

    fun buildMediaItem(item: LocalMediaItem): MediaItem {
        val subtitles = item.subtitlePaths
            .map { File(it) }
            .filter { it.exists() }
            .map { subFile ->
                val mime = when (subFile.extension.lowercase()) {
                    "srt" -> MimeTypes.APPLICATION_SUBRIP
                    "vtt" -> MimeTypes.TEXT_VTT
                    "ass", "ssa" -> MimeTypes.TEXT_SSA
                    else -> MimeTypes.APPLICATION_SUBRIP
                }
                val lang = subFile.nameWithoutExtension
                    .substringAfterLast('.', missingDelimiterValue = "und")
                MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(subFile))
                    .setMimeType(mime)
                    .setLanguage(lang)
                    .setLabel(lang.uppercase())
                    .build()
            }

        return MediaItem.Builder()
            .setMediaId(item.mediaKey)
            .setUri(Uri.fromFile(File(item.localFilePath)))
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(item.title)
                    .build()
            )
            .setSubtitleConfigurations(subtitles)
            .build()
    }
}
