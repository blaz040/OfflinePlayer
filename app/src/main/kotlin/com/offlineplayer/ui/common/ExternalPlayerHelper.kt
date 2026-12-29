package com.offlineplayer.ui.common

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import com.offlineplayer.core.sync.SafStorageHelper
import java.io.File

fun openInExternalPlayer(context: Context, localFilePath: String) {
    runCatching {
        val uri: Uri = if (localFilePath.startsWith("content://")) {
            Uri.parse(localFilePath)
        } else {
            val file = File(localFilePath)
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }
        val mime = SafStorageHelper.guessMimeType(Uri.decode(localFilePath).substringAfterLast('/'))
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime.takeIf { it.startsWith("video/") } ?: "video/*")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(viewIntent, "Watch with..."))
    }.onFailure { ex ->
        Toast.makeText(context, "Could not open external player: ${ex.message}", Toast.LENGTH_SHORT).show()
    }
}
