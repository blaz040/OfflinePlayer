package com.offlineplayer.desktop

import java.awt.Desktop
import java.io.File

object DesktopPlayerLauncher {

    fun playLocalFile(filePath: String, subtitlePaths: List<String> = emptyList()): String {
        val target = File(filePath)
        if (!target.exists()) return "File missing: $filePath"
        return launch(target.absolutePath, subtitlePaths.filter { File(it).exists() }, isUrl = false)
    }

    fun playStreamUrl(url: String): String =
        launch(url, emptyList(), isUrl = true)

    private fun launch(target: String, subtitles: List<String>, isUrl: Boolean): String {
        val mpvCandidates = if (DesktopPlatform.isWindows) {
            val localAppData = System.getenv("LOCALAPPDATA").orEmpty()
            val programFiles = System.getenv("ProgramFiles").orEmpty()
            listOf(
                "$localAppData\\Programs\\mpv\\mpv.exe",
                "$programFiles\\mpv\\mpv.exe",
                "$programFiles\\MPV Player\\mpv.exe",
            )
        } else {
            emptyList()
        }
        val vlcCandidates = if (DesktopPlatform.isWindows) {
            val programFiles = System.getenv("ProgramFiles").orEmpty()
            val pfX86 = System.getenv("ProgramFiles(x86)").orEmpty()
            listOf(
                "$programFiles\\VideoLAN\\VLC\\vlc.exe",
                "$pfX86\\VideoLAN\\VLC\\vlc.exe",
            )
        } else {
            emptyList()
        }

        val mpvName = if (DesktopPlatform.isWindows) "mpv.exe" else "mpv"
        DesktopPlatform.findExecutable(mpvName, mpvCandidates)?.let { mpv ->
            val args = mutableListOf(mpv.absolutePath, "--force-window=immediate")
            subtitles.forEach { args.add("--sub-file=$it") }
            args.add(target)
            return runCatching {
                ProcessBuilder(args).inheritIO().start()
                if (isUrl) "Streaming in mpv" else "Playing in mpv"
            }.getOrElse { "Failed to start mpv: ${it.message}" }
        }

        val vlcName = if (DesktopPlatform.isWindows) "vlc.exe" else "vlc"
        DesktopPlatform.findExecutable(vlcName, vlcCandidates)?.let { vlc ->
            val args = mutableListOf(vlc.absolutePath)
            subtitles.firstOrNull()?.let { args.add("--sub-file=$it") }
            args.add(target)
            return runCatching {
                ProcessBuilder(args).start()
                if (isUrl) "Streaming in VLC" else "Playing in VLC"
            }.getOrElse { "Failed to start VLC: ${it.message}" }
        }

        return runCatching {
            when {
                DesktopPlatform.isLinux -> ProcessBuilder("xdg-open", target).start()
                DesktopPlatform.isWindows -> ProcessBuilder("cmd.exe", "/c", "start", "", target).start()
                Desktop.isDesktopSupported() && !isUrl -> Desktop.getDesktop().open(File(target))
                else -> throw IllegalStateException("No media player found")
            }
            if (isUrl) "Opened stream in default player" else "Opened in default player"
        }.getOrElse {
            "Install mpv or VLC for best playback (error: ${it.message})"
        }
    }
}
