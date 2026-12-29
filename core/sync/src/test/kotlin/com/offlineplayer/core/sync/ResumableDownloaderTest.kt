package com.offlineplayer.core.sync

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
import java.io.IOException

class ResumableDownloaderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val fakeServer = ServerConfig(
        id = "srv",
        name = "Fake",
        protocol = ProtocolType.SFTP,
        host = "127.0.0.1",
        credentialRef = "cred",
    )

    private class FakeProvider(
        override val server: ServerConfig,
        private val files: Map<String, ByteArray>,
        private val etags: Map<String, String> = emptyMap(),
    ) : MediaSourceProvider {
        val requestedOffsets = mutableListOf<Pair<String, Long>>()

        override suspend fun testConnection(): ConnectionTestResult = ConnectionTestResult.Success("ok", true)

        override suspend fun list(path: String): List<RemoteEntry> = emptyList()

        override suspend fun stat(path: String): RemoteEntry? {
            val bytes = files[path] ?: return null
            return RemoteEntry(
                path = path,
                name = path.substringAfterLast('/'),
                isDirectory = false,
                sizeBytes = bytes.size.toLong(),
                etag = etags[path],
            )
        }

        override suspend fun openStreamFromOffset(path: String, offsetBytes: Long): RemoteStream {
            requestedOffsets.add(path to offsetBytes)
            val bytes = files[path] ?: throw IOException("Not found: $path")
            val start = offsetBytes.toInt().coerceIn(0, bytes.size)
            val slice = bytes.copyOfRange(start, bytes.size)
            return RemoteStream(
                inputStream = ByteArrayInputStream(slice),
                contentLength = slice.size.toLong(),
                resumedFromOffset = start.toLong(),
            )
        }
    }

    @Test
    fun downloadsFreshFileAndRenamesAtomically() = runTest {
        val payload = "OFFLINE_PLAYER_MEDIA_PAYLOAD_0123456789".toByteArray()
        val provider = FakeProvider(fakeServer, mapOf("/movies/film.mkv" to payload))
        val partFile = tempFolder.newFile("t1.part").apply { delete() }
        val finalFile = tempFolder.newFile("film.mkv").apply { delete() }
        val downloader = ResumableDownloader(freeSpaceProvider = { 5_000L * 1024L * 1024L })

        val task = DownloadTask(
            id = "t1",
            serverId = "srv",
            mediaKey = "m1",
            title = "Film",
            mediaType = MediaType.MOVIE,
            remotePath = "/movies/film.mkv",
            totalBytes = payload.size.toLong(),
            partPath = partFile.absolutePath,
            finalPath = finalFile.absolutePath,
        )

        val outcome = downloader.download(provider, task, minFreeSpaceMb = 100L) { _, _ -> }
        assertEquals(payload.size.toLong(), outcome.totalBytes)
        assertTrue(finalFile.exists())
        assertFalse(partFile.exists())
        assertEquals(payload.toList(), finalFile.readBytes().toList())
        assertEquals(listOf("/movies/film.mkv" to 0L), provider.requestedOffsets)
    }

    @Test
    fun resumesFromExistingPartFileOffset() = runTest {
        val fullPayload = "ABCDEFGHIJKLMNOPQRST".toByteArray()
        val provider = FakeProvider(fakeServer, mapOf("/movies/film.mkv" to fullPayload), mapOf("/movies/film.mkv" to "v1"))
        val partFile = tempFolder.newFile("t2.part").apply { writeBytes(fullPayload.copyOfRange(0, 8)) }
        val finalFile = tempFolder.newFile("film2.mkv").apply { delete() }
        val downloader = ResumableDownloader(freeSpaceProvider = { 5_000L * 1024L * 1024L })

        val task = DownloadTask(
            id = "t2",
            serverId = "srv",
            mediaKey = "m2",
            title = "Film 2",
            mediaType = MediaType.MOVIE,
            remotePath = "/movies/film.mkv",
            remoteEtag = "v1",
            totalBytes = fullPayload.size.toLong(),
            partPath = partFile.absolutePath,
            finalPath = finalFile.absolutePath,
        )

        downloader.download(provider, task, minFreeSpaceMb = 100L) { _, _ -> }
        assertEquals(listOf("/movies/film.mkv" to 8L), provider.requestedOffsets)
        assertEquals("ABCDEFGHIJKLMNOPQRST", finalFile.readText())
    }

    @Test
    fun restartsFromZeroWhenRemoteEtagChanged() = runTest {
        val newPayload = "NEW_VERSION_CONTENT_XYZ".toByteArray()
        val provider = FakeProvider(fakeServer, mapOf("/movies/film.mkv" to newPayload), mapOf("/movies/film.mkv" to "v2"))
        val partFile = tempFolder.newFile("t3.part").apply { writeBytes("OLD_STALE".toByteArray()) }
        val finalFile = tempFolder.newFile("film3.mkv").apply { delete() }
        val downloader = ResumableDownloader(freeSpaceProvider = { 5_000L * 1024L * 1024L })

        val task = DownloadTask(
            id = "t3",
            serverId = "srv",
            mediaKey = "m3",
            title = "Film 3",
            mediaType = MediaType.MOVIE,
            remotePath = "/movies/film.mkv",
            remoteEtag = "v1",
            totalBytes = newPayload.size.toLong(),
            partPath = partFile.absolutePath,
            finalPath = finalFile.absolutePath,
        )

        downloader.download(provider, task, minFreeSpaceMb = 100L) { _, _ -> }
        assertEquals(listOf("/movies/film.mkv" to 0L), provider.requestedOffsets)
        assertEquals("NEW_VERSION_CONTENT_XYZ", finalFile.readText())
    }

    @Test
    fun downloadsSidecarSubtitlesAlongsideVideo() = runTest {
        val videoBytes = "VIDEO".toByteArray()
        val subBytes = "1\n00:00:00,000 --> 00:00:02,000\nHello\n".toByteArray()
        val provider = FakeProvider(
            fakeServer,
            mapOf(
                "/movies/clip.mkv" to videoBytes,
                "/movies/clip.en.srt" to subBytes,
            ),
        )
        val partFile = tempFolder.newFile("t4.part").apply { delete() }
        val finalFile = tempFolder.newFile("clip.mkv").apply { delete() }
        val downloader = ResumableDownloader(freeSpaceProvider = { 5_000L * 1024L * 1024L })

        val task = DownloadTask(
            id = "t4",
            serverId = "srv",
            mediaKey = "m4",
            title = "Clip",
            mediaType = MediaType.MOVIE,
            remotePath = "/movies/clip.mkv",
            totalBytes = videoBytes.size.toLong(),
            partPath = partFile.absolutePath,
            finalPath = finalFile.absolutePath,
            sidecarRemotePaths = listOf(SubtitleSidecar("/movies/clip.en.srt", "en", "srt")),
        )

        val outcome = downloader.download(provider, task, minFreeSpaceMb = 100L) { _, _ -> }
        assertEquals(1, outcome.subtitleLocalPaths.size)
        assertTrue(java.io.File(outcome.subtitleLocalPaths.first()).exists())
    }

    @Test(expected = IOException::class)
    fun rejectsDownloadWhenBelowFreeSpaceReserve() = runTest {
        val provider = FakeProvider(fakeServer, mapOf("/movies/clip.mkv" to "VIDEO".toByteArray()))
        val partFile = tempFolder.newFile("t5.part").apply { delete() }
        val finalFile = tempFolder.newFile("clip5.mkv").apply { delete() }
        val downloader = ResumableDownloader(freeSpaceProvider = { 50L * 1024L * 1024L })

        val task = DownloadTask(
            id = "t5",
            serverId = "srv",
            mediaKey = "m5",
            title = "Clip",
            mediaType = MediaType.MOVIE,
            remotePath = "/movies/clip.mkv",
            totalBytes = 5L,
            partPath = partFile.absolutePath,
            finalPath = finalFile.absolutePath,
        )

        downloader.download(provider, task, minFreeSpaceMb = 500L) { _, _ -> }
    }

    @Test
    fun savesToCustomFolderAndDeletesPartFile() = runTest {
        val videoBytes = "CUSTOM_SAF_VIDEO".toByteArray()
        val subBytes = "SUBTITLE_DATA".toByteArray()
        val provider = FakeProvider(
            fakeServer,
            mapOf(
                "/movies/saf.mkv" to videoBytes,
                "/movies/saf.sl.srt" to subBytes,
            ),
        )
        val partFile = tempFolder.newFile("t6.part").apply { delete() }
        val finalFile = tempFolder.newFile("saf.mkv").apply { delete() }
        val downloader = ResumableDownloader(freeSpaceProvider = { 5_000L * 1024L * 1024L })
        val savedNames = mutableListOf<String>()

        val task = DownloadTask(
            id = "t6",
            serverId = "srv",
            mediaKey = "m6",
            title = "SAF Movie",
            mediaType = MediaType.MOVIE,
            remotePath = "/movies/saf.mkv",
            totalBytes = videoBytes.size.toLong(),
            partPath = partFile.absolutePath,
            finalPath = finalFile.absolutePath,
            sidecarRemotePaths = listOf(SubtitleSidecar("/movies/saf.sl.srt", "sl", "srt")),
        )

        val outcome = downloader.download(
            provider = provider,
            task = task,
            minFreeSpaceMb = 100L,
            customSaveAction = { fileName, _, src ->
                savedNames.add(fileName)
                src.delete()
                "content://com.android.externalstorage.documents/document/primary%3AMovies%2F$fileName"
            },
        ) { _, _ -> }

        assertFalse(partFile.exists())
        assertTrue(outcome.finalFilePath.startsWith("content://"))
        assertEquals(listOf("saf.mkv", "saf.sl.srt"), savedNames)
        assertEquals(1, outcome.subtitleLocalPaths.size)
        assertTrue(outcome.subtitleLocalPaths.first().startsWith("content://"))
    }
}
