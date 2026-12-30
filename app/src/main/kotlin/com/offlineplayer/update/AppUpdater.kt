package com.offlineplayer.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.offlineplayer.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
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
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

data class ReleaseUpdateInfo(
    val versionName: String,
    val versionCode: Int,
    val apkUrl: String,
    val apkFileName: String,
    val apkSizeBytes: Long,
    val releaseNotes: String,
    val tagName: String,
)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class UpToDate(val checkedAtMs: Long) : UpdateState
    data class UpdateAvailable(val info: ReleaseUpdateInfo) : UpdateState
    data class Downloading(
        val info: ReleaseUpdateInfo,
        val progress: Float,
        val downloadedBytes: Long,
        val totalBytes: Long,
    ) : UpdateState
    data class ReadyToInstall(val info: ReleaseUpdateInfo, val apkFile: File) : UpdateState
    data class InstallPermissionNeeded(val info: ReleaseUpdateInfo, val apkFile: File) : UpdateState
    data class Error(val message: String) : UpdateState
}

object ReleaseVersionComparator {
    fun isNewer(
        remoteVersionName: String,
        remoteVersionCode: Int,
        currentVersionName: String,
        currentVersionCode: Int,
    ): Boolean {
        if (remoteVersionCode > 0 && currentVersionCode > 0 && remoteVersionCode != currentVersionCode) {
            return remoteVersionCode > currentVersionCode
        }
        val remote = parseSemver(remoteVersionName)
        val current = parseSemver(currentVersionName)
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

object GitHubReleaseParser {
    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    private data class GitHubReleaseDto(
        @SerialName("tag_name") val tagName: String = "",
        val body: String? = null,
        val assets: List<GitHubAssetDto> = emptyList(),
    )

    @Serializable
    private data class GitHubAssetDto(
        val name: String = "",
        val size: Long = -1L,
        @SerialName("browser_download_url") val browserDownloadUrl: String = "",
    )

    @Serializable
    data class UpdateManifestDto(
        val versionName: String = "",
        val versionCode: Int = 0,
        val apkFileName: String = "",
        val downloadUrl: String = "",
        val builtAt: String = "",
    )

    fun manifestAssetUrl(releaseJson: String): String? = runCatching {
        val dto = json.decodeFromString<GitHubReleaseDto>(releaseJson)
        dto.assets.firstOrNull { it.name == "update-manifest.json" }?.browserDownloadUrl
    }.getOrNull()

    fun parseRelease(releaseJson: String, manifestJson: String? = null): ReleaseUpdateInfo? = runCatching {
        val dto = json.decodeFromString<GitHubReleaseDto>(releaseJson)
        val manifest = manifestJson?.let { runCatching { json.decodeFromString<UpdateManifestDto>(it) }.getOrNull() }
        val apkAsset = dto.assets.firstOrNull { it.name.endsWith(".apk", ignoreCase = true) }
        val apkUrl = manifest?.downloadUrl?.takeIf { it.isNotBlank() } ?: apkAsset?.browserDownloadUrl ?: return@runCatching null
        val apkName = manifest?.apkFileName?.takeIf { it.isNotBlank() } ?: apkAsset?.name ?: "OfflinePlayer-update.apk"
        val versionName = manifest?.versionName?.takeIf { it.isNotBlank() }
            ?: dto.tagName.removePrefix("v").removePrefix("V")
        val versionCode = manifest?.versionCode ?: 0
        ReleaseUpdateInfo(
            versionName = versionName,
            versionCode = versionCode,
            apkUrl = apkUrl,
            apkFileName = apkName,
            apkSizeBytes = apkAsset?.size ?: -1L,
            releaseNotes = dto.body.orEmpty().trim(),
            tagName = dto.tagName,
        )
    }.getOrNull()
}

@Singleton
class AppUpdater @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val prefs = context.getSharedPreferences("offlineplayer_updater", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state

    val currentVersionName: String = BuildConfig.VERSION_NAME
    val currentVersionCode: Int = BuildConfig.VERSION_CODE

    suspend fun checkIfDue(autoDownload: Boolean) {
        val lastCheck = prefs.getLong(KEY_LAST_CHECK_MS, 0L)
        if (System.currentTimeMillis() - lastCheck < CHECK_INTERVAL_MS) return
        checkForUpdate(autoDownload = autoDownload)
    }

    suspend fun checkForUpdate(autoDownload: Boolean = false) = withContext(Dispatchers.IO) {
        _state.value = UpdateState.Checking
        try {
            val candidates = mutableListOf<ReleaseUpdateInfo>()
            var lastError: String? = null

            for (url in RELEASE_ENDPOINTS) {
                runCatching {
                    val body = fetchText(url)
                    val manifestUrl = GitHubReleaseParser.manifestAssetUrl(body)
                    val manifestJson = manifestUrl?.let { runCatching { fetchText(it) }.getOrNull() }
                    GitHubReleaseParser.parseRelease(body, manifestJson)
                }.onSuccess { info ->
                    if (info != null) candidates.add(info)
                }.onFailure { ex ->
                    lastError = ex.message
                }
            }

            prefs.edit().putLong(KEY_LAST_CHECK_MS, System.currentTimeMillis()).apply()

            if (candidates.isEmpty()) {
                _state.value = UpdateState.Error(lastError ?: "Could not reach GitHub releases")
                return@withContext
            }

            val best = candidates.reduce { acc, next ->
                if (ReleaseVersionComparator.isNewer(next.versionName, next.versionCode, acc.versionName, acc.versionCode)) {
                    next
                } else {
                    acc
                }
            }

            if (ReleaseVersionComparator.isNewer(best.versionName, best.versionCode, currentVersionName, currentVersionCode)) {
                _state.value = UpdateState.UpdateAvailable(best)
                if (autoDownload) {
                    downloadAndInstall(best)
                }
            } else {
                _state.value = UpdateState.UpToDate(System.currentTimeMillis())
            }
        } catch (ex: Throwable) {
            _state.value = UpdateState.Error(ex.message ?: "Update check failed")
        }
    }

    suspend fun downloadAndInstall(info: ReleaseUpdateInfo) = withContext(Dispatchers.IO) {
        try {
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            // Clean previous cached APKs to save phone storage.
            updatesDir.listFiles()?.forEach { old -> if (old.name != info.apkFileName) old.delete() }

            val partFile = File(updatesDir, "${info.apkFileName}.part")
            val apkFile = File(updatesDir, info.apkFileName)

            val request = Request.Builder()
                .url(info.apkUrl)
                .header("User-Agent", "OfflinePlayer/$currentVersionName")
                .get()
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("APK download failed (${response.code})")
                }
                val body = response.body ?: throw IOException("Empty APK response")
                val total = if (body.contentLength() > 0L) body.contentLength() else info.apkSizeBytes
                var downloaded = 0L
                var lastEmit = 0L
                _state.value = UpdateState.Downloading(info, 0f, 0L, total)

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
                                val progress = if (total > 0L) (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                                _state.value = UpdateState.Downloading(info, progress, downloaded, total)
                                lastEmit = now
                            }
                        }
                        output.flush()
                    }
                }
            }

            if (apkFile.exists()) apkFile.delete()
            if (!partFile.renameTo(apkFile)) {
                partFile.copyTo(apkFile, overwrite = true)
                partFile.delete()
            }

            withContext(Dispatchers.Main) {
                triggerInstall(info, apkFile)
            }
        } catch (ex: Throwable) {
            _state.value = UpdateState.Error(ex.message ?: "Failed to download update")
        }
    }

    fun triggerInstall(info: ReleaseUpdateInfo, apkFile: File) {
        if (!apkFile.exists()) {
            _state.value = UpdateState.Error("Downloaded APK is missing. Please retry.")
            return
        }
        val canInstall = Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()
        if (!canInstall) {
            _state.value = UpdateState.InstallPermissionNeeded(info, apkFile)
            runCatching {
                val permIntent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}"),
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(permIntent)
            }
            return
        }

        _state.value = UpdateState.ReadyToInstall(info, apkFile)
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
        }.onFailure { ex ->
            _state.value = UpdateState.Error("Could not launch installer: ${ex.message}")
        }
    }

    private fun fetchText(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "OfflinePlayer/$currentVersionName")
            .get()
            .build()
        client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("GitHub API returned ${resp.code}")
            return resp.body?.string().orEmpty()
        }
    }

    companion object {
        private const val KEY_LAST_CHECK_MS = "last_update_check_ms"
        private const val CHECK_INTERVAL_MS = 12L * 60L * 60L * 1000L
        private val RELEASE_ENDPOINTS = listOf(
            "https://api.github.com/repos/blaz040/OfflinePlayer/releases/latest",
            "https://api.github.com/repos/blaz040/OfflinePlayer/releases/tags/ci-latest",
        )
    }
}
