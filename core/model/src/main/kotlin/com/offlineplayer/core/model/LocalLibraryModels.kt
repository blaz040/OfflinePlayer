package com.offlineplayer.core.model

import kotlinx.serialization.Serializable

@Serializable
data class LocalMediaItem(
    val mediaKey: String,
    val serverId: String,
    val mediaType: MediaType,
    val title: String,
    val seriesTitle: String? = null,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val overview: String? = null,
    val localFilePath: String,
    val subtitlePaths: List<String> = emptyList(),
    val sizeBytes: Long,
    val downloadedAtEpochMs: Long,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val watched: Boolean = false,
    val remoteItemId: String? = null,
) {
    val watchProgressFraction: Float
        get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
}
