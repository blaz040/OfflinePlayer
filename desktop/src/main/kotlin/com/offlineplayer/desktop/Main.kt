package com.offlineplayer.desktop

import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.offlineplayer.core.protocols.CryptoProviderSetup
import com.offlineplayer.desktop.ui.OfflinePlayerDesktopApp
import com.offlineplayer.desktop.ui.OfflinePlayerDesktopTheme
import java.awt.Image
import javax.imageio.ImageIO

fun main() {
    CryptoProviderSetup.ensureBouncyCastle()
    val store = DesktopStateStore()
    val engine = DesktopSyncEngine(store = store)
    val streamProxy = LocalRangeStreamProxy()
    val updater = DesktopUpdater(configDir = DesktopPlatform.configDir())

    application {
        val requestExit = {
            streamProxy.close()
            engine.close()
            exitApplication()
        }

        val iconPainter = runCatching {
            val stream = object {}.javaClass.getResourceAsStream("/offlineplayer.png")
            if (stream != null) {
                stream.use {
                    val img: Image = ImageIO.read(it)
                    val buffered = java.awt.image.BufferedImage(img.getWidth(null), img.getHeight(null), java.awt.image.BufferedImage.TYPE_INT_ARGB)
                    val g = buffered.createGraphics()
                    g.drawImage(img, 0, 0, null)
                    g.dispose()
                    BitmapPainter(buffered.toComposeImageBitmap())
                }
            } else {
                null
            }
        }.getOrNull()

        Window(
            onCloseRequest = requestExit,
            title = "OfflinePlayer",
            icon = iconPainter,
            state = rememberWindowState(width = 1120.dp, height = 740.dp),
        ) {
            OfflinePlayerDesktopTheme {
                OfflinePlayerDesktopApp(
                    engine = engine,
                    streamProxy = streamProxy,
                    updater = updater,
                    onRequestExit = requestExit,
                )
            }
        }
    }
}
