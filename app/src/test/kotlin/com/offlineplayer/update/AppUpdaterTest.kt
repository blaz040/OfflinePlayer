package com.offlineplayer.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {

    @Test
    fun comparesVersionCodesAndSemverCorrectly() {
        assertTrue(ReleaseVersionComparator.isNewer("0.3.0", 3, "0.2.0", 2))
        assertFalse(ReleaseVersionComparator.isNewer("0.2.0", 2, "0.3.0", 3))
        assertFalse(ReleaseVersionComparator.isNewer("0.3.0", 3, "0.3.0", 3))
        assertTrue(ReleaseVersionComparator.isNewer("v0.4.0", 0, "0.3.0", 3))
        assertTrue(ReleaseVersionComparator.isNewer("0.3.0", 4, "0.3.0", 3))
    }

    @Test
    fun parsesGitHubReleaseJsonAndUpdateManifest() {
        val releaseJson = """
            {
              "tag_name": "v0.4.0",
              "body": "Added new features",
              "assets": [
                {
                  "name": "OfflinePlayer-v0.4.0.apk",
                  "size": 12400000,
                  "browser_download_url": "https://github.com/blaz040/OfflinePlayer/releases/download/v0.4.0/OfflinePlayer-v0.4.0.apk"
                },
                {
                  "name": "update-manifest.json",
                  "size": 240,
                  "browser_download_url": "https://github.com/blaz040/OfflinePlayer/releases/download/v0.4.0/update-manifest.json"
                }
              ]
            }
        """.trimIndent()
        val manifestJson = """
            {
              "versionName": "0.4.0",
              "versionCode": 4,
              "apkFileName": "OfflinePlayer-v0.4.0.apk",
              "downloadUrl": "https://github.com/blaz040/OfflinePlayer/releases/download/v0.4.0/OfflinePlayer-v0.4.0.apk"
            }
        """.trimIndent()

        assertEquals(
            "https://github.com/blaz040/OfflinePlayer/releases/download/v0.4.0/update-manifest.json",
            GitHubReleaseParser.manifestAssetUrl(releaseJson),
        )
        val info = GitHubReleaseParser.parseRelease(releaseJson, manifestJson)
        assertNotNull(info)
        assertEquals("0.4.0", info?.versionName)
        assertEquals(4, info?.versionCode)
        assertEquals("OfflinePlayer-v0.4.0.apk", info?.apkFileName)
        assertEquals(12400000L, info?.apkSizeBytes)
    }
}
