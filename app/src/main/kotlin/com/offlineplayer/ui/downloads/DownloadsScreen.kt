package com.offlineplayer.ui.downloads

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.offlineplayer.core.model.DownloadStatus
import com.offlineplayer.core.model.DownloadTask
import com.offlineplayer.core.model.SyncPolicy
import com.offlineplayer.core.sync.SafStorageHelper
import com.offlineplayer.ui.common.formatBytes
import com.offlineplayer.update.ReleaseUpdateInfo
import com.offlineplayer.update.UpdateState
import java.io.File

@Composable
fun DownloadsScreen(
    onPlayMedia: (String) -> Unit,
    viewModel: DownloadsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val tasks by viewModel.tasks.collectAsState()
    val policy by viewModel.policy.collectAsState()
    val updateState by viewModel.updateState.collectAsState()

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { context.contentResolver.takePersistableUriPermission(uri, flags) }
            viewModel.updatePolicy(policy.copy(downloadTreeUri = uri.toString()))
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Text("Sync & Schedule", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(8.dp))
            BatteryPolicyCard(
                policy = policy,
                onChange = viewModel::updatePolicy,
                onPickFolder = { folderPicker.launch(null) },
                onResetFolder = { viewModel.updatePolicy(policy.copy(downloadTreeUri = null)) },
                onSyncNow = viewModel::syncNow,
                onCleanupWatched = viewModel::cleanupWatched,
            )
            Spacer(Modifier.height(10.dp))
            AppUpdateCard(
                versionName = viewModel.currentVersionName,
                versionCode = viewModel.currentVersionCode,
                policy = policy,
                updateState = updateState,
                onChangePolicy = viewModel::updatePolicy,
                onCheck = viewModel::checkForUpdates,
                onDownload = viewModel::downloadUpdate,
                onInstall = viewModel::retryInstall,
            )
            Spacer(Modifier.height(8.dp))
            Text("Download Queue (${tasks.size})", style = MaterialTheme.typography.titleMedium)
        }

        if (tasks.isEmpty()) {
            item {
                Text(
                    "Queue is empty. Browse a server to download movies, episodes, or whole seasons.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            items(tasks, key = { it.id }) { task ->
                DownloadTaskCard(
                    task = task,
                    onWatch = { onPlayMedia(task.mediaKey) },
                    onPause = { viewModel.pause(task.id) },
                    onResume = { viewModel.resume(task.id) },
                    onCancel = { viewModel.cancel(task.id) },
                )
            }
        }
    }
}

@Composable
private fun BatteryPolicyCard(
    policy: SyncPolicy,
    onChange: (SyncPolicy) -> Unit,
    onPickFolder: () -> Unit,
    onResetFolder: () -> Unit,
    onSyncNow: () -> Unit,
    onCleanupWatched: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Download Folder", style = MaterialTheme.typography.titleMedium)
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.FolderOpen, contentDescription = null)
                Text(
                    SafStorageHelper.friendlyFolderName(policy.downloadTreeUri),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onPickFolder) { Text("Choose Folder") }
                if (!policy.downloadTreeUri.isNullOrBlank()) {
                    TextButton(onClick = onResetFolder) { Text("Reset") }
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))

            Text("Battery-First Scheduler", style = MaterialTheme.typography.titleMedium)
            ToggleRow("Enable scheduled sync", policy.enabled) { onChange(policy.copy(enabled = it)) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(6L, 12L, 24L).forEach { hrs ->
                    FilterChip(
                        selected = policy.intervalHours == hrs,
                        onClick = { onChange(policy.copy(intervalHours = hrs)) },
                        label = { Text("Every ${hrs}h") },
                    )
                }
            }
            ToggleRow("Wi-Fi only (unmetered)", policy.wifiOnly) { onChange(policy.copy(wifiOnly = it)) }
            ToggleRow("Charging only", policy.chargingOnly) { onChange(policy.copy(chargingOnly = it)) }
            ToggleRow("Device idle only (overnight)", policy.deviceIdleOnly) { onChange(policy.copy(deviceIdleOnly = it)) }
            ToggleRow("Auto-delete watched", policy.autoDeleteWatched) { onChange(policy.copy(autoDeleteWatched = it)) }
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onSyncNow) { Text("Sync Now") }
                OutlinedButton(onClick = onCleanupWatched) { Text("Clean Watched") }
            }
        }
    }
}

@Composable
private fun AppUpdateCard(
    versionName: String,
    versionCode: Int,
    policy: SyncPolicy,
    updateState: UpdateState,
    onChangePolicy: (SyncPolicy) -> Unit,
    onCheck: () -> Unit,
    onDownload: (ReleaseUpdateInfo) -> Unit,
    onInstall: (ReleaseUpdateInfo, File) -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("App Version & Updates", style = MaterialTheme.typography.titleMedium)
            Text(
                "Installed: OfflinePlayer v$versionName (build $versionCode)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            when (updateState) {
                UpdateState.Idle -> Unit
                UpdateState.Checking -> Text("Checking GitHub releases...", style = MaterialTheme.typography.bodySmall)
                is UpdateState.UpToDate -> Text(
                    "You are on the latest version.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                is UpdateState.UpdateAvailable -> {
                    Text(
                        "Update available: v${updateState.info.versionName} (${formatBytes(updateState.info.apkSizeBytes)})",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Button(onClick = { onDownload(updateState.info) }) { Text("Download & Install") }
                }
                is UpdateState.Downloading -> {
                    Text(
                        "Downloading v${updateState.info.versionName}: ${formatBytes(updateState.downloadedBytes)} / ${formatBytes(updateState.totalBytes)}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    LinearProgressIndicator(progress = { updateState.progress }, modifier = Modifier.fillMaxWidth())
                }
                is UpdateState.ReadyToInstall -> {
                    Text("v${updateState.info.versionName} ready to install.", style = MaterialTheme.typography.bodySmall)
                    Button(onClick = { onInstall(updateState.info, updateState.apkFile) }) { Text("Install Update") }
                }
                is UpdateState.InstallPermissionNeeded -> {
                    Text(
                        "Enable 'Install unknown apps' for OfflinePlayer, then tap Install.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                    Button(onClick = { onInstall(updateState.info, updateState.apkFile) }) { Text("Install Update") }
                }
                is UpdateState.Error -> Text(
                    "Update error: ${updateState.message}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            ToggleRow("Auto-check for updates", policy.autoCheckUpdates) {
                onChangePolicy(policy.copy(autoCheckUpdates = it))
            }
            ToggleRow("Auto-download & install updates", policy.autoDownloadUpdates) {
                onChangePolicy(policy.copy(autoDownloadUpdates = it))
            }
            OutlinedButton(
                onClick = onCheck,
                enabled = updateState !is UpdateState.Checking && updateState !is UpdateState.Downloading,
            ) {
                Text("Check for Updates")
            }
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun DownloadTaskCard(
    task: DownloadTask,
    onWatch: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    val displayTitle = task.displayTitle
                    Text(displayTitle, style = MaterialTheme.typography.titleSmall)
                    val subtitle = task.subtitle
                    if (!subtitle.isNullOrBlank() && !displayTitle.contains(subtitle, ignoreCase = true)) {
                        Text(
                            subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    val detail = buildString {
                        append(task.status.name)
                        if (task.totalBytes > 0L) {
                            append(" · ${formatBytes(task.downloadedBytes)} / ${formatBytes(task.totalBytes)}")
                        } else if (task.downloadedBytes > 0L) {
                            append(" · ${formatBytes(task.downloadedBytes)}")
                        }
                    }
                    Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    task.lastError?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
                when (task.status) {
                    DownloadStatus.COMPLETED -> {
                        Button(onClick = onWatch) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Text("Watch")
                        }
                    }

                    DownloadStatus.QUEUED, DownloadStatus.DOWNLOADING -> {
                        IconButton(onClick = onPause) { Icon(Icons.Default.Pause, contentDescription = "Pause") }
                    }

                    DownloadStatus.PAUSED, DownloadStatus.FAILED -> {
                        IconButton(onClick = onResume) { Icon(Icons.Default.PlayArrow, contentDescription = "Resume") }
                    }

                    else -> Unit
                }
                if (task.status != DownloadStatus.COMPLETED) {
                    IconButton(onClick = onCancel) { Icon(Icons.Default.Close, contentDescription = "Cancel") }
                }
            }
            if (task.status == DownloadStatus.DOWNLOADING || task.status == DownloadStatus.PAUSED) {
                LinearProgressIndicator(
                    progress = { task.progressFraction },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
