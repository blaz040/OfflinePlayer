package com.offlineplayer.ui.library

import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.offlineplayer.ui.common.formatBytes
import com.offlineplayer.ui.common.formatDuration

@Composable
fun LibraryScreen(
    onPlayMedia: (String) -> Unit,
    onOpenBrowse: () -> Unit,
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val items by viewModel.items.collectAsState()
    val totalUsed = items.sumOf { it.sizeBytes }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
    ) {
        Text("Offline Library", style = MaterialTheme.typography.headlineSmall)
        Text(
            "${items.size} item(s) · ${formatBytes(totalUsed)} stored locally",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))

        if (items.isEmpty()) {
            Text(
                "No offline media yet. Browse your server to pick movies, episodes, or whole seasons.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            Button(onClick = onOpenBrowse) { Text("Browse Server") }
            return
        }

        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(items, key = { it.mediaKey }) { item ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPlayMedia(item.mediaKey) },
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.title, style = MaterialTheme.typography.titleMedium)
                                val meta = buildString {
                                    append(formatBytes(item.sizeBytes))
                                    if (item.positionMs > 0L && !item.watched) {
                                        append(" · Resume ${formatDuration(item.positionMs)}")
                                    }
                                    if (item.watched) append(" · Watched")
                                }
                                Text(
                                    meta,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = { viewModel.toggleWatched(item) }) {
                                Icon(
                                    if (item.watched) Icons.Filled.CheckCircle else Icons.Outlined.CheckCircle,
                                    contentDescription = "Toggle watched",
                                )
                            }
                            IconButton(onClick = { viewModel.deleteLocal(item.mediaKey) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete local file")
                            }
                        }
                        if (item.watchProgressFraction > 0f) {
                            LinearProgressIndicator(
                                progress = { item.watchProgressFraction },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }
    }
}
