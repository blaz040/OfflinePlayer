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

    val displayTitle: String
        get() {
            if (mediaType != MediaType.EPISODE) return title
            val trimmedTitle = title.trim()
            if (!legacyEpisodeTitleRegex.containsMatchIn(trimmedTitle) || localFilePath.startsWith("content://")) {
                return title
            }
            val recoveredStem = localFilePath
                .replace('\\', '/')
                .substringAfterLast('/')
                .substringBeforeLast('.')
                .replace(trailingHashSuffixRegex, "")
                .trim()
            return if (recoveredStem.isNotEmpty() && !trimmedTitle.contains(recoveredStem, ignoreCase = true)) {
                "$title · $recoveredStem"
            } else {
                title
            }
        }

    private companion object {
        val legacyEpisodeTitleRegex = Regex("""·\s*S\d+E\d+$""")
        val trailingHashSuffixRegex = Regex("""_[0-9a-fA-F]{1,8}$""")
    }
}
