package com.offlineplayer.ui.browse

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.offlineplayer.ui.common.formatBytes

@Composable
fun BrowseScreen(
    onOpenServers: () -> Unit,
    onPlayMedia: (String) -> Unit,
    onStreamMedia: (serverId: String, title: String, remotePath: String, sizeBytes: Long) -> Unit,
    viewModel: BrowseViewModel = hiltViewModel(),
) {
    val servers by viewModel.servers.collectAsState()
    val selectedId by viewModel.selectedServerId.collectAsState()
    val catalog by viewModel.catalog.collectAsState()
    val badges by viewModel.syncBadges.collectAsState()
    val loading by viewModel.isLoading.collectAsState()
    val message by viewModel.statusMessage.collectAsState()
    var tabIndex by remember { mutableIntStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    val expandedSeries = remember { mutableStateMapOf<String, Boolean>() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
    ) {
        Text("Browse Remote", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))

        if (servers.isEmpty()) {
            Text("Add an FTP, SFTP, WebDAV, or Jellyfin server first.")
            Spacer(Modifier.height(8.dp))
            Button(onClick = onOpenServers) { Text("Configure Servers") }
            return
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(servers, key = { it.id }) { srv ->
                FilterChip(
                    selected = selectedId == srv.id,
                    onClick = { viewModel.selectAndLoad(srv) },
                    label = { Text("${srv.name} (${srv.protocol.name})") },
                )
            }
        }

        message?.let { msg ->
            Spacer(Modifier.height(6.dp))
            Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        }

        Spacer(Modifier.height(8.dp))
        if (loading) {
            CircularProgressIndicator(modifier = Modifier.padding(16.dp))
            return
        }

        val current = catalog ?: run {
            Text(
                "Tap a server chip above to scan movies and series.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return
        }

        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            placeholder = { Text("Filter movies & series...") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))

        val trimmed = searchQuery.trim().lowercase()
        val filteredMovies = current.movies.filter {
            trimmed.isEmpty() || it.title.lowercase().contains(trimmed)
        }
        val filteredSeries = current.series.filter { series ->
            trimmed.isEmpty() ||
                series.title.lowercase().contains(trimmed) ||
                series.seasons.any { season ->
                    season.title.lowercase().contains(trimmed) ||
                        season.episodes.any { ep ->
                            ep.title.lowercase().contains(trimmed) ||
                                ep.fileNameHint.orEmpty().lowercase().contains(trimmed)
                        }
                }
        }

        TabRow(selectedTabIndex = tabIndex) {
            Tab(selected = tabIndex == 0, onClick = { tabIndex = 0 }, text = { Text("Movies (${filteredMovies.size})") })
            Tab(selected = tabIndex == 1, onClick = { tabIndex = 1 }, text = { Text("Series (${filteredSeries.size})") })
        }
        Spacer(Modifier.height(10.dp))

        if (tabIndex == 0) {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(filteredMovies, key = { it.mediaKey }) { movie ->
                    val badge = badges[movie.mediaKey]
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(movie.title, style = MaterialTheme.typography.titleMedium)
                                val meta = listOfNotNull(
                                    movie.year?.toString(),
                                    formatBytes(movie.sizeBytes),
                                    if (movie.sidecars.isNotEmpty()) "${movie.sidecars.size} sub" else null,
                                    badge?.label(),
                                ).joinToString(" · ")
                                Text(meta, style = MaterialTheme.typography.bodySmall, color = badgeColor(badge))
                            }
                            if (badge == MediaSyncBadge.Offline) {
                                Button(onClick = { onPlayMedia(movie.mediaKey) }) {
                                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                                    Text("Watch")
                                }
                            } else {
                                if (selectedId != null) {
                                    IconButton(onClick = {
                                        onStreamMedia(selectedId!!, movie.title, movie.remotePath, movie.sizeBytes)
                                    }) {
                                        Icon(Icons.Default.PlayArrow, contentDescription = "Watch now")
                                    }
                                }
                                IconButton(onClick = { viewModel.queueMovie(movie, startNow = false) }) {
                                    Icon(Icons.Default.Schedule, contentDescription = "Queue for scheduled sync")
                                }
                                IconButton(onClick = { viewModel.queueMovie(movie, startNow = true) }) {
                                    Icon(Icons.Default.Download, contentDescription = "Download now")
                                }
                            }
                        }
                    }
                }
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(filteredSeries, key = { it.seriesKey }) { series ->
                    val isExpanded = expandedSeries[series.seriesKey] == true || trimmed.isNotEmpty()
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { expandedSeries[series.seriesKey] = !isExpanded },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(series.title, style = MaterialTheme.typography.titleLarge)
                                    Text(
                                        "${series.seasons.size} season(s) · ${series.episodeCount} episode(s)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Icon(
                                    if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                    contentDescription = if (isExpanded) "Collapse" else "Expand",
                                )
                            }
                            if (isExpanded) {
                                series.seasons.forEach { season ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(season.title, style = MaterialTheme.typography.titleSmall)
                                            Text(
                                                "${season.episodes.size} ep · ${formatBytes(season.totalSizeBytes)}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        IconButton(onClick = { viewModel.queueSeason(series.title, season, startNow = false) }) {
                                            Icon(Icons.Default.Schedule, contentDescription = "Schedule season")
                                        }
                                        OutlinedButton(onClick = { viewModel.queueSeason(series.title, season, startNow = true) }) {
                                            Text("Get Season")
                                        }
                                    }
                                    season.episodes.forEach { ep ->
                                        val badge = badges[ep.mediaKey]
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(start = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    ep.browseDisplayTitle(),
                                                    style = MaterialTheme.typography.bodyMedium,
                                                )
                                                ep.secondaryFileName()?.let { fileName ->
                                                    Text(
                                                        fileName,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                }
                                                val epMeta = listOfNotNull(
                                                    formatBytes(ep.sizeBytes),
                                                    badge?.label(),
                                                ).joinToString(" · ")
                                                Text(
                                                    epMeta,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = badgeColor(badge),
                                                )
                                            }
                                            if (badge == MediaSyncBadge.Offline) {
                                                Button(onClick = { onPlayMedia(ep.mediaKey) }) {
                                                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                                                    Text("Watch")
                                                }
                                            } else {
                                                if (selectedId != null) {
                                                    IconButton(onClick = {
                                                        val epLabel = ep.fullDisplayTitle(series.title)
                                                        onStreamMedia(selectedId!!, epLabel, ep.remotePath, ep.sizeBytes)
                                                    }) {
                                                        Icon(Icons.Default.PlayArrow, contentDescription = "Watch episode now")
                                                    }
                                                }
                                                IconButton(onClick = { viewModel.queueEpisode(series.title, ep, startNow = false) }) {
                                                    Icon(Icons.Default.Schedule, contentDescription = "Queue episode")
                                                }
                                                IconButton(onClick = { viewModel.queueEpisode(series.title, ep, startNow = true) }) {
                                                    Icon(Icons.Default.Download, contentDescription = "Download episode")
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
        }
    }
}

private fun MediaSyncBadge.label(): String = when (this) {
    MediaSyncBadge.Offline -> "Offline"
    MediaSyncBadge.Queued -> "Queued"
    is MediaSyncBadge.Downloading -> "${percent}%"
    MediaSyncBadge.Failed -> "Failed"
}

@Composable
private fun badgeColor(badge: MediaSyncBadge?) = when (badge) {
    MediaSyncBadge.Offline -> MaterialTheme.colorScheme.primary
    is MediaSyncBadge.Downloading -> MaterialTheme.colorScheme.secondary
    MediaSyncBadge.Failed -> MaterialTheme.colorScheme.error
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}
