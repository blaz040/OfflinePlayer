package com.offlineplayer.ui.downloads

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
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.offlineplayer.core.model.DownloadStatus
import com.offlineplayer.core.model.DownloadTask
import com.offlineplayer.core.model.SyncPolicy
import com.offlineplayer.ui.common.formatBytes

@Composable
fun DownloadsScreen(viewModel: DownloadsViewModel = hiltViewModel()) {
    val tasks by viewModel.tasks.collectAsState()
    val policy by viewModel.policy.collectAsState()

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
                onSyncNow = viewModel::syncNow,
                onCleanupWatched = viewModel::cleanupWatched,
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
    onSyncNow: () -> Unit,
    onCleanupWatched: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
private fun ToggleRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun DownloadTaskCard(
    task: DownloadTask,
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
                    Text(task.title, style = MaterialTheme.typography.titleSmall)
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
