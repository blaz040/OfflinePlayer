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
) {
    val fileStem: String?
        get() = fileNameHint
            ?.replace('\\', '/')
            ?.substringAfterLast('/')
            ?.substringBeforeLast('.')
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

    fun browseDisplayTitle(): String {
        val primary = title.trim().ifEmpty { fileStem ?: "Episode" }
        return if (episodeNumber > 0) "E%02d · %s".format(episodeNumber, primary) else primary
    }

    fun secondaryFileName(): String? {
        val cleanFileName = fileNameHint
            ?.replace('\\', '/')
            ?.substringAfterLast('/')
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: return null
        val stem = cleanFileName.substringBeforeLast('.').trim()
        return if (stem.isNotEmpty() && !stem.equals(title.trim(), ignoreCase = true)) {
            cleanFileName
        } else {
            null
        }
    }

    fun fullDisplayTitle(seriesName: String = seriesTitle): String {
        val cleanSeries = seriesName.trim()
        val cleanTitle = title.trim()
        val code = when {
            seasonNumber > 0 && episodeNumber > 0 -> "S%02dE%02d".format(seasonNumber, episodeNumber)
            episodeNumber > 0 -> "E%02d".format(episodeNumber)
            else -> null
        }
        val stem = fileStem
        val epPart = when {
            cleanTitle.isEmpty() && stem != null -> stem
            cleanTitle.isEmpty() -> "Episode"
            stem != null && stemAddsNewInfo(stem, cleanSeries, cleanTitle) -> "$cleanTitle ($stem)"
            else -> cleanTitle
        }
        val parts = mutableListOf<String>()
        if (cleanSeries.isNotEmpty() && !epPart.contains(cleanSeries, ignoreCase = true)) {
            parts.add(cleanSeries)
        }
        if (code != null && !epPart.contains(code, ignoreCase = true)) {
            parts.add(code)
        }
        parts.add(epPart)
        return parts.joinToString(" · ")
    }

    private companion object {
        val tokenRegex = Regex("""[a-z0-9]+""")
        val seasonEpTokenRegex = Regex("""^s\d+e\d+$""")
        val altEpTokenRegex = Regex("""^\d+x\d+$""")
        val noiseTokens = setOf(
            "2160p", "1080p", "720p", "480p",
            "x264", "x265", "h264", "h265", "hevc",
            "web", "dl", "webrip", "bluray", "remux", "hdr",
            "aac", "ac3", "dts", "10bit",
            "mkv", "mp4", "avi", "m4v", "webm", "mov", "ts",
        )

        fun stemAddsNewInfo(stem: String, seriesName: String, episodeTitle: String): Boolean {
            val knownTokens = tokenRegex.findAll("$seriesName $episodeTitle".lowercase())
                .map { it.value }
                .toSet()
            return tokenRegex.findAll(stem.lowercase())
                .map { it.value }
                .filterNot {
                    it in noiseTokens ||
                        seasonEpTokenRegex.matches(it) ||
                        altEpTokenRegex.matches(it)
                }
                .any { it !in knownTokens }
        }
    }
}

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
