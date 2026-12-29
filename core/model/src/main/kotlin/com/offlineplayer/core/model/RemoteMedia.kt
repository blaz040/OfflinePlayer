package com.offlineplayer.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class MediaType {
    MOVIE,
    EPISODE,
}

@Serializable
data class RemoteEntry(
    val path: String,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long = -1L,
    val lastModifiedEpochMs: Long = 0L,
    val etag: String? = null,
    val itemId: String? = null,
)

@Serializable
data class SubtitleSidecar(
    val remotePath: String,
    val language: String = "und",
    val format: String = "srt",
    val fileName: String = remotePath.substringAfterLast('/'),
)

@Serializable
data class CatalogMovie(
    val mediaKey: String,
    val title: String,
    val year: Int? = null,
    val overview: String? = null,
    val remotePath: String,
    val remoteItemId: String? = null,
    val fileNameHint: String? = null,
    val sizeBytes: Long = -1L,
    val lastModifiedEpochMs: Long = 0L,
    val etag: String? = null,
    val sidecars: List<SubtitleSidecar> = emptyList(),
)

@Serializable
data class CatalogEpisode(
    val mediaKey: String,
    val seriesTitle: String,
    val seasonNumber: Int,
    val episodeNumber: Int,
    val title: String,
    val overview: String? = null,
    val remotePath: String,
    val remoteItemId: String? = null,
    val fileNameHint: String? = null,
    val sizeBytes: Long = -1L,
    val lastModifiedEpochMs: Long = 0L,
    val etag: String? = null,
    val sidecars: List<SubtitleSidecar> = emptyList(),
)

@Serializable
data class CatalogSeason(
    val seasonNumber: Int,
    val title: String,
    val episodes: List<CatalogEpisode>,
) {
    val totalSizeBytes: Long
        get() = episodes.sumOf { it.sizeBytes.coerceAtLeast(0L) }
}

@Serializable
data class CatalogSeries(
    val seriesKey: String,
    val title: String,
    val overview: String? = null,
    val remoteItemId: String? = null,
    val seasons: List<CatalogSeason>,
) {
    val episodeCount: Int
        get() = seasons.sumOf { it.episodes.size }
}

@Serializable
data class CatalogSnapshot(
    val movies: List<CatalogMovie> = emptyList(),
    val series: List<CatalogSeries> = emptyList(),
    val fetchedAtEpochMs: Long = System.currentTimeMillis(),
)
