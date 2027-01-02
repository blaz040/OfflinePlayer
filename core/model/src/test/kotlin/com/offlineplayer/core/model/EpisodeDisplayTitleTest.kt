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
    fun recoversLegacyDownloadedEpisodeNameFromFilePathAndSafUri() {
        val legacyPath = LocalMediaItem(
            mediaKey = "jf:old-1",
            serverId = "s1",
            mediaType = MediaType.EPISODE,
            title = "OnePace · S01E00",
            seriesTitle = "OnePace",
            seasonNumber = 1,
            episodeNumber = 0,
            localFilePath = "/home/user/Videos/OfflinePlayer/s1/Wano_15_1a2b3c4d.mkv",
            sizeBytes = 100L,
            downloadedAtEpochMs = 1L,
        )
        assertEquals("OnePace · Wano_15", legacyPath.displayTitle)

        val legacySaf = legacyPath.copy(
            localFilePath = "content://com.android.externalstorage.documents/tree/primary%3ADownload%2FOnePace/document/primary%3ADownload%2FOnePace%2FWano_15_1a2b3c4d.mkv",
        )
        assertEquals("OnePace · Wano_15", legacySaf.displayTitle)

        val syntheticFile = legacyPath.copy(
            localFilePath = "/home/user/Videos/OfflinePlayer/s1/OnePace.S01E00_1a2b3c4d.mkv",
        )
        assertEquals("OnePace · S01E00", syntheticFile.displayTitle)
        assertEquals("OnePace · Wano_15", syntheticFile.withResolvedEpisodeName("Wano_15"))

        val realEpNum = legacyPath.copy(title = "Severance · S01E01", seriesTitle = "Severance", episodeNumber = 1)
        assertEquals("Severance · S01E01 · Good News", realEpNum.withResolvedEpisodeName("Good News"))

        val opaqueSaf = legacyPath.copy(
            localFilePath = "content://com.android.providers.media.documents/document/video%3A12345",
        )
        assertEquals("OnePace · S01E00", opaqueSaf.displayTitle)

        val current = legacyPath.copy(title = "OnePace · Wano_15")
        assertEquals("OnePace · Wano_15", current.displayTitle)
    }

    @Test
    fun resolvesLegacyQueuedDownloadTaskTitle() {
        val task = DownloadTask(
            id = "t-legacy",
            serverId = "s1",
            mediaKey = "jf:wano-16",
            title = "OnePace · S01E00",
            subtitle = "Wano_16",
            mediaType = MediaType.EPISODE,
            seriesTitle = "OnePace",
            seasonNumber = 1,
            episodeNumber = 0,
            remotePath = "ep-16",
            partPath = "/tmp/t-legacy.part",
            finalPath = "/tmp/Wano_16.mkv",
        )
        assertEquals("OnePace · Wano_16", task.displayTitle)
    }

    @Test
    fun naturalCompareOrdersEpisodesNumerically() {
        val sorted = listOf("OnePace · Wano_20", "OnePace · Wano_2", "OnePace · Wano_10")
            .sortedWith(::naturalCompare)
        assertEquals(listOf("OnePace · Wano_2", "OnePace · Wano_10", "OnePace · Wano_20"), sorted)
    }
}
