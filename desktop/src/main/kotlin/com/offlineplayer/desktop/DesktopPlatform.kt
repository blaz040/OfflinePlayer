package com.offlineplayer.desktop

import java.awt.Desktop
import java.awt.Image
import java.awt.SystemTray
import java.awt.Toolkit
import java.awt.TrayIcon
import java.io.File
import java.net.URI
import java.nio.file.Files
import javax.swing.JFileChooser
import javax.swing.SwingUtilities
import javax.swing.UIManager

object DesktopPlatform {
    val isWindows: Boolean = System.getProperty("os.name").orEmpty().lowercase().contains("win")
    val isLinux: Boolean = System.getProperty("os.name").orEmpty().lowercase().contains("linux")
    val platformLabel: String = when {
        isWindows -> "Windows x64"
        isLinux -> "Linux x64"
        else -> System.getProperty("os.name").orEmpty()
    }

    fun configDir(): File {
        val home = System.getProperty("user.home").orEmpty()
        val dir = if (isWindows) {
            val appData = System.getenv("APPDATA")?.takeIf { it.isNotBlank() }
            if (appData != null) File(appData, "OfflinePlayer") else File(home, "AppData/Roaming/OfflinePlayer")
        } else {
            val xdg = System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() }
            if (xdg != null) File(xdg, "offlineplayer") else File(home, ".config/offlineplayer")
        }
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun defaultDownloadDir(): File {
        val home = System.getProperty("user.home").orEmpty()
        val dir = File(home, "Videos/OfflinePlayer")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun isOnAcPower(): Boolean = runCatching {
        if (isLinux) {
            val powerDir = File("/sys/class/power_supply")
            val entries = powerDir.listFiles() ?: return true
            val batteries = entries.filter {
                runCatching { File(it, "type").readText().trim().equals("Battery", ignoreCase = true) }
                    .getOrDefault(false)
            }
            if (batteries.isEmpty()) return true
            val mains = entries.filter {
                val type = runCatching { File(it, "type").readText().trim() }.getOrDefault("")
                type.equals("Mains", ignoreCase = true) || type.equals("USB", ignoreCase = true)
            }
            if (mains.any { runCatching { File(it, "online").readText().trim() == "1" }.getOrDefault(false) }) {
                return true
            }
            batteries.none {
                runCatching { File(it, "status").readText().trim().equals("Discharging", ignoreCase = true) }
                    .getOrDefault(false)
            }
        } else if (isWindows) {
            val process = ProcessBuilder(
                "powershell.exe",
                "-NoProfile",
                "-NonInteractive",
                "-Command",
                "(Get-CimInstance -ClassName Win32_Battery -ErrorAction SilentlyContinue | Measure-Object -Property BatteryStatus -Minimum).Minimum",
            ).redirectErrorStream(true).start()
            val out = process.inputStream.bufferedReader().readText().trim()
            process.waitFor()
            val status = out.toIntOrNull()
            status == null || status != 1 // 1 == discharging on battery
        } else {
            true
        }
    }.getOrDefault(true)

    fun chooseDirectory(initialDir: File?): File? {
        var result: File? = null
        val action = Runnable {
            runCatching { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()) }
            val chooser = JFileChooser(initialDir?.takeIf { it.exists() } ?: defaultDownloadDir()).apply {
                dialogTitle = "Select OfflinePlayer Download Folder"
                fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
                isAcceptAllFileFilterUsed = false
            }
            if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                result = chooser.selectedFile
            }
        }
        if (SwingUtilities.isEventDispatchThread()) {
            action.run()
        } else {
            runCatching { SwingUtilities.invokeAndWait(action) }
        }
        return result
    }

    fun openContainingFolder(target: File) {
        val folder = if (target.isDirectory) target else (target.parentFile ?: target)
        runCatching {
            when {
                isWindows && target.isFile -> ProcessBuilder("explorer.exe", "/select,${target.absolutePath}").start()
                isWindows -> ProcessBuilder("explorer.exe", folder.absolutePath).start()
                isLinux -> ProcessBuilder("xdg-open", folder.absolutePath).start()
                Desktop.isDesktopSupported() -> Desktop.getDesktop().open(folder)
                else -> Unit
            }
        }
    }

    fun openUrl(url: String) {
        val uri = runCatching { URI(url) }.getOrNull() ?: return
        runCatching {
            when {
                isLinux -> {
                    runCatching { ProcessBuilder("xdg-open", url).start() }
                        .onFailure {
                            if (Desktop.isDesktopSupported()) Desktop.getDesktop().browse(uri)
                        }
                }
                isWindows -> {
                    runCatching {
                        if (Desktop.isDesktopSupported()) Desktop.getDesktop().browse(uri)
                        else error("Desktop browse unsupported")
                    }.onFailure {
                        ProcessBuilder("cmd", "/c", "start", "", url).start()
                    }
                }
                Desktop.isDesktopSupported() -> Desktop.getDesktop().browse(uri)
                else -> Unit
            }
        }
    }

    fun currentAppInstallDir(): File? {
        val appPath = System.getProperty("jpackage.app-path")?.takeIf { it.isNotBlank() } ?: return null
        val exe = File(appPath)
        return if (isWindows) {
            exe.parentFile
        } else {
            val parent = exe.parentFile
            if (parent?.name == "bin") parent.parentFile else parent
        }
    }

    fun isDirectoryWritable(dir: File): Boolean {
        var current: File? = dir
        while (current != null && !current.exists()) {
            current = current.parentFile
        }
        val existing = current ?: return false
        return runCatching { Files.isWritable(existing.toPath()) }.getOrDefault(false)
    }

    fun sendNotification(title: String, body: String) {
        runCatching {
            when {
                isLinux -> {
                    ProcessBuilder("notify-send", "-a", "OfflinePlayer", title, body).start()
                }

                isWindows && SystemTray.isSupported() -> {
                    val tray = SystemTray.getSystemTray()
                    val image: Image = Toolkit.getDefaultToolkit().createImage(ByteArray(0))
                    val icon = TrayIcon(image, "OfflinePlayer").apply { isImageAutoSize = true }
                    tray.add(icon)
                    icon.displayMessage(title, body, TrayIcon.MessageType.INFO)
                    Thread {
                        Thread.sleep(6_000L)
                        runCatching { tray.remove(icon) }
                    }.apply { isDaemon = true }.start()
                }
            }
        }
    }

    fun findExecutable(name: String, extraCandidates: List<String> = emptyList()): File? {
        val pathEnv = System.getenv("PATH").orEmpty()
        val pathMatches = pathEnv.split(File.pathSeparator)
            .filter { it.isNotBlank() }
            .map { File(it, name) }
        return (pathMatches + extraCandidates.map { File(it) })
            .firstOrNull { it.isFile && (isWindows || it.canExecute()) }
    }
}
