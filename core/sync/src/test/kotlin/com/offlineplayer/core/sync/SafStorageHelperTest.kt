package com.offlineplayer.core.sync

import org.junit.Assert.assertEquals
import org.junit.Test

class SafStorageHelperTest {

    @Test
    fun formatsFriendlyFolderNames() {
        assertEquals("App Private Folder (Default)", SafStorageHelper.friendlyFolderName(null))
        assertEquals(
            "Internal Storage / Movies/Offline",
            SafStorageHelper.friendlyFolderName("content://com.android.externalstorage.documents/tree/primary%3AMovies%2FOffline"),
        )
        assertEquals(
            "External (ABCD-1234) / Videos",
            SafStorageHelper.friendlyFolderName("content://com.android.externalstorage.documents/tree/ABCD-1234%3AVideos"),
        )
    }

    @Test
    fun guessesVideoAndSubtitleMimeTypes() {
        assertEquals("video/x-matroska", SafStorageHelper.guessMimeType("Dune.mkv"))
        assertEquals("video/mp4", SafStorageHelper.guessMimeType("Clip.MP4"))
        assertEquals("application/x-subrip", SafStorageHelper.guessMimeType("Dune.en.srt"))
        assertEquals("text/vtt", SafStorageHelper.guessMimeType("Dune.en.vtt"))
    }
}
