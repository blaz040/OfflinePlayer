package com.offlineplayer.core.model

import kotlinx.serialization.Serializable
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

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
            if (mediaType != MediaType.EPISODE || !isLegacyEpisodeTitle(title)) return title
            val extractedFileName = extractFileName(localFilePath) ?: return title
            return withResolvedFileName(extractedFileName)
        }

    fun withResolvedEpisodeName(episodeName: String?): String {
        val cleaned = episodeName?.trim()?.takeIf { it.isNotEmpty() } ?: return title
        if (mediaType != MediaType.EPISODE) return title
        val trimmedTitle = title.trim()
        val match = legacyEpisodeTitleRegex.matchEntire(trimmedTitle) ?: return title
        val prefix = match.groupValues[1].trim()
        val epNum = match.groupValues[3].toIntOrNull() ?: 0
        if (trimmedTitle.contains(cleaned, ignoreCase = true) || !hasExtraTokens(cleaned, prefix, trimmedTitle)) {
            return title
        }
        return if (epNum == 0) {
            if (prefix.isNotEmpty() && !cleaned.contains(prefix, ignoreCase = true)) {
                "$prefix · $cleaned"
            } else {
                cleaned
            }
        } else {
            "$trimmedTitle · $cleaned"
        }
    }

    fun withResolvedFileName(fileName: String?): String {
        val cleanName = fileName
            ?.replace('\\', '/')
            ?.substringAfterLast('/')
            ?.substringAfterLast(':')
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: return title
        if (!cleanName.contains('.')) return title
        val ext = cleanName.substringAfterLast('.').lowercase()
        if (!extensionRegex.matches(ext)) return title
        val stem = cleanName
            .substringBeforeLast('.')
            .replace(trailingHashSuffixRegex, "")
            .trim()
        if (stem.isEmpty()) return title
        return withResolvedEpisodeName(stem)
    }

    companion object {
        private val legacyEpisodeTitleRegex = Regex("""^(.*?)\s*·\s*S(\d+)E(\d+)$""")
        private val trailingHashSuffixRegex = Regex("""_[0-9a-fA-F]{6,8}$""")
        private val extensionRegex = Regex("""^[a-z0-9]{2,5}$""")
        private val tokenRegex = Regex("""[a-z0-9]+""")
        private val seasonEpTokenRegex = Regex("""^s\d+e\d+$""")

        fun isLegacyEpisodeTitle(title: String): Boolean =
            legacyEpisodeTitleRegex.matches(title.trim())

        private fun extractFileName(pathOrUri: String): String? {
            if (pathOrUri.startsWith("content://")) {
                val decoded = runCatching {
                    URLDecoder.decode(pathOrUri, StandardCharsets.UTF_8.name())
                }.getOrDefault(pathOrUri)
                return decoded
                    .substringAfterLast('/')
                    .substringAfterLast(':')
                    .trim()
                    .takeIf { it.isNotEmpty() }
            }
            return pathOrUri
                .replace('\\', '/')
                .substringAfterLast('/')
                .trim()
                .takeIf { it.isNotEmpty() }
        }

        private fun hasExtraTokens(candidate: String, prefix: String, existingTitle: String): Boolean {
            val knownTokens = tokenRegex.findAll("$prefix $existingTitle".lowercase())
                .map { it.value }
                .toSet()
            return tokenRegex.findAll(candidate.lowercase())
                .map { it.value }
                .filterNot { seasonEpTokenRegex.matches(it) }
                .any { it !in knownTokens }
        }
    }
}
