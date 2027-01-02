package com.offlineplayer.desktop

import com.offlineplayer.core.model.CatalogEpisode
import com.offlineplayer.core.model.CatalogMovie
import com.offlineplayer.core.model.ConnectionTestResult
import com.offlineplayer.core.model.DownloadTask
import com.offlineplayer.core.model.MediaType
import com.offlineplayer.core.model.ProtocolType
import com.offlineplayer.core.model.RemoteEntry
import com.offlineplayer.core.model.ServerConfig
import com.offlineplayer.core.model.SubtitleSidecar
import com.offlineplayer.core.protocols.MediaSourceProvider
import com.offlineplayer.core.protocols.RemoteStream
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException

class DesktopSyncEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeProvider(
        override val server: ServerConfig,
        private val files: Map<String, ByteArray>,
        private val etags: Map<String, String> = emptyMap(),
    ) : MediaSourceProvider {
        val offsets = mutableListOf<Pair<String, Long>>()
        override suspend fun testConnection(): ConnectionTestResult = ConnectionTestResult.Success("ok", true)
        override suspend fun list(path: String): List<RemoteEntry> = emptyList()
        override suspend fun stat(path: String): RemoteEntry? = files[path]?.let {
            RemoteEntry(path, path.substringAfterLast('/'), false, it.size.toLong(), etag = etags[path])
        }
        override suspend fun openStreamFromOffset(path: String, offsetBytes: Long): RemoteStream {
            offsets.add(path to offsetBytes)
            val data = files[path] ?: throw IOException("Missing $path")
            val start = offsetBytes.toInt().coerceIn(0, data.size)
            val slice = data.copyOfRange(start, data.size)
            return RemoteStream(ByteArrayInputStream(slice), slice.size.toLong(), start.toLong())
        }
    }

    @Test
    fun downloadsResumesRestartsOnEtagAndSavesSubtitles() = runTest {
        val cfgDir = tempFolder.newFolder("cfg")
        val dlDir = tempFolder.newFolder("dl")
        val store = DesktopStateStore(cfgDir)
        val srv = ServerConfig("s1", "Srv", ProtocolType.SFTP, "127.0.0.1", credentialRef = "c1")
        val payload = "DESKTOP_OFFLINE_VIDEO_BYTES_12345".toByteArray()
        val sub = "1\n00:00:00,000 --> 00:00:01,000\nHi\n".toByteArray()
        val provider = FakeProvider(
            srv,
            mapOf("/movies/a.mkv" to payload, "/movies/a.en.srt" to sub),
            mapOf("/movies/a.mkv" to "etag-2"),
        )

        val engine = DesktopSyncEngine(
            store = store,
            providerFactory = { _, _ -> provider },
            freeSpaceProvider = { 10_000L * 1024L * 1024L },
            acPowerCheck = { true },
            notifier = { _, _ -> },
        )
        try {
            engine.setDownloadDir(dlDir)
            engine.saveServer(srv, com.offlineplayer.core.model.ServerCredentials(password = "pw"))

            // Resumes from existing 10-byte .part file with matching ETag
            val part = File(dlDir, "t1.part").apply { writeBytes(payload.copyOfRange(0, 10)) }
            val dest = File(dlDir, "a.mkv")
            val task = DownloadTask(
                id = "t1", serverId = "s1", mediaKey = "m1", title = "Movie A", mediaType = MediaType.MOVIE,
                remotePath = "/movies/a.mkv", remoteEtag = "etag-2", totalBytes = payload.size.toLong(),
                partPath = part.absolutePath, finalPath = dest.absolutePath,
                sidecarRemotePaths = listOf(SubtitleSidecar("/movies/a.en.srt", "en", "srt")),
            )
            // Seed task into engine
            val outcome = engine.downloadTask(provider, task, minFreeSpaceMb = 100L)
            assertEquals(listOf("/movies/a.mkv" to 10L, "/movies/a.en.srt" to 0L), provider.offsets)
            assertFalse(part.exists())
            assertTrue(File(outcome.first).exists())
            assertEquals(payload.size.toLong(), outcome.second)
            assertEquals(1, outcome.third.size)
            assertTrue(File(outcome.third.first()).exists())

            // Changed ETag discards stale .part and restarts from byte 0
            provider.offsets.clear()
            val stalePart = File(dlDir, "t_stale.part").apply { writeBytes("OLD_STALE_BYTES".toByteArray()) }
            val destStale = File(dlDir, "stale.mkv")
            val staleTask = task.copy(
                id = "t_stale",
                remoteEtag = "etag-1",
                partPath = stalePart.absolutePath,
                finalPath = destStale.absolutePath,
                sidecarRemotePaths = emptyList(),
            )
            engine.downloadTask(provider, staleTask, minFreeSpaceMb = 100L)
            assertEquals(listOf("/movies/a.mkv" to 0L), provider.offsets)
            assertEquals(String(payload), destStale.readText())
        } finally {
            engine.close()
        }
    }

    @Test(expected = IOException::class)
    fun enforcesFreeSpaceGuard() = runTest {
        val store = DesktopStateStore(tempFolder.newFolder("cfg2"))
        val dlDir = tempFolder.newFolder("dl2")
        val srv = ServerConfig("s1", "Srv", ProtocolType.SFTP, "127.0.0.1", credentialRef = "c1")
        val provider = FakeProvider(srv, mapOf("/a.mkv" to "DATA".toByteArray()))
        val engine = DesktopSyncEngine(
            store = store,
            providerFactory = { _, _ -> provider },
            freeSpaceProvider = { 10L * 1024L * 1024L },
            acPowerCheck = { true },
            notifier = { _, _ -> },
        )
        try {
            engine.setDownloadDir(dlDir)
            val task = DownloadTask(
                id = "t2", serverId = "s1", mediaKey = "m2", title = "Big", mediaType = MediaType.MOVIE,
                remotePath = "/a.mkv", totalBytes = 4L,
                partPath = File(dlDir, "t2.part").absolutePath, finalPath = File(dlDir, "big.mkv").absolutePath,
            )
            engine.downloadTask(provider, task, minFreeSpaceMb = 500L)
        } finally {
            engine.close()
        }
    }

    @Test
    fun removesCompletedDownloadFromQueueAfterSyncPass() = runTest {
        val store = DesktopStateStore(tempFolder.newFolder("cfg3"))
        val dlDir = tempFolder.newFolder("dl3")
        val srv = ServerConfig("s1", "Srv", ProtocolType.SFTP, "127.0.0.1", credentialRef = "c1")
        val bytes = "COMPLETED_MOVIE".toByteArray()
        val provider = FakeProvider(srv, mapOf("/movies/done.mkv" to bytes))
        val engine = DesktopSyncEngine(
            store = store,
            providerFactory = { _, _ -> provider },
            freeSpaceProvider = { 10_000L * 1024L * 1024L },
            acPowerCheck = { true },
            notifier = { _, _ -> },
        )
        try {
            engine.setDownloadDir(dlDir)
            engine.saveServer(srv, com.offlineplayer.core.model.ServerCredentials(password = "pw"))
            engine.enqueueMovie(
                serverId = "s1",
                movie = CatalogMovie(
                    mediaKey = "m-done",
                    title = "Done Movie",
                    remotePath = "/movies/done.mkv",
                    sizeBytes = bytes.size.toLong(),
                ),
                startNow = false,
            )
            assertEquals(1, engine.tasks.value.size)

            engine.runSyncPass()

            assertEquals(1, engine.localMedia.value.size)
            assertTrue(engine.tasks.value.isEmpty())
            assertTrue(store.loadState().tasks.isEmpty())
        } finally {
            engine.close()
        }
    }

    @Test
    fun keepsFullEpisodeNameInQueueAndOfflineLibrary() = runTest {
        val store = DesktopStateStore(tempFolder.newFolder("cfg4"))
        val dlDir = tempFolder.newFolder("dl4")
        val srv = ServerConfig("s1", "Srv", ProtocolType.JELLYFIN, "127.0.0.1", credentialRef = "c1")
        val bytes = "EPISODE_DATA".toByteArray()
        val provider = FakeProvider(srv, mapOf("ep-wano-20" to bytes))
        val engine = DesktopSyncEngine(
            store = store,
            providerFactory = { _, _ -> provider },
            freeSpaceProvider = { 10_000L * 1024L * 1024L },
            acPowerCheck = { true },
            notifier = { _, _ -> },
        )
        try {
            engine.setDownloadDir(dlDir)
            engine.saveServer(srv, com.offlineplayer.core.model.ServerCredentials(apiToken = "tok"))
            engine.enqueueEpisode(
                serverId = "s1",
                seriesTitle = "One Piece",
                episode = CatalogEpisode(
                    mediaKey = "jf:ep-wano-20",
                    seriesTitle = "One Piece",
                    seasonNumber = 20,
                    episodeNumber = 0,
                    title = "wano_20",
                    remotePath = "ep-wano-20",
                    fileNameHint = "wano_20.mkv",
                    sizeBytes = bytes.size.toLong(),
                ),
                startNow = false,
            )
            assertEquals("One Piece · wano_20", engine.tasks.value.single().title)

            engine.runSyncPass()

            assertEquals("One Piece · wano_20", engine.localMedia.value.single().title)
            assertTrue(engine.tasks.value.isEmpty())
        } finally {
            engine.close()
        }
    }

    @Test
    fun upgradesLegacyQueuedTaskTitleOnLoadAndSyncCompletion() = runTest {
        val cfgDir = tempFolder.newFolder("cfg5")
        val dlDir = tempFolder.newFolder("dl5")
        val store = DesktopStateStore(cfgDir)
        val srv = ServerConfig("s1", "Srv", ProtocolType.JELLYFIN, "127.0.0.1", credentialRef = "c1")
        val bytes = "WANO16_BYTES".toByteArray()
        val provider = FakeProvider(srv, mapOf("ep-wano-16" to bytes))

        val legacyTask = DownloadTask(
            id = "t-old",
            serverId = "s1",
            mediaKey = "jf:ep-wano-16",
            title = "OnePace · S01E00",
            subtitle = "Wano_16",
            mediaType = MediaType.EPISODE,
            seriesTitle = "OnePace",
            seasonNumber = 1,
            episodeNumber = 0,
            remotePath = "ep-wano-16",
            totalBytes = bytes.size.toLong(),
            partPath = File(dlDir, "t-old.part").absolutePath,
            finalPath = File(dlDir, "Wano_16_1a2b3c4d.mkv").absolutePath,
        )
        store.saveCredentials("c1", com.offlineplayer.core.model.ServerCredentials(apiToken = "tok"))
        store.saveState(
            DesktopPersistedState(
                servers = listOf(srv),
                tasks = listOf(legacyTask),
                downloadDir = dlDir.absolutePath,
            )
        )

        val engine = DesktopSyncEngine(
            store = store,
            providerFactory = { _, _ -> provider },
            freeSpaceProvider = { 10_000L * 1024L * 1024L },
            acPowerCheck = { true },
            notifier = { _, _ -> },
        )
        try {
            assertEquals("OnePace · Wano_16", engine.tasks.value.single().title)
            assertEquals("OnePace · Wano_16", store.loadState().tasks.single().title)

            engine.runSyncPass()

            assertEquals("OnePace · Wano_16", engine.localMedia.value.single().title)
            assertTrue(engine.tasks.value.isEmpty())
        } finally {
            engine.close()
        }
    }
}
