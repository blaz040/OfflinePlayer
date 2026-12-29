package com.offlineplayer.core.sync

import android.content.Context
import android.os.Environment
import android.os.StatFs
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class StoragePaths @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    fun mediaRootDir(): File {
        val base = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: File(context.filesDir, "media")
        if (!base.exists()) base.mkdirs()
        return base
    }

    fun partsDir(): File {
        val dir = File(mediaRootDir(), ".parts")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun targetFileFor(
        serverId: String,
        mediaKey: String,
        remotePath: String,
        fileNameHint: String? = null,
    ): File {
        val serverDir = File(mediaRootDir(), sanitizeSegment(serverId))
        if (!serverDir.exists()) serverDir.mkdirs()
        val sourceName = fileNameHint?.takeIf { it.isNotBlank() } ?: remotePath.substringAfterLast('/')
        val ext = sourceName.substringAfterLast('.', missingDelimiterValue = "mkv")
            .lowercase()
            .filter { it.isLetterOrDigit() }
            .ifEmpty { "mkv" }
        val hash = Integer.toHexString(mediaKey.hashCode())
        val baseName = sourceName.substringBeforeLast('.')
        val safeBase = sanitizeSegment(baseName).take(64).ifEmpty { "media" }
        return File(serverDir, "${safeBase}_$hash.$ext")
    }

    fun partFileFor(taskId: String): File = File(partsDir(), "$taskId.part")

    fun availableBytes(): Long = runCatching {
        StatFs(mediaRootDir().absolutePath).availableBytes
    }.getOrDefault(Long.MAX_VALUE)

    fun totalUsedBytes(): Long {
        val root = mediaRootDir()
        return root.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    private fun sanitizeSegment(input: String): String =
        input.replace(Regex("""[^A-Za-z0-9._-]"""), "_").trim('_')
}
