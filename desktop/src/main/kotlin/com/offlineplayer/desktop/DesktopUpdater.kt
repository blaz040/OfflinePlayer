package com.offlineplayer.desktop

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions
import java.util.Properties
import java.util.concurrent.TimeUnit

object DesktopAppInfo {
    val version: String by lazy {
        runCatching {
            DesktopAppInfo::class.java.getResourceAsStream("/offlineplayer-version.properties")?.use { stream ->
                Properties().apply { load(stream) }
                    .getProperty("version")
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
            }
        }.getOrNull() ?: "0.3.4"
    }
}

enum class DesktopTargetOs {
    LINUX,
    WINDOWS,
    ;

    companion object {
        fun current(): DesktopTargetOs = if (DesktopPlatform.isWindows) WINDOWS else LINUX
    }
}

data class DesktopReleaseUpdateInfo(
    val versionName: String,
    val tagName: String,
    val assetName: String,
    val assetUrl: String,
    val assetSizeBytes: Long,
    val releaseNotes: String,
    val releasePageUrl: String,
)

sealed interface DesktopUpdateState {
    data object Idle : DesktopUpdateState
    data object Checking : DesktopUpdateState
    data class UpToDate(val checkedAtMs: Long) : DesktopUpdateState
    data class UpdateAvailable(val info: DesktopReleaseUpdateInfo) : DesktopUpdateState
    data class Downloading(
        val info: DesktopReleaseUpdateInfo,
        val progress: Float,
        val downloadedBytes: Long,
        val totalBytes: Long,
    ) : DesktopUpdateState
    data class Extracting(val info: DesktopReleaseUpdateInfo) : DesktopUpdateState
    data class ReadyToInstall(
        val info: DesktopReleaseUpdateInfo,
        val artifactFile: File,
        val stagedAppDir: File? = null,
        val canSelfApply: Boolean,
        val detailMessage: String,
    ) : DesktopUpdateState
    data class Applying(val info: DesktopReleaseUpdateInfo) : DesktopUpdateState
    data class Error(val message: String) : DesktopUpdateState
}

object DesktopVersionComparator {
    fun isNewer(remoteVersion: String, currentVersion: String): Boolean {
        val remote = parseSemver(remoteVersion)
        val current = parseSemver(currentVersion)
        val maxLen = maxOf(remote.size, current.size)
        for (i in 0 until maxLen) {
            val r = remote.getOrElse(i) { 0 }
            val c = current.getOrElse(i) { 0 }
            if (r != c) return r > c
        }
        return false
    }

    private fun parseSemver(raw: String): List<Int> =
        raw.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('-')
            .substringBefore('+')
            .split('.')
            .map { part -> part.filter { it.isDigit() }.toIntOrNull() ?: 0 }
}

object DesktopReleaseParser {
    private val json = Json { ignoreUnknownKeys = true }
    private val versionRegex = Regex("""v?(\d+\.\d+\.\d+)""")

    @Serializable
    private data class ReleaseDto(
        @SerialName("tag_name") val tagName: String = "",
        val name: String? = null,
        val draft: Boolean = false,
        val body: String? = null,
        @SerialName("html_url") val htmlUrl: String = "",
        val assets: List<AssetDto> = emptyList(),
    )

    @Serializable
    private data class AssetDto(
        val name: String = "",
        val size: Long = -1L,
        @SerialName("browser_download_url") val browserDownloadUrl: String = "",
    )

    fun parseRelease(
        releaseJson: String,
        targetOs: DesktopTargetOs,
        preferDebOnLinux: Boolean = false,
    ): DesktopReleaseUpdateInfo? = runCatching {
        val dto = json.decodeFromString<ReleaseDto>(releaseJson)
        toUpdateInfo(dto, targetOs, preferDebOnLinux)
    }.getOrNull()

    fun parseReleaseList(
        releasesJson: String,
        targetOs: DesktopTargetOs,
        preferDebOnLinux: Boolean = false,
    ): DesktopReleaseUpdateInfo? = runCatching {
        val list = json.decodeFromString<List<ReleaseDto>>(releasesJson)
        val candidates = list.mapNotNull { dto -> toUpdateInfo(dto, targetOs, preferDebOnLinux) }
        if (candidates.isEmpty()) return@runCatching null
        candidates.reduce { best, next ->
            if (DesktopVersionComparator.isNewer(next.versionName, best.versionName)) next else best
        }
    }.getOrNull()

    private fun toUpdateInfo(
        dto: ReleaseDto,
        targetOs: DesktopTargetOs,
        preferDebOnLinux: Boolean,
    ): DesktopReleaseUpdateInfo? {
        if (dto.draft) return null
        val asset = selectAsset(dto.assets, targetOs, preferDebOnLinux) ?: return null
        if (asset.browserDownloadUrl.isBlank()) return null
        val pageUrl = dto.htmlUrl.takeIf { it.isNotBlank() }
            ?: "https://github.com/blaz040/OfflinePlayer/releases/tag/${dto.tagName}"
        return DesktopReleaseUpdateInfo(
            versionName = extractVersion(dto),
            tagName = dto.tagName,
            assetName = asset.name,
            assetUrl = asset.browserDownloadUrl,
            assetSizeBytes = asset.size,
            releaseNotes = dto.body.orEmpty().trim(),
            releasePageUrl = pageUrl,
        )
    }

    private fun selectAsset(
        assets: List<AssetDto>,
        targetOs: DesktopTargetOs,
        preferDebOnLinux: Boolean,
    ): AssetDto? = when (targetOs) {
        DesktopTargetOs.LINUX -> {
            val tarGz = assets.firstOrNull { it.name.endsWith("linux-x64.tar.gz", ignoreCase = true) }
            val deb = assets.firstOrNull { it.name.endsWith(".deb", ignoreCase = true) }
            if (preferDebOnLinux) deb ?: tarGz else tarGz ?: deb
        }
        DesktopTargetOs.WINDOWS -> {
            val msi = assets.firstOrNull { it.name.endsWith(".msi", ignoreCase = true) }
            val zip = assets.firstOrNull {
                it.name.contains("windows-x64", ignoreCase = true) && it.name.endsWith(".zip", ignoreCase = true)
            }
            msi ?: zip
        }
    }

    private fun extractVersion(release: ReleaseDto): String {
        val tag = release.tagName.trim()
        val stripped = tag.removePrefix("v").removePrefix("V")
        if (stripped.firstOrNull()?.isDigit() == true) return stripped
        release.name?.let { name ->
            versionRegex.find(name)?.groupValues?.getOrNull(1)?.let { return it }
        }
        for (asset in release.assets) {
            versionRegex.find(asset.name)?.groupValues?.getOrNull(1)?.let { return it }
        }
        return tag
    }
}

class DesktopUpdater(
    private val configDir: File = DesktopPlatform.configDir(),
    private val updatesDir: File = File(System.getProperty("java.io.tmpdir"), "offlineplayer-updates"),
    val currentVersion: String = DesktopAppInfo.version,
    private val targetOs: DesktopTargetOs = DesktopTargetOs.current(),
    private val latestReleaseUrl: String = DEFAULT_LATEST_RELEASE_URL,
    private val releasesListUrl: String = DEFAULT_RELEASES_LIST_URL,
    private val client: OkHttpClient = defaultClient(),
) {
    private val _state = MutableStateFlow<DesktopUpdateState>(DesktopUpdateState.Idle)
    val state: StateFlow<DesktopUpdateState> = _state

    private val lastCheckFile = File(configDir, "last-update-check.txt")

    suspend fun checkIfDue(autoDownload: Boolean) {
        val lastCheck = readLastCheckMs()
        if (System.currentTimeMillis() - lastCheck < CHECK_INTERVAL_MS) return
        checkForUpdate(autoDownload = autoDownload)
    }

    suspend fun checkForUpdate(autoDownload: Boolean = false) = withContext(Dispatchers.IO) {
        _state.value = DesktopUpdateState.Checking
        try {
            val preferDebOnLinux = targetOs == DesktopTargetOs.LINUX &&
                DesktopPlatform.currentAppInstallDir()?.let { !DesktopPlatform.isDirectoryWritable(it) } == true

            var reachedGitHub = false
            var lastError: String? = null
            var candidate: DesktopReleaseUpdateInfo? = null

            runCatching { fetchText(latestReleaseUrl) }
                .onSuccess { body ->
                    reachedGitHub = true
                    candidate = DesktopReleaseParser.parseRelease(body, targetOs, preferDebOnLinux)
                }
                .onFailure { ex ->
                    lastError = ex.message
                }

            if (candidate == null) {
                runCatching { fetchText(releasesListUrl) }
                    .onSuccess { body ->
                        reachedGitHub = true
                        candidate = DesktopReleaseParser.parseReleaseList(body, targetOs, preferDebOnLinux)
                    }
                    .onFailure { ex ->
                        lastError = ex.message
                    }
            }

            if (reachedGitHub) {
                writeLastCheckMs(System.currentTimeMillis())
            }

            val resolved = candidate
            if (resolved == null) {
                _state.value = DesktopUpdateState.Error(
                    lastError ?: "No desktop release package found on GitHub yet",
                )
                return@withContext
            }

            if (DesktopVersionComparator.isNewer(resolved.versionName, currentVersion)) {
                _state.value = DesktopUpdateState.UpdateAvailable(resolved)
                if (autoDownload) {
                    downloadUpdate(resolved)
                }
            } else {
                _state.value = DesktopUpdateState.UpToDate(System.currentTimeMillis())
            }
        } catch (ex: Throwable) {
            _state.value = DesktopUpdateState.Error(ex.message ?: "Update check failed")
        }
    }

    suspend fun downloadUpdate(info: DesktopReleaseUpdateInfo) = withContext(Dispatchers.IO) {
        try {
            updatesDir.mkdirs()
            val partName = "${info.assetName}.part"
            updatesDir.listFiles()?.forEach { old ->
                if (old.name != info.assetName && old.name != partName) {
                    old.deleteRecursively()
                }
            }

            val partFile = File(updatesDir, partName)
            val artifactFile = File(updatesDir, info.assetName)

            val request = Request.Builder()
                .url(info.assetUrl)
                .header("User-Agent", "OfflinePlayer-Desktop/$currentVersion")
                .get()
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("Download failed (${response.code})")
                }
                val body = response.body ?: throw IOException("Empty download response")
                val total = if (body.contentLength() > 0L) body.contentLength() else info.assetSizeBytes
                var downloaded = 0L
                var lastEmit = 0L
                _state.value = DesktopUpdateState.Downloading(info, 0f, 0L, total)

                body.byteStream().use { input ->
                    FileOutputStream(partFile, false).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastEmit >= 200L) {
                                val progress = if (total > 0L) {
                                    (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                                } else {
                                    0f
                                }
                                _state.value = DesktopUpdateState.Downloading(info, progress, downloaded, total)
                                lastEmit = now
                            }
                        }
                        output.flush()
                    }
                }

                if (total > 0L && downloaded < total) {
                    throw IOException("Incomplete download: got $downloaded of $total bytes")
                }
            }

            moveReplacing(partFile, artifactFile)

            when {
                targetOs == DesktopTargetOs.LINUX && artifactFile.name.endsWith(".tar.gz", ignoreCase = true) -> {
                    val detected = DesktopPlatform.currentAppInstallDir()
                    val defaultUserDir = File(System.getProperty("user.home"), ".local/opt/OfflinePlayer")
                    if (detected != null && !DesktopPlatform.isDirectoryWritable(detected)) {
                        _state.value = DesktopUpdateState.ReadyToInstall(
                            info = info,
                            artifactFile = artifactFile,
                            stagedAppDir = null,
                            canSelfApply = false,
                            detailMessage = "System-wide install detected at ${detected.absolutePath}. Open the download folder or update via your package manager.",
                        )
                    } else {
                        val targetInstallDir = detected ?: defaultUserDir
                        _state.value = DesktopUpdateState.Extracting(info)
                        val stagingRoot = File(updatesDir, "staged-${info.versionName}")
                        if (stagingRoot.exists()) stagingRoot.deleteRecursively()
                        stagingRoot.mkdirs()

                        val tarProc = ProcessBuilder("tar", "-xzf", artifactFile.absolutePath, "-C", stagingRoot.absolutePath)
                            .redirectErrorStream(true)
                            .start()
                        val tarOutput = tarProc.inputStream.bufferedReader().readText().trim()
                        val exitCode = tarProc.waitFor()
                        if (exitCode != 0) {
                            throw IOException("Failed to extract archive (tar exit $exitCode): $tarOutput")
                        }

                        val stagedAppDir = File(stagingRoot, "OfflinePlayer")
                        val stagedExe = File(stagedAppDir, "bin/OfflinePlayer")
                        if (!stagedExe.isFile || !stagedExe.canExecute()) {
                            throw IOException("Archive did not contain executable OfflinePlayer/bin/OfflinePlayer")
                        }

                        _state.value = DesktopUpdateState.ReadyToInstall(
                            info = info,
                            artifactFile = artifactFile,
                            stagedAppDir = stagedAppDir,
                            canSelfApply = true,
                            detailMessage = "v${info.versionName} extracted and ready to apply to ${targetInstallDir.absolutePath}.",
                        )
                    }
                }

                targetOs == DesktopTargetOs.LINUX && artifactFile.name.endsWith(".deb", ignoreCase = true) -> {
                    _state.value = DesktopUpdateState.ReadyToInstall(
                        info = info,
                        artifactFile = artifactFile,
                        stagedAppDir = null,
                        canSelfApply = false,
                        detailMessage = "Downloaded ${info.assetName}. Install with: sudo apt install ./${info.assetName}",
                    )
                }

                targetOs == DesktopTargetOs.WINDOWS && artifactFile.name.endsWith(".msi", ignoreCase = true) -> {
                    _state.value = DesktopUpdateState.ReadyToInstall(
                        info = info,
                        artifactFile = artifactFile,
                        stagedAppDir = null,
                        canSelfApply = true,
                        detailMessage = "Downloaded Windows installer ${info.assetName}. Click Install Update to launch the installer.",
                    )
                }

                targetOs == DesktopTargetOs.WINDOWS && artifactFile.name.endsWith(".zip", ignoreCase = true) -> {
                    _state.value = DesktopUpdateState.ReadyToInstall(
                        info = info,
                        artifactFile = artifactFile,
                        stagedAppDir = null,
                        canSelfApply = false,
                        detailMessage = "Downloaded portable archive ${info.assetName}. Open the folder to extract it.",
                    )
                }

                else -> {
                    _state.value = DesktopUpdateState.ReadyToInstall(
                        info = info,
                        artifactFile = artifactFile,
                        stagedAppDir = null,
                        canSelfApply = false,
                        detailMessage = "Downloaded ${info.assetName}. Open the download folder to install it.",
                    )
                }
            }
        } catch (ex: Throwable) {
            _state.value = DesktopUpdateState.Error(ex.message ?: "Failed to download update")
        }
    }

    fun applyUpdate(ready: DesktopUpdateState.ReadyToInstall, onRequestExit: () -> Unit) {
        if (!ready.canSelfApply) {
            DesktopPlatform.openContainingFolder(ready.artifactFile)
            return
        }

        _state.value = DesktopUpdateState.Applying(ready.info)
        try {
            when {
                targetOs == DesktopTargetOs.LINUX && ready.stagedAppDir != null -> {
                    val home = System.getProperty("user.home").orEmpty()
                    val defaultUserDir = File(home, ".local/opt/OfflinePlayer")
                    val installDir = DesktopPlatform.currentAppInstallDir()
                        ?.takeIf { DesktopPlatform.isDirectoryWritable(it) }
                        ?: defaultUserDir
                    val binLink = File(home, ".local/bin/offlineplayer")
                    val updateBinLink = runCatching {
                        installDir.canonicalFile == defaultUserDir.canonicalFile ||
                            (Files.isSymbolicLink(binLink.toPath()) &&
                                binLink.canonicalPath.startsWith(installDir.canonicalPath))
                    }.getOrDefault(false)

                    val stagedDir = ready.stagedAppDir
                    val stagingRoot = stagedDir.parentFile ?: updatesDir
                    val oldPid = ProcessHandle.current().pid()

                    val scriptFile = File(updatesDir, "apply-update.sh")
                    val script = buildString {
                        appendLine("#!/bin/sh")
                        appendLine("OLD_PID=${shQuote(oldPid.toString())}")
                        appendLine("STAGED_DIR=${shQuote(stagedDir.absolutePath)}")
                        appendLine("STAGING_ROOT=${shQuote(stagingRoot.absolutePath)}")
                        appendLine("INSTALL_DIR=${shQuote(installDir.absolutePath)}")
                        appendLine("BIN_LINK=${shQuote(binLink.absolutePath)}")
                        appendLine("UPDATE_BIN_LINK=${if (updateBinLink) "1" else "0"}")
                        appendLine()
                        appendLine("i=0")
                        appendLine("while [ \"\$i\" -lt 50 ] && kill -0 \"\$OLD_PID\" 2>/dev/null; do")
                        appendLine("  sleep 0.2")
                        appendLine("  i=\$((i + 1))")
                        appendLine("done")
                        appendLine()
                        appendLine("mkdir -p \"\$(dirname \"\$INSTALL_DIR\")\"")
                        appendLine("rm -rf \"\${INSTALL_DIR}.new\"")
                        appendLine("cp -a \"\$STAGED_DIR\" \"\${INSTALL_DIR}.new\" || exit 1")
                        appendLine("rm -rf \"\${INSTALL_DIR}.old\"")
                        appendLine("if [ -e \"\$INSTALL_DIR\" ]; then")
                        appendLine("  mv \"\$INSTALL_DIR\" \"\${INSTALL_DIR}.old\" || { rm -rf \"\${INSTALL_DIR}.new\"; exit 1; }")
                        appendLine("fi")
                        appendLine("if ! mv \"\${INSTALL_DIR}.new\" \"\$INSTALL_DIR\"; then")
                        appendLine("  if [ -e \"\${INSTALL_DIR}.old\" ]; then")
                        appendLine("    mv \"\${INSTALL_DIR}.old\" \"\$INSTALL_DIR\"")
                        appendLine("  fi")
                        appendLine("  exit 1")
                        appendLine("fi")
                        appendLine("rm -rf \"\${INSTALL_DIR}.old\"")
                        appendLine("if [ \"\$UPDATE_BIN_LINK\" = \"1\" ]; then")
                        appendLine("  mkdir -p \"\$(dirname \"\$BIN_LINK\")\"")
                        appendLine("  ln -sf \"\$INSTALL_DIR/bin/OfflinePlayer\" \"\$BIN_LINK\"")
                        appendLine("fi")
                        appendLine("nohup \"\$INSTALL_DIR/bin/OfflinePlayer\" >/dev/null 2>&1 </dev/null &")
                        appendLine("rm -rf \"\$STAGING_ROOT\"")
                    }

                    updatesDir.mkdirs()
                    scriptFile.writeText(script)
                    runCatching {
                        Files.setPosixFilePermissions(scriptFile.toPath(), PosixFilePermissions.fromString("rwx------"))
                    }.onFailure {
                        scriptFile.setExecutable(true, true)
                    }

                    ProcessBuilder("/bin/sh", scriptFile.absolutePath)
                        .redirectInput(ProcessBuilder.Redirect.from(File("/dev/null")))
                        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                        .redirectError(ProcessBuilder.Redirect.DISCARD)
                        .start()

                    onRequestExit()
                }

                targetOs == DesktopTargetOs.WINDOWS && ready.artifactFile.name.endsWith(".msi", ignoreCase = true) -> {
                    ProcessBuilder("msiexec", "/i", ready.artifactFile.absolutePath).start()
                    onRequestExit()
                }

                else -> {
                    DesktopPlatform.openContainingFolder(ready.artifactFile)
                    _state.value = ready
                }
            }
        } catch (ex: Throwable) {
            _state.value = DesktopUpdateState.Error("Could not apply update: ${ex.message}")
        }
    }

    private fun fetchText(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "OfflinePlayer-Desktop/$currentVersion")
            .get()
            .build()
        client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("GitHub API returned ${resp.code}")
            return resp.body?.string().orEmpty()
        }
    }

    private fun readLastCheckMs(): Long {
        if (!lastCheckFile.exists()) return 0L
        return runCatching { lastCheckFile.readText().trim().toLong() }.getOrDefault(0L)
    }

    private fun writeLastCheckMs(epochMs: Long) {
        runCatching {
            configDir.mkdirs()
            lastCheckFile.writeText(epochMs.toString())
        }
    }

    private fun moveReplacing(source: File, target: File) {
        runCatching {
            Files.move(source.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        }.onFailure {
            Files.move(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun shQuote(value: String): String = "'" + value.replace("'", "'\"'\"'") + "'"

    companion object {
        const val DEFAULT_LATEST_RELEASE_URL = "https://api.github.com/repos/blaz040/OfflinePlayer/releases/latest"
        const val DEFAULT_RELEASES_LIST_URL = "https://api.github.com/repos/blaz040/OfflinePlayer/releases?per_page=10"
        private const val CHECK_INTERVAL_MS = 12L * 60L * 60L * 1000L

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }
}
