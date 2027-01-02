package com.offlineplayer.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EpisodeDisplayTitleTest {

    @Test
    fun formatsUnnumberedCustomNamedEpisodeWithoutFakeE00() {
        val ep = CatalogEpisode(
            mediaKey = "jf:ep-wano",
            seriesTitle = "One Piece",
            seasonNumber = 20,
            episodeNumber = 0,
            title = "wano_20",
            remotePath = "ep-wano",
            fileNameHint = "wano_20.mkv",
        )

        assertEquals("wano_20", ep.browseDisplayTitle())
        assertNull(ep.secondaryFileName())
        assertEquals("One Piece · wano_20", ep.fullDisplayTitle())
    }

    @Test
    fun preservesOriginalFileNameWhenJellyfinUsesGenericTitle() {
        val ep = CatalogEpisode(
            mediaKey = "jf:ep-20",
            seriesTitle = "One Piece",
            seasonNumber = 20,
            episodeNumber = 20,
            title = "Episode 20",
            remotePath = "ep-20",
            fileNameHint = "wano_20.mkv",
        )

        assertEquals("E20 · Episode 20", ep.browseDisplayTitle())
        assertEquals("wano_20.mkv", ep.secondaryFileName())
        assertEquals("One Piece · S20E20 · Episode 20 (wano_20)", ep.fullDisplayTitle())
    }

    @Test
    fun omitsRedundantFileNameParenthesesForStandardEpisodes() {
        val ep = CatalogEpisode(
            mediaKey = "path:/Shows/Severance/Season 01/Severance.S01E01.Good.News.1080p.mkv",
            seriesTitle = "Severance",
            seasonNumber = 1,
            episodeNumber = 1,
            title = "Good News",
            remotePath = "/Shows/Severance/Season 01/Severance.S01E01.Good.News.1080p.mkv",
            fileNameHint = "Severance.S01E01.Good.News.1080p.mkv",
        )

        assertEquals("E01 · Good News", ep.browseDisplayTitle())
        assertEquals("Severance · S01E01 · Good News", ep.fullDisplayTitle())
    }

    @Test
    fun recoversLegacyDownloadedEpisodeNameFromLocalPath() {
        val legacy = LocalMediaItem(
            mediaKey = "jf:old",
            serverId = "s1",
            mediaType = MediaType.EPISODE,
            title = "One Piece · S01E00",
            seriesTitle = "One Piece",
            seasonNumber = 1,
            episodeNumber = 0,
            localFilePath = "/home/user/Videos/OfflinePlayer/s1/wano_20_1a2b3c4d.mkv",
            sizeBytes = 100L,
            downloadedAtEpochMs = 1L,
        )
        assertEquals("One Piece · S01E00 · wano_20", legacy.displayTitle)

        val current = legacy.copy(title = "One Piece · wano_20")
        assertEquals("One Piece · wano_20", current.displayTitle)
    }
}
