package com.offlineplayer.core.sync

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

object SafStorageHelper {

    fun saveFileToTree(
        context: Context,
        treeUriString: String,
        fileName: String,
        mimeType: String,
        sourceFile: File,
    ): String {
        val treeUri = Uri.parse(treeUriString)
        val tree = DocumentFile.fromTreeUri(context, treeUri)
            ?: throw IOException("Selected download folder is unavailable. Please pick it again.")
        if (!tree.canWrite()) {
            throw IOException("No write permission for selected download folder. Please pick it again.")
        }

        tree.findFile(fileName)?.delete()
        val created = tree.createFile(mimeType, fileName)
            ?: throw IOException("Could not create '$fileName' in selected download folder.")

        val outStream = context.contentResolver.openOutputStream(created.uri, "w")
            ?: run {
                created.delete()
                throw IOException("Could not open output stream for '$fileName'.")
            }

        try {
            FileInputStream(sourceFile).use { input ->
                outStream.use { output ->
                    val buffer = ByteArray(COPY_BUFFER_BYTES)
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            }
        } catch (ex: Throwable) {
            runCatching { created.delete() }
            throw ex
        }

        runCatching { sourceFile.delete() }
        return created.uri.toString()
    }

    fun deletePathOrUri(context: Context, pathOrUri: String) {
        if (pathOrUri.startsWith("content://")) {
            runCatching {
                DocumentFile.fromSingleUri(context, Uri.parse(pathOrUri))?.delete()
            }
        } else {
            runCatching { File(pathOrUri).delete() }
        }
    }

    fun resolveDisplayName(context: Context, pathOrUri: String): String? {
        if (pathOrUri.startsWith("content://")) {
            val fromDoc = runCatching {
                DocumentFile.fromSingleUri(context, Uri.parse(pathOrUri))?.name
            }.getOrNull()?.takeIf { it.isNotBlank() }
            if (fromDoc != null) return fromDoc
            val decoded = runCatching {
                URLDecoder.decode(pathOrUri, StandardCharsets.UTF_8.name())
            }.getOrDefault(pathOrUri)
            return decoded
                .substringAfterLast('/')
                .substringAfterLast(':')
                .trim()
                .takeIf { it.contains('.') }
        }
        return File(pathOrUri).name.takeIf { it.isNotBlank() }
    }

    fun friendlyFolderName(treeUriString: String?): String {
        if (treeUriString.isNullOrBlank()) return "App Private Folder (Default)"
        val rawTree = treeUriString.substringAfter("/tree/", missingDelimiterValue = treeUriString)
            .substringBefore("/document/")
        val decoded = runCatching {
            URLDecoder.decode(rawTree, StandardCharsets.UTF_8.name())
        }.getOrDefault(rawTree)
        val volume = decoded.substringBefore(':', missingDelimiterValue = "")
        val relPath = decoded.substringAfter(':', missingDelimiterValue = decoded).trim('/')
        return when {
            volume.equals("primary", ignoreCase = true) && relPath.isEmpty() -> "Internal Storage"
            volume.equals("primary", ignoreCase = true) -> "Internal Storage / $relPath"
            volume.isNotEmpty() && relPath.isEmpty() -> "External ($volume)"
            volume.isNotEmpty() -> "External ($volume) / $relPath"
            else -> decoded
        }
    }

    fun guessMimeType(fileName: String): String = when (fileName.substringAfterLast('.', "").lowercase()) {
        "mkv" -> "video/x-matroska"
        "mp4", "m4v" -> "video/mp4"
        "webm" -> "video/webm"
        "avi" -> "video/x-msvideo"
        "mov" -> "video/quicktime"
        "ts" -> "video/mp2t"
        "srt" -> "application/x-subrip"
        "vtt" -> "text/vtt"
        "ass", "ssa" -> "text/x-ssa"
        else -> "application/octet-stream"
    }

    private const val COPY_BUFFER_BYTES = 128 * 1024
}
