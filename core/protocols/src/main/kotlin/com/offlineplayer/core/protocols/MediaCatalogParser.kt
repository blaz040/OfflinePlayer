package com.offlineplayer.core.protocols

import com.offlineplayer.core.model.CatalogEpisode
import com.offlineplayer.core.model.CatalogMovie
import com.offlineplayer.core.model.CatalogSeason
import com.offlineplayer.core.model.CatalogSeries
import com.offlineplayer.core.model.CatalogSnapshot
import com.offlineplayer.core.model.RemoteEntry
import com.offlineplayer.core.model.SubtitleSidecar
import org.xml.sax.InputSource
import java.io.StringReader
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

data class NfoSummary(
    val title: String? = null,
    val overview: String? = null,
    val year: Int? = null,
)

object MediaCatalogParser {
    private val videoExtensions = setOf("mkv", "mp4", "m4v", "avi", "webm", "mov", "ts")
    private val subtitleExtensions = setOf("srt", "vtt", "ass", "ssa")

    private val seasonEpisodeRegex = Regex("""(?i)\bS(\d{1,2})\s*E(\d{1,3})\b""")
    private val altEpisodeRegex = Regex("""(?i)\b(\d{1,2})x(\d{1,3})\b""")
    private val seasonFolderRegex = Regex("""(?i)^season\s*(\d{1,2})$""")
    private val trailingEpisodeNumRegex = Regex("""(?i)(?:^|[\s._-])(?:ep?\.?\s*)?(\d{1,4})$""")
    private val yearRegex = Regex("""\((\d{4})\)|\b((?:19|20)\d{2})\b""")

    fun parse(entries: List<RemoteEntry>): CatalogSnapshot {
        val files = entries.filter { !it.isDirectory }
        val subtitlesByDir = files
            .filter { it.name.substringAfterLast('.', "").lowercase() in subtitleExtensions }
            .groupBy { parentDirOf(it.path) }

        val movies = mutableListOf<CatalogMovie>()
        val episodeBuckets = mutableMapOf<String, MutableMap<Int, MutableList<CatalogEpisode>>>()

        for (file in files) {
            val ext = file.name.substringAfterLast('.', "").lowercase()
            if (ext !in videoExtensions) continue

            val dir = parentDirOf(file.path)
            val stem = file.name.substringBeforeLast('.')
            val sidecars = findMatchingSidecars(stem, subtitlesByDir[dir].orEmpty())

            val episodeMatch = seasonEpisodeRegex.find(stem) ?: altEpisodeRegex.find(stem)
            val segments = file.path.trim('/').split('/')
            val parent = if (segments.size >= 3) segments[segments.size - 2] else ""
            val seasonFolderMatch = if (episodeMatch == null && segments.size >= 3) {
                seasonFolderRegex.matchEntire(parent)
            } else {
                null
            }
            if (episodeMatch != null) {
                val seasonNum = episodeMatch.groupValues[1].toIntOrNull() ?: 1
                val episodeNum = episodeMatch.groupValues[2].toIntOrNull() ?: 1
                val seriesTitle = inferSeriesTitle(file.path, stem.substring(0, episodeMatch.range.first))
                val epTitle = cleanEpisodeTitle(
                    stem.substring(episodeMatch.range.last + 1),
                    seasonNum,
                    episodeNum,
                )
                val episode = CatalogEpisode(
                    mediaKey = "path:${file.path}",
                    seriesTitle = seriesTitle,
                    seasonNumber = seasonNum,
                    episodeNumber = episodeNum,
                    title = epTitle,
                    remotePath = file.path,
                    fileNameHint = file.name,
                    sizeBytes = file.sizeBytes,
                    lastModifiedEpochMs = file.lastModifiedEpochMs,
                    etag = file.etag,
                    sidecars = sidecars,
                )
                episodeBuckets
                    .getOrPut(seriesTitle) { mutableMapOf() }
                    .getOrPut(seasonNum) { mutableListOf() }
                    .add(episode)
            } else if (seasonFolderMatch != null) {
                val seasonNum = seasonFolderMatch.groupValues[1].toIntOrNull() ?: 1
                val seriesTitle = cleanTitle(segments[segments.size - 3])
                val episodeNum = trailingEpisodeNumRegex.find(stem)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                val episode = CatalogEpisode(
                    mediaKey = "path:${file.path}",
                    seriesTitle = seriesTitle,
                    seasonNumber = seasonNum,
                    episodeNumber = episodeNum,
                    title = stem,
                    remotePath = file.path,
                    fileNameHint = file.name,
                    sizeBytes = file.sizeBytes,
                    lastModifiedEpochMs = file.lastModifiedEpochMs,
                    etag = file.etag,
                    sidecars = sidecars,
                )
                episodeBuckets
                    .getOrPut(seriesTitle) { mutableMapOf() }
                    .getOrPut(seasonNum) { mutableListOf() }
                    .add(episode)
            } else {
                val (movieTitle, year) = parseMovieTitleAndYear(file.path, stem)
                movies.add(
                    CatalogMovie(
                        mediaKey = "path:${file.path}",
                        title = movieTitle,
                        year = year,
                        remotePath = file.path,
                        fileNameHint = file.name,
                        sizeBytes = file.sizeBytes,
                        lastModifiedEpochMs = file.lastModifiedEpochMs,
                        etag = file.etag,
                        sidecars = sidecars,
                    )
                )
            }
        }

        val series = episodeBuckets.entries
            .sortedBy { it.key.lowercase() }
            .map { (seriesTitle, seasonsMap) ->
                val seasons = seasonsMap.entries
                    .sortedBy { it.key }
                    .map { (seasonNum, eps) ->
                        CatalogSeason(
                            seasonNumber = seasonNum,
                            title = if (seasonNum == 0) "Specials" else "Season $seasonNum",
                            episodes = eps.sortedWith(
                                compareBy<CatalogEpisode>(
                                    { if (it.episodeNumber > 0) it.episodeNumber else Int.MAX_VALUE },
                                    { it.episodeNumber },
                                ).thenComparator { a, b -> naturalCompare(a.title, b.title) }
                            ),
                        )
                    }
                CatalogSeries(
                    seriesKey = "series:${seriesTitle.lowercase()}",
                    title = seriesTitle,
                    seasons = seasons,
                )
            }

        return CatalogSnapshot(
            movies = movies.sortedBy { it.title.lowercase() },
            series = series,
        )
    }

    fun parseNfoSummary(xml: String): NfoSummary? {
        if (xml.isBlank()) return null
        return runCatching {
            val factory = DocumentBuilderFactory.newInstance().apply {
                runCatching { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
                runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            }
            val doc = factory.newDocumentBuilder().parse(InputSource(StringReader(xml)))
            val title = doc.getElementsByTagName("title").item(0)?.textContent?.trim()?.takeIf { it.isNotEmpty() }
            val plot = doc.getElementsByTagName("plot").item(0)?.textContent?.trim()?.takeIf { it.isNotEmpty() }
            val year = doc.getElementsByTagName("year").item(0)?.textContent?.trim()?.toIntOrNull()
            NfoSummary(title = title, overview = plot, year = year)
        }.getOrNull()
    }

    private fun findMatchingSidecars(videoStem: String, dirSubtitles: List<RemoteEntry>): List<SubtitleSidecar> {
        val loweredStem = videoStem.lowercase()
        return dirSubtitles.mapNotNull { sub ->
            val subStem = sub.name.substringBeforeLast('.')
            val loweredSub = subStem.lowercase()
            if (loweredSub == loweredStem || loweredSub.startsWith("$loweredStem.")) {
                val ext = sub.name.substringAfterLast('.').lowercase()
                val lang = if (loweredSub == loweredStem) {
                    "und"
                } else {
                    subStem.substring(videoStem.length + 1).substringBefore('.').ifBlank { "und" }
                }
                SubtitleSidecar(
                    remotePath = sub.path,
                    language = lang,
                    format = ext,
                    fileName = sub.name,
                )
            } else {
                null
            }
        }
    }

    private fun inferSeriesTitle(path: String, filePrefix: String): String {
        val segments = path.trim('/').split('/')
        if (segments.size >= 3) {
            val parent = segments[segments.size - 2]
            if (seasonFolderRegex.matches(parent)) {
                return cleanTitle(segments[segments.size - 3])
            }
        }
        val cleanedPrefix = cleanTitle(filePrefix)
        if (cleanedPrefix.isNotBlank()) return cleanedPrefix
        return if (segments.size >= 2) cleanTitle(segments[segments.size - 2]) else "Unknown Series"
    }

    private fun cleanEpisodeTitle(suffix: String, season: Int, episode: Int): String {
        val cleaned = suffix
            .replace(Regex("""(?i)\b(2160p|1080p|720p|480p|x264|x265|hevc|bluray|web-dl|webrip|hdr|aac|ac3|dts|remux)\b.*"""), "")
            .trim('.', '_', '-', ' ')
            .replace('.', ' ')
            .replace('_', ' ')
            .replace(Regex("""\s+"""), " ")
            .trim()
        return if (cleaned.isNotBlank()) cleaned else "Episode %d".format(episode)
    }

    private fun parseMovieTitleAndYear(path: String, stem: String): Pair<String, Int?> {
        val parent = path.trim('/').split('/').dropLast(1).lastOrNull().orEmpty()
        val yearMatch = yearRegex.find(stem) ?: yearRegex.find(parent)
        val year = yearMatch?.let { it.groupValues[1].ifBlank { it.groupValues[2] }.toIntOrNull() }
        val beforeYear = if (yearMatch != null && yearRegex.find(stem) != null) {
            stem.substring(0, yearMatch.range.first)
        } else {
            stem
        }
        val title = cleanTitle(beforeYear).ifBlank { cleanTitle(parent) }.ifBlank { stem }
        return title to year
    }

    private fun cleanTitle(raw: String): String =
        raw.replace('.', ' ')
            .replace('_', ' ')
            .replace(Regex("""\s*-\s*$"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim(' ', '-', '_', '.', '(', ')')

    private fun parentDirOf(path: String): String =
        normalizeRemotePath(path).substringBeforeLast('/', missingDelimiterValue = "/").ifEmpty { "/" }
}

private val naturalChunkRegex = Regex("""(\d+|\D+)""")

internal fun naturalCompare(a: String, b: String): Int {
    val partsA = naturalChunkRegex.findAll(a).map { it.value }.toList()
    val partsB = naturalChunkRegex.findAll(b).map { it.value }.toList()
    val minLen = minOf(partsA.size, partsB.size)
    for (i in 0 until minLen) {
        val pa = partsA[i]
        val pb = partsB[i]
        val numA = pa.toLongOrNull()
        val numB = pb.toLongOrNull()
        val cmp = if (numA != null && numB != null) {
            numA.compareTo(numB)
        } else {
            pa.compareTo(pb, ignoreCase = true)
        }
        if (cmp != 0) return cmp
    }
    return partsA.size.compareTo(partsB.size)
}
