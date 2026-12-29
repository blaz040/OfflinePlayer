package com.offlineplayer.core.protocols

import com.offlineplayer.core.model.RemoteEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class MediaCatalogParserTest {

    @Test
    fun parsesMoviesSeriesSeasonsAndSidecarSubtitles() {
        val entries = listOf(
            RemoteEntry("/Movies/Dune (2021)/Dune.2021.1080p.HEVC.mkv", "Dune.2021.1080p.HEVC.mkv", false, 5_000_000L),
            RemoteEntry("/Movies/Dune (2021)/Dune.2021.1080p.HEVC.en.srt", "Dune.2021.1080p.HEVC.en.srt", false, 1024L),
            RemoteEntry("/Shows/Severance/Season 01/Severance.S01E02.Half.Loop.1080p.mkv", "Severance.S01E02.Half.Loop.1080p.mkv", false, 1_200_000L),
            RemoteEntry("/Shows/Severance/Season 01/Severance.S01E01.Good.News.mkv", "Severance.S01E01.Good.News.mkv", false, 1_100_000L),
            RemoteEntry("/Shows/Severance/Season 01/Severance.S01E01.Good.News.sl.srt", "Severance.S01E01.Good.News.sl.srt", false, 800L),
            RemoteEntry("/Shows/Severance/Season 02/Severance.2x01.Hello.Ms.Cobel.mkv", "Severance.2x01.Hello.Ms.Cobel.mkv", false, 1_300_000L),
            RemoteEntry("/Shows/Severance/poster.jpg", "poster.jpg", false, 40_000L),
        )

        val catalog = MediaCatalogParser.parse(entries)

        assertEquals(1, catalog.movies.size)
        val movie = catalog.movies.first()
        assertEquals("Dune", movie.title)
        assertEquals(2021, movie.year)
        assertEquals(1, movie.sidecars.size)
        assertEquals("en", movie.sidecars.first().language)

        assertEquals(1, catalog.series.size)
        val series = catalog.series.first()
        assertEquals("Severance", series.title)
        assertEquals(2, series.seasons.size)
        assertEquals(listOf(1, 2), series.seasons[0].episodes.map { it.episodeNumber })
        assertEquals("Good News", series.seasons[0].episodes[0].title)
        assertEquals(1, series.seasons[0].episodes[0].sidecars.size)
        assertEquals("sl", series.seasons[0].episodes[0].sidecars.first().language)
        assertEquals(2, series.seasons[1].seasonNumber)
        assertEquals(1, series.seasons[1].episodes.first().episodeNumber)
    }

    @Test
    fun parsesNfoMetadataSummary() {
        val xml = """
            <movie>
              <title>Blade Runner 2049</title>
              <year>2017</year>
              <plot>A young blade runner discovers a secret.</plot>
            </movie>
        """.trimIndent()

        val summary = MediaCatalogParser.parseNfoSummary(xml)
        assertNotNull(summary)
        assertEquals("Blade Runner 2049", summary?.title)
        assertEquals(2017, summary?.year)
        assertEquals("A young blade runner discovers a secret.", summary?.overview)
    }
}
