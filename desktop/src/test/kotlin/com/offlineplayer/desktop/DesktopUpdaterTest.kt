package com.offlineplayer.desktop

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DesktopUpdaterTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun comparesDesktopVersionsCorrectly() {
        assertTrue(DesktopVersionComparator.isNewer("v0.3.3", "0.3.2"))
        assertFalse(DesktopVersionComparator.isNewer("0.3.2", "0.3.2"))
        assertFalse(DesktopVersionComparator.isNewer("v0.3.1", "0.3.2"))
        assertTrue(DesktopVersionComparator.isNewer("v1.0.0", "0.9.9"))
        assertFalse(DesktopVersionComparator.isNewer("0.3.2-rc1", "0.3.2"))
    }

    @Test
    fun selectsLinuxTarGzAndWindowsMsiAssets() {
        val linuxReleaseJson = """
            {
              "tag_name": "v0.3.3",
              "html_url": "https://github.com/blaz040/OfflinePlayer/releases/tag/v0.3.3",
              "body": "Desktop update test",
              "assets": [
                {
                  "name": "offlineplayer_0.3.3-1_amd64.deb",
                  "size": 95000000,
                  "browser_download_url": "https://example.com/offlineplayer_0.3.3-1_amd64.deb"
                },
                {
                  "name": "OfflinePlayer-linux-x64.tar.gz",
                  "size": 109000000,
                  "browser_download_url": "https://example.com/OfflinePlayer-linux-x64.tar.gz"
                }
              ]
            }
        """.trimIndent()

        val linuxTar = DesktopReleaseParser.parseRelease(linuxReleaseJson, DesktopTargetOs.LINUX, preferDebOnLinux = false)
        assertNotNull(linuxTar)
        assertEquals("OfflinePlayer-linux-x64.tar.gz", linuxTar?.assetName)
        assertEquals("0.3.3", linuxTar?.versionName)

        val linuxDeb = DesktopReleaseParser.parseRelease(linuxReleaseJson, DesktopTargetOs.LINUX, preferDebOnLinux = true)
        assertNotNull(linuxDeb)
        assertEquals("offlineplayer_0.3.3-1_amd64.deb", linuxDeb?.assetName)

        val windowsReleaseJson = """
            {
              "tag_name": "v0.3.3",
              "assets": [
                {
                  "name": "OfflinePlayer-windows-x64-portable.zip",
                  "size": 120000000,
                  "browser_download_url": "https://example.com/OfflinePlayer-windows-x64-portable.zip"
                },
                {
                  "name": "OfflinePlayer-0.3.3.msi",
                  "size": 118000000,
                  "browser_download_url": "https://example.com/OfflinePlayer-0.3.3.msi"
                }
              ]
            }
        """.trimIndent()

        val winMsi = DesktopReleaseParser.parseRelease(windowsReleaseJson, DesktopTargetOs.WINDOWS)
        assertNotNull(winMsi)
        assertEquals("OfflinePlayer-0.3.3.msi", winMsi?.assetName)

        val windowsZipOnlyJson = """
            {
              "tag_name": "v0.3.3",
              "assets": [
                {
                  "name": "OfflinePlayer-windows-x64-portable.zip",
                  "size": 120000000,
                  "browser_download_url": "https://example.com/OfflinePlayer-windows-x64-portable.zip"
                }
              ]
            }
        """.trimIndent()

        val winZip = DesktopReleaseParser.parseRelease(windowsZipOnlyJson, DesktopTargetOs.WINDOWS)
        assertNotNull(winZip)
        assertEquals("OfflinePlayer-windows-x64-portable.zip", winZip?.assetName)
    }

    @Test
    fun skipsDraftAndApkOnlyReleasesInList() {
        val releasesJson = """
            [
              {
                "tag_name": "v0.5.0",
                "draft": true,
                "assets": [
                  {
                    "name": "OfflinePlayer-linux-x64.tar.gz",
                    "size": 1000,
                    "browser_download_url": "https://example.com/draft.tar.gz"
                  }
                ]
              },
              {
                "tag_name": "v0.4.0",
                "draft": false,
                "assets": [
                  {
                    "name": "OfflinePlayer-v0.4.0.apk",
                    "size": 12000000,
                    "browser_download_url": "https://example.com/app.apk"
                  }
                ]
              },
              {
                "tag_name": "v0.3.5",
                "draft": false,
                "assets": [
                  {
                    "name": "OfflinePlayer-linux-x64.tar.gz",
                    "size": 110000000,
                    "browser_download_url": "https://example.com/v0.3.5-linux-x64.tar.gz"
                  }
                ]
              }
            ]
        """.trimIndent()

        val selected = DesktopReleaseParser.parseReleaseList(releasesJson, DesktopTargetOs.LINUX)
        assertNotNull(selected)
        assertEquals("0.3.5", selected?.versionName)
        assertEquals("https://example.com/v0.3.5-linux-x64.tar.gz", selected?.assetUrl)
    }

    @Test
    fun checksMockGitHubApiAndRespectsThrottle() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val payload = """
                {
                  "tag_name": "v0.3.4",
                  "html_url": "https://github.com/blaz040/OfflinePlayer/releases/tag/v0.3.4",
                  "body": "Bug fixes and improvements",
                  "assets": [
                    {
                      "name": "OfflinePlayer-linux-x64.tar.gz",
                      "size": 111000000,
                      "browser_download_url": "https://example.com/OfflinePlayer-linux-x64.tar.gz"
                    }
                  ]
                }
            """.trimIndent()
            server.enqueue(MockResponse().setResponseCode(200).setBody(payload))

            val updater = DesktopUpdater(
                configDir = tempFolder.newFolder("config"),
                updatesDir = tempFolder.newFolder("updates"),
                currentVersion = "0.3.2",
                targetOs = DesktopTargetOs.LINUX,
                latestReleaseUrl = server.url("/releases/latest").toString(),
                releasesListUrl = server.url("/releases").toString(),
            )

            updater.checkForUpdate(autoDownload = false)
            val state = updater.state.value
            assertTrue("Expected UpdateAvailable, got $state", state is DesktopUpdateState.UpdateAvailable)
            val info = (state as DesktopUpdateState.UpdateAvailable).info
            assertEquals("0.3.4", info.versionName)
            assertEquals("https://example.com/OfflinePlayer-linux-x64.tar.gz", info.assetUrl)
            assertEquals(1, server.requestCount)

            updater.checkIfDue(autoDownload = false)
            assertEquals(1, server.requestCount)
        } finally {
            server.shutdown()
        }
    }
}
