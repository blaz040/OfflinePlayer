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
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.offlineplayer.core.model.LocalMediaItem
import com.offlineplayer.core.model.MediaType
import com.offlineplayer.core.model.naturalCompare
import com.offlineplayer.ui.common.formatBytes
import com.offlineplayer.ui.common.formatDuration
import com.offlineplayer.ui.common.openInExternalPlayer
import com.offlineplayer.update.UpdateState

@Composable
fun LibraryScreen(
    onPlayMedia: (String) -> Unit,
    onOpenBrowse: () -> Unit,
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val items by viewModel.items.collectAsState()
    val updateState by viewModel.updateState.collectAsState()
    val totalUsed = items.sumOf { it.sizeBytes }
    var searchQuery by remember { mutableStateOf("") }
    val expandedSeries = remember { mutableStateMapOf<String, Boolean>() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Offline Library", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            Text(
                viewModel.appVersionLabel,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            "${items.size} item(s) · ${formatBytes(totalUsed)} stored locally",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        (updateState as? UpdateState.UpdateAvailable)?.let { avail ->
            Spacer(Modifier.height(8.dp))
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Update v${avail.info.versionName} available",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Button(onClick = { viewModel.downloadUpdate(avail.info) }) { Text("Update") }
                }
            }
        }
        Spacer(Modifier.height(10.dp))

        if (items.isEmpty()) {
            Text(
                "No offline media yet. Browse your server to pick movies, episodes, or whole seasons.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            Button(onClick = onOpenBrowse) { Text("Browse Server") }
            return
        }

        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            placeholder = { Text("Search offline library...") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))

        val trimmed = searchQuery.trim().lowercase()
        val filtered = items.filter {
            trimmed.isEmpty() ||
                it.title.lowercase().contains(trimmed) ||
                it.displayTitle.lowercase().contains(trimmed) ||
                it.seriesTitle.orEmpty().lowercase().contains(trimmed) ||
                it.localFilePath.replace('\\', '/').substringAfterLast('/').lowercase().contains(trimmed)
        }
        val continueWatching = filtered.filter { it.positionMs > 0L && !it.watched }
        val movies = filtered.filter { it.mediaType == MediaType.MOVIE }.sortedBy { it.title.lowercase() }
        val seriesMap = filtered
            .filter { it.mediaType == MediaType.EPISODE }
            .groupBy { it.seriesTitle ?: "Series" }
            .toSortedMap(String.CASE_INSENSITIVE_ORDER)

        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (continueWatching.isNotEmpty() && trimmed.isEmpty()) {
                item {
                    Text("Continue Watching", style = MaterialTheme.typography.titleMedium)
                }
                items(continueWatching, key = { "cw:${it.mediaKey}" }) { item ->
                    LocalMediaCard(
                        item = item,
                        onPlay = { onPlayMedia(item.mediaKey) },
                        onToggleWatched = { viewModel.toggleWatched(item) },
                        onDelete = { viewModel.deleteLocal(item.mediaKey) },
                    )
                }
            }

            if (movies.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(4.dp))
                    Text("Movies (${movies.size})", style = MaterialTheme.typography.titleMedium)
                }
                items(movies, key = { it.mediaKey }) { movie ->
                    LocalMediaCard(
                        item = movie,
                        onPlay = { onPlayMedia(movie.mediaKey) },
                        onToggleWatched = { viewModel.toggleWatched(movie) },
                        onDelete = { viewModel.deleteLocal(movie.mediaKey) },
                    )
                }
            }

            if (seriesMap.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(4.dp))
                    Text("Series (${seriesMap.size})", style = MaterialTheme.typography.titleMedium)
                }
                seriesMap.forEach { (seriesName, episodes) ->
                    item(key = "series:$seriesName") {
                        val isExpanded = expandedSeries[seriesName] == true || trimmed.isNotEmpty()
                        val sortedEps = episodes.sortedWith(
                            compareBy<LocalMediaItem>(
                                { it.seasonNumber ?: 0 },
                                { it.episodeNumber?.takeIf { n -> n > 0 } ?: Int.MAX_VALUE },
                            ).thenComparator { a, b -> naturalCompare(a.displayTitle, b.displayTitle) }
                        )
                        val totalSeriesBytes = sortedEps.sumOf { it.sizeBytes }
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { expandedSeries[seriesName] = !isExpanded },
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(seriesName, style = MaterialTheme.typography.titleMedium)
                                        Text(
                                            "${sortedEps.size} ep · ${formatBytes(totalSeriesBytes)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Icon(
                                        if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                        contentDescription = null,
                                    )
                                }
                                if (isExpanded) {
                                    sortedEps.forEach { ep ->
                                        LocalMediaCard(
                                            item = ep,
                                            onPlay = { onPlayMedia(ep.mediaKey) },
                                            onToggleWatched = { viewModel.toggleWatched(ep) },
                                            onDelete = { viewModel.deleteLocal(ep.mediaKey) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LocalMediaCard(
    item: LocalMediaItem,
    onPlay: () -> Unit,
    onToggleWatched: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onPlay() },
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(item.displayTitle, style = MaterialTheme.typography.titleSmall)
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
                IconButton(onClick = onPlay) {
                    Icon(Icons.Default.PlayArrow, contentDescription = "Watch")
                }
                IconButton(onClick = { openInExternalPlayer(context, item.localFilePath) }) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "Open in external player")
                }
                IconButton(onClick = onToggleWatched) {
                    Icon(
                        if (item.watched) Icons.Filled.CheckCircle else Icons.Outlined.CheckCircle,
                        contentDescription = "Toggle watched",
                    )
                }
                IconButton(onClick = onDelete) {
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
