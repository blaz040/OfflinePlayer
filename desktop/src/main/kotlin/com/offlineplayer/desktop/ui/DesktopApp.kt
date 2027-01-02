package com.offlineplayer.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.offlineplayer.core.model.CatalogSnapshot
import com.offlineplayer.core.model.ConnectionTestResult
import com.offlineplayer.core.model.DownloadStatus
import com.offlineplayer.core.model.DownloadTask
import com.offlineplayer.core.model.LocalMediaItem
import com.offlineplayer.core.model.MediaType
import com.offlineplayer.core.model.ProtocolType
import com.offlineplayer.core.model.ServerConfig
import com.offlineplayer.core.model.ServerCredentials
import com.offlineplayer.core.model.SyncPolicy
import com.offlineplayer.core.model.naturalCompare
import com.offlineplayer.desktop.DesktopPlatform
import com.offlineplayer.desktop.DesktopPlayerLauncher
import com.offlineplayer.desktop.DesktopReleaseUpdateInfo
import com.offlineplayer.desktop.DesktopSyncEngine
import com.offlineplayer.desktop.DesktopUpdateState
import com.offlineplayer.desktop.DesktopUpdater
import com.offlineplayer.desktop.LocalRangeStreamProxy
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import java.util.UUID

private enum class DesktopTab(val label: String, val icon: ImageVector) {
    Library("Library", Icons.Default.VideoLibrary),
    Browse("Browse", Icons.Default.CloudQueue),
    Sync("Sync", Icons.Default.Download),
    Servers("Servers", Icons.Default.Dns),
}

@Composable
fun OfflinePlayerDesktopApp(
    engine: DesktopSyncEngine,
    streamProxy: LocalRangeStreamProxy,
    updater: DesktopUpdater,
    onRequestExit: () -> Unit,
) {
    var activeTab by remember { mutableStateOf(DesktopTab.Library) }
    val tasks by engine.tasks.collectAsState()
    val policy by engine.policy.collectAsState()
    val statusMessage by engine.statusMessage.collectAsState()
    val isSyncing by engine.isSyncing.collectAsState()
    val updateState by updater.state.collectAsState()
    val activeQueueCount = tasks.count { it.status == DownloadStatus.QUEUED || it.status == DownloadStatus.DOWNLOADING }
    val hasUpdateNotice = updateState is DesktopUpdateState.UpdateAvailable ||
        updateState is DesktopUpdateState.ReadyToInstall
    var banner by remember { mutableStateOf<String?>(null) }
    var dismissedUpdateTag by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        if (policy.autoCheckUpdates) {
            updater.checkIfDue(autoDownload = policy.autoDownloadUpdates)
        }
    }

    val shownMessage = banner ?: statusMessage

    Row(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        NavigationRail(
            containerColor = Color(0xFF0A0A0A),
            modifier = Modifier.fillMaxHeight(),
        ) {
            Spacer(Modifier.height(12.dp))
            DesktopTab.entries.forEach { tab ->
                NavigationRailItem(
                    selected = activeTab == tab,
                    onClick = { activeTab = tab },
                    icon = {
                        if (tab == DesktopTab.Sync && activeQueueCount > 0) {
                            BadgedBox(badge = { Badge { Text("$activeQueueCount") } }) {
                                Icon(tab.icon, contentDescription = tab.label)
                            }
                        } else if (tab == DesktopTab.Sync && hasUpdateNotice) {
                            BadgedBox(badge = { Badge() }) {
                                Icon(tab.icon, contentDescription = tab.label)
                            }
                        } else {
                            Icon(tab.icon, contentDescription = tab.label)
                        }
                    },
                    label = { Text(tab.label) },
                )
            }
            Spacer(Modifier.weight(1f))
            if (isSyncing) {
                CircularProgressIndicator(modifier = Modifier.padding(12.dp).width(22.dp).height(22.dp), strokeWidth = 2.dp)
            }
            Text(
                "v${updater.currentVersion}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 12.dp),
            )
        }

        Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
            when (val uState = updateState) {
                is DesktopUpdateState.UpdateAvailable -> {
                    if (dismissedUpdateTag != uState.info.tagName) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    "Update v${uState.info.versionName} available (${formatBytes(uState.info.assetSizeBytes)})",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.weight(1f),
                                )
                                Button(onClick = { scope.launch { updater.downloadUpdate(uState.info) } }) {
                                    Text("Download")
                                }
                                TextButton(onClick = { dismissedUpdateTag = uState.info.tagName }) {
                                    Text("Dismiss")
                                }
                            }
                        }
                    }
                }

                is DesktopUpdateState.ReadyToInstall -> {
                    val key = "ready:${uState.info.tagName}"
                    if (dismissedUpdateTag != key) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    "OfflinePlayer v${uState.info.versionName} ready to install.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.weight(1f),
                                )
                                Button(onClick = { updater.applyUpdate(uState, onRequestExit) }) {
                                    Text(readyInstallActionLabel(uState))
                                }
                                TextButton(onClick = { dismissedUpdateTag = key }) {
                                    Text("Dismiss")
                                }
                            }
                        }
                    }
                }

                else -> Unit
            }

            shownMessage?.let { msg ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(msg, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        TextButton(onClick = {
                            banner = null
                            engine.clearMessage()
                        }) { Text("Dismiss") }
                    }
                }
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (activeTab) {
                    DesktopTab.Library -> LibraryPane(
                        engine = engine,
                        onOpenBrowse = { activeTab = DesktopTab.Browse },
                        onNotify = { banner = it },
                    )

                    DesktopTab.Browse -> BrowsePane(
                        engine = engine,
                        onOpenServers = { activeTab = DesktopTab.Servers },
                        onNotify = { banner = it },
                        onStream = { serverId, remotePath, sizeBytes, fileName ->
                            scope.launch {
                                val provider = engine.createProviderFor(serverId)
                                if (provider == null) {
                                    banner = "Server no longer exists."
                                    return@launch
                                }
                                val url = streamProxy.register(provider, remotePath, sizeBytes, fileName)
                                banner = DesktopPlayerLauncher.playStreamUrl(url)
                            }
                        },
                    )

                    DesktopTab.Sync -> SyncPane(
                        engine = engine,
                        updater = updater,
                        onRequestExit = onRequestExit,
                        onNotify = { banner = it },
                    )

                    DesktopTab.Servers -> ServersPane(
                        engine = engine,
                        onNotify = { banner = it },
                    )
                }
            }
        }
    }
}

@Composable
private fun LibraryPane(
    engine: DesktopSyncEngine,
    onOpenBrowse: () -> Unit,
    onNotify: (String) -> Unit,
) {
    val items by engine.localMedia.collectAsState()
    val downloadDir by engine.downloadDir.collectAsState()
    val totalUsed = items.sumOf { it.sizeBytes.coerceAtLeast(0L) }
    var search by remember { mutableStateOf("") }
    val expandedSeries = remember { mutableStateMapOf<String, Boolean>() }

    Column(modifier = Modifier.fillMaxSize().padding(20.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Offline Library", style = MaterialTheme.typography.headlineMedium)
                Text(
                    "${items.size} item(s) · ${formatBytes(totalUsed)} · ${downloadDir.absolutePath}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            OutlinedButton(onClick = { DesktopPlatform.openContainingFolder(downloadDir) }) {
                Icon(Icons.Default.FolderOpen, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Open Folder")
            }
        }
        Spacer(Modifier.height(12.dp))

        if (items.isEmpty()) {
            Text(
                "No offline media yet. Connect an FTP, SFTP, WebDAV, or Jellyfin server to browse and download.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            Button(onClick = onOpenBrowse) { Text("Browse Servers") }
            return
        }

        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            placeholder = { Text("Search offline library...") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))

        val q = search.trim().lowercase()
        val filtered = items.filter {
            q.isEmpty() ||
                it.title.lowercase().contains(q) ||
                it.displayTitle.lowercase().contains(q) ||
                it.seriesTitle.orEmpty().lowercase().contains(q) ||
                it.localFilePath.replace('\\', '/').substringAfterLast('/').lowercase().contains(q)
        }
        val movies = filtered.filter { it.mediaType == MediaType.MOVIE }.sortedBy { it.title.lowercase() }
        val seriesMap = filtered.filter { it.mediaType == MediaType.EPISODE }
            .groupBy { it.seriesTitle ?: "Series" }
            .toSortedMap(String.CASE_INSENSITIVE_ORDER)

        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (movies.isNotEmpty()) {
                item { Text("Movies (${movies.size})", style = MaterialTheme.typography.titleMedium) }
                items(movies, key = { it.mediaKey }) { movie ->
                    DesktopLocalMediaCard(movie, engine, onNotify)
                }
            }
            if (seriesMap.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(4.dp))
                    Text("Series (${seriesMap.size})", style = MaterialTheme.typography.titleMedium)
                }
                seriesMap.forEach { (name, eps) ->
                    item(key = "s:$name") {
                        val isExpanded = expandedSeries[name] == true || q.isNotEmpty()
                        val sorted = eps.sortedWith(
                            compareBy<LocalMediaItem>(
                                { it.seasonNumber ?: 0 },
                                { it.episodeNumber?.takeIf { n -> n > 0 } ?: Int.MAX_VALUE },
                            ).thenComparator { a, b -> naturalCompare(a.displayTitle, b.displayTitle) }
                        )
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().clickable { expandedSeries[name] = !isExpanded },
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(name, style = MaterialTheme.typography.titleMedium)
                                        Text(
                                            "${sorted.size} episode(s) · ${formatBytes(sorted.sumOf { it.sizeBytes.coerceAtLeast(0L) })}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Icon(if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null)
                                }
                                if (isExpanded) {
                                    sorted.forEach { ep -> DesktopLocalMediaCard(ep, engine, onNotify) }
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
private fun DesktopLocalMediaCard(
    item: LocalMediaItem,
    engine: DesktopSyncEngine,
    onNotify: (String) -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(item.displayTitle, style = MaterialTheme.typography.titleSmall)
                val meta = buildString {
                    append(formatBytes(item.sizeBytes))
                    if (item.subtitlePaths.isNotEmpty()) append(" · ${item.subtitlePaths.size} sub")
                    if (item.watched) append(" · Watched")
                }
                Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Button(onClick = { onNotify(DesktopPlayerLauncher.playLocalFile(item.localFilePath, item.subtitlePaths)) }) {
                Icon(Icons.Default.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text("Watch")
            }
            Spacer(Modifier.width(4.dp))
            IconButton(onClick = { DesktopPlatform.openContainingFolder(File(item.localFilePath)) }) {
                Icon(Icons.Default.FolderOpen, contentDescription = "Show in folder")
            }
            IconButton(onClick = { engine.toggleWatched(item.mediaKey) }) {
                Icon(
                    if (item.watched) Icons.Filled.CheckCircle else Icons.Outlined.CheckCircle,
                    contentDescription = "Toggle watched",
                )
            }
            IconButton(onClick = { engine.deleteLocalMedia(item.mediaKey) }) {
                Icon(Icons.Default.Delete, contentDescription = "Delete local file")
            }
        }
    }
}

@Composable
private fun BrowsePane(
    engine: DesktopSyncEngine,
    onOpenServers: () -> Unit,
    onNotify: (String) -> Unit,
    onStream: (serverId: String, remotePath: String, sizeBytes: Long, fileName: String) -> Unit,
) {
    val servers by engine.servers.collectAsState()
    val localItems by engine.localMedia.collectAsState()
    val tasks by engine.tasks.collectAsState()
    val scope = rememberCoroutineScope()

    var selectedId by remember { mutableStateOf<String?>(null) }
    var catalog by remember { mutableStateOf<CatalogSnapshot?>(null) }
    var loading by remember { mutableStateOf(false) }
    var tabIndex by remember { mutableIntStateOf(0) }
    var search by remember { mutableStateOf("") }
    val expandedSeries = remember { mutableStateMapOf<String, Boolean>() }

    val localMap = localItems.associateBy { it.mediaKey }
    val taskMap = tasks.associateBy { it.mediaKey }

    fun load(server: ServerConfig) {
        selectedId = server.id
        scope.launch {
            loading = true
            runCatching { engine.fetchCatalog(server) }
                .onSuccess { catalog = it }
                .onFailure {
                    catalog = null
                    onNotify("Catalog error: ${it.message}")
                }
            loading = false
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(20.dp)) {
        Text("Browse Remote", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(10.dp))

        if (servers.isEmpty()) {
            Text("Add an FTP, FTPS, SFTP, WebDAV, or Jellyfin server first.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            Button(onClick = onOpenServers) { Text("Configure Servers") }
            return
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                items(servers, key = { it.id }) { srv ->
                    FilterChip(
                        selected = selectedId == srv.id,
                        onClick = { load(srv) },
                        label = { Text("${srv.name} (${srv.protocol.name})") },
                    )
                }
            }
            selectedId?.let { id ->
                servers.firstOrNull { it.id == id }?.let { srv ->
                    IconButton(onClick = { load(srv) }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh catalog")
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))

        if (loading) {
            CircularProgressIndicator(modifier = Modifier.padding(20.dp))
            return
        }

        val current = catalog ?: run {
            Text("Click a server chip above to scan movies and series.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            return
        }

        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            placeholder = { Text("Filter movies & series...") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))

        val q = search.trim().lowercase()
        val filteredMovies = current.movies.filter { q.isEmpty() || it.title.lowercase().contains(q) }
        val filteredSeries = current.series.filter { series ->
            q.isEmpty() ||
                series.title.lowercase().contains(q) ||
                series.seasons.any { season ->
                    season.title.lowercase().contains(q) ||
                        season.episodes.any { ep ->
                            ep.title.lowercase().contains(q) ||
                                ep.fileNameHint.orEmpty().lowercase().contains(q)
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
                    val offline = localMap[movie.mediaKey]
                    val task = taskMap[movie.mediaKey]
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(movie.title, style = MaterialTheme.typography.titleMedium)
                                val stateLabel = when {
                                    offline != null -> "Offline"
                                    task?.status == DownloadStatus.DOWNLOADING -> "${(task.progressFraction * 100).toInt()}%"
                                    task?.status == DownloadStatus.QUEUED -> "Queued"
                                    task?.status == DownloadStatus.FAILED -> "Failed"
                                    else -> null
                                }
                                val meta = listOfNotNull(
                                    movie.year?.toString(),
                                    formatBytes(movie.sizeBytes),
                                    if (movie.sidecars.isNotEmpty()) "${movie.sidecars.size} sub" else null,
                                    stateLabel,
                                ).joinToString(" · ")
                                Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (offline != null) {
                                Button(onClick = { onNotify(DesktopPlayerLauncher.playLocalFile(offline.localFilePath, offline.subtitlePaths)) }) {
                                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                                    Text("Watch")
                                }
                            } else {
                                selectedId?.let { srvId ->
                                    IconButton(onClick = {
                                        onStream(srvId, movie.remotePath, movie.sizeBytes, movie.fileNameHint ?: "${movie.title}.mkv")
                                    }) {
                                        Icon(Icons.Default.PlayArrow, contentDescription = "Stream directly")
                                    }
                                    IconButton(onClick = { engine.enqueueMovie(srvId, movie, startNow = false) }) {
                                        Icon(Icons.Default.Schedule, contentDescription = "Queue for scheduled sync")
                                    }
                                    IconButton(onClick = { engine.enqueueMovie(srvId, movie, startNow = true) }) {
                                        Icon(Icons.Default.Download, contentDescription = "Download now")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(filteredSeries, key = { it.seriesKey }) { series ->
                    val isExpanded = expandedSeries[series.seriesKey] == true || q.isNotEmpty()
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable { expandedSeries[series.seriesKey] = !isExpanded },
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
                                Icon(if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null)
                            }
                            if (isExpanded) {
                                series.seasons.forEach { season ->
                                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(season.title, style = MaterialTheme.typography.titleSmall)
                                            Text(
                                                "${season.episodes.size} ep · ${formatBytes(season.totalSizeBytes)}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        selectedId?.let { srvId ->
                                            IconButton(onClick = { engine.enqueueSeason(srvId, series.title, season, startNow = false) }) {
                                                Icon(Icons.Default.Schedule, contentDescription = "Schedule season")
                                            }
                                            OutlinedButton(onClick = { engine.enqueueSeason(srvId, series.title, season, startNow = true) }) {
                                                Text("Get Season")
                                            }
                                        }
                                    }
                                    season.episodes.forEach { ep ->
                                        val offline = localMap[ep.mediaKey]
                                        val task = taskMap[ep.mediaKey]
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(start = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(ep.browseDisplayTitle(), style = MaterialTheme.typography.bodyMedium)
                                                ep.secondaryFileName()?.let { fileName ->
                                                    Text(
                                                        fileName,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                }
                                                val stateLabel = when {
                                                    offline != null -> "Offline"
                                                    task?.status == DownloadStatus.DOWNLOADING -> "${(task.progressFraction * 100).toInt()}%"
                                                    task?.status == DownloadStatus.QUEUED -> "Queued"
                                                    task?.status == DownloadStatus.FAILED -> "Failed"
                                                    else -> null
                                                }
                                                Text(
                                                    listOfNotNull(formatBytes(ep.sizeBytes), stateLabel).joinToString(" · "),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                            if (offline != null) {
                                                Button(onClick = { onNotify(DesktopPlayerLauncher.playLocalFile(offline.localFilePath, offline.subtitlePaths)) }) {
                                                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                                                    Text("Watch")
                                                }
                                            } else {
                                                selectedId?.let { srvId ->
                                                    IconButton(onClick = {
                                                        val hint = ep.fileNameHint ?: "${ep.fullDisplayTitle(series.title)}.mkv"
                                                        onStream(srvId, ep.remotePath, ep.sizeBytes, hint)
                                                    }) {
                                                        Icon(Icons.Default.PlayArrow, contentDescription = "Stream episode")
                                                    }
                                                    IconButton(onClick = { engine.enqueueEpisode(srvId, series.title, ep, startNow = false) }) {
                                                        Icon(Icons.Default.Schedule, contentDescription = "Queue episode")
                                                    }
                                                    IconButton(onClick = { engine.enqueueEpisode(srvId, series.title, ep, startNow = true) }) {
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
}

@Composable
private fun SyncPane(
    engine: DesktopSyncEngine,
    updater: DesktopUpdater,
    onRequestExit: () -> Unit,
    onNotify: (String) -> Unit,
) {
    val tasks by engine.tasks.collectAsState()
    val policy by engine.policy.collectAsState()
    val downloadDir by engine.downloadDir.collectAsState()
    val localItems by engine.localMedia.collectAsState()
    val updateState by updater.state.collectAsState()
    val scope = rememberCoroutineScope()
    val localMap = localItems.associateBy { it.mediaKey }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("Sync & Schedule", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(10.dp))
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Download Folder", style = MaterialTheme.typography.titleMedium)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(downloadDir.absolutePath, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            DesktopPlatform.chooseDirectory(downloadDir)?.let { engine.setDownloadDir(it) }
                        }) { Text("Choose Folder") }
                        OutlinedButton(onClick = { DesktopPlatform.openContainingFolder(downloadDir) }) {
                            Text("Open Folder")
                        }
                        TextButton(onClick = { engine.resetDownloadDir() }) { Text("Reset") }
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))

                    Text("Battery-First Scheduler", style = MaterialTheme.typography.titleMedium)
                    ToggleRow("Enable scheduled sync", policy.enabled) { engine.updatePolicy(policy.copy(enabled = it)) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(6L, 12L, 24L).forEach { hrs ->
                            FilterChip(
                                selected = policy.intervalHours == hrs,
                                onClick = { engine.updatePolicy(policy.copy(intervalHours = hrs)) },
                                label = { Text("Every ${hrs}h") },
                            )
                        }
                    }
                    ToggleRow("AC power only (skip on laptop battery)", policy.chargingOnly) {
                        engine.updatePolicy(policy.copy(chargingOnly = it))
                    }
                    ToggleRow("Auto-delete watched", policy.autoDeleteWatched) {
                        engine.updatePolicy(policy.copy(autoDeleteWatched = it))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { engine.triggerSyncNow() }) { Text("Sync Now") }
                        OutlinedButton(onClick = {
                            val removed = engine.cleanupWatchedMedia()
                            onNotify("Removed $removed watched file(s)")
                        }) { Text("Clean Watched") }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            DesktopAppUpdateCard(
                versionName = updater.currentVersion,
                policy = policy,
                updateState = updateState,
                onChangePolicy = engine::updatePolicy,
                onCheck = { scope.launch { updater.checkForUpdate(autoDownload = policy.autoDownloadUpdates) } },
                onDownload = { info -> scope.launch { updater.downloadUpdate(info) } },
                onApply = { ready -> updater.applyUpdate(ready, onRequestExit) },
                onOpenReleases = { DesktopPlatform.openUrl("https://github.com/blaz040/OfflinePlayer/releases") },
            )
            Spacer(Modifier.height(10.dp))
            Text("Download Queue (${tasks.size})", style = MaterialTheme.typography.titleMedium)
        }

        if (tasks.isEmpty()) {
            item {
                Text("Queue is empty. Browse a server to pick movies, episodes, or whole seasons.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            items(tasks, key = { it.id }) { task ->
                val offline = localMap[task.mediaKey]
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
                                    if (task.totalBytes > 0L) append(" · ${formatBytes(task.downloadedBytes)} / ${formatBytes(task.totalBytes)}")
                                    else if (task.downloadedBytes > 0L) append(" · ${formatBytes(task.downloadedBytes)}")
                                }
                                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                task.lastError?.let {
                                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                }
                            }
                            when (task.status) {
                                DownloadStatus.COMPLETED -> {
                                    if (offline != null) {
                                        Button(onClick = { onNotify(DesktopPlayerLauncher.playLocalFile(offline.localFilePath, offline.subtitlePaths)) }) {
                                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                                            Text("Watch")
                                        }
                                    }
                                }

                                DownloadStatus.QUEUED, DownloadStatus.DOWNLOADING -> {
                                    IconButton(onClick = { engine.pauseTask(task.id) }) { Icon(Icons.Default.Pause, contentDescription = "Pause") }
                                }

                                DownloadStatus.PAUSED, DownloadStatus.FAILED -> {
                                    IconButton(onClick = { engine.resumeTask(task.id) }) { Icon(Icons.Default.PlayArrow, contentDescription = "Resume") }
                                }

                                else -> Unit
                            }
                            if (task.status != DownloadStatus.COMPLETED) {
                                IconButton(onClick = { engine.cancelTask(task.id) }) { Icon(Icons.Default.Close, contentDescription = "Cancel") }
                            }
                        }
                        if (task.status == DownloadStatus.DOWNLOADING || task.status == DownloadStatus.PAUSED) {
                            LinearProgressIndicator(progress = { task.progressFraction }, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopAppUpdateCard(
    versionName: String,
    policy: SyncPolicy,
    updateState: DesktopUpdateState,
    onChangePolicy: (SyncPolicy) -> Unit,
    onCheck: () -> Unit,
    onDownload: (DesktopReleaseUpdateInfo) -> Unit,
    onApply: (DesktopUpdateState.ReadyToInstall) -> Unit,
    onOpenReleases: () -> Unit,
) {
    val isBusy = updateState is DesktopUpdateState.Checking ||
        updateState is DesktopUpdateState.Downloading ||
        updateState is DesktopUpdateState.Extracting ||
        updateState is DesktopUpdateState.Applying

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("App Version & Updates", style = MaterialTheme.typography.titleMedium)
            Text(
                "Installed: OfflinePlayer v$versionName · ${DesktopPlatform.platformLabel}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            when (updateState) {
                DesktopUpdateState.Idle -> Unit
                DesktopUpdateState.Checking -> {
                    Text("Checking GitHub releases...", style = MaterialTheme.typography.bodySmall)
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                is DesktopUpdateState.UpToDate -> Text(
                    "You are on the latest version.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                is DesktopUpdateState.UpdateAvailable -> {
                    Text(
                        "Update available: v${updateState.info.versionName} (${formatBytes(updateState.info.assetSizeBytes)})",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    if (updateState.info.releaseNotes.isNotBlank()) {
                        Text(
                            updateState.info.releaseNotes.take(240),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Button(onClick = { onDownload(updateState.info) }) { Text("Download Update") }
                }
                is DesktopUpdateState.Downloading -> {
                    Text(
                        "Downloading v${updateState.info.versionName}: ${formatBytes(updateState.downloadedBytes)} / ${formatBytes(updateState.totalBytes)}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    LinearProgressIndicator(progress = { updateState.progress }, modifier = Modifier.fillMaxWidth())
                }
                is DesktopUpdateState.Extracting -> {
                    Text("Extracting v${updateState.info.versionName}...", style = MaterialTheme.typography.bodySmall)
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                is DesktopUpdateState.ReadyToInstall -> {
                    Text(
                        updateState.detailMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Button(onClick = { onApply(updateState) }) {
                        Text(readyInstallActionLabel(updateState))
                    }
                }
                is DesktopUpdateState.Applying -> {
                    Text("Applying v${updateState.info.versionName} and restarting...", style = MaterialTheme.typography.bodySmall)
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                is DesktopUpdateState.Error -> Text(
                    "Update error: ${updateState.message}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            ToggleRow("Auto-check for updates", policy.autoCheckUpdates) {
                onChangePolicy(policy.copy(autoCheckUpdates = it))
            }
            ToggleRow("Auto-download updates", policy.autoDownloadUpdates) {
                onChangePolicy(policy.copy(autoDownloadUpdates = it))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onCheck, enabled = !isBusy) {
                    Text("Check for Updates")
                }
                TextButton(onClick = onOpenReleases) {
                    Text("GitHub Releases")
                }
            }
        }
    }
}

private fun readyInstallActionLabel(ready: DesktopUpdateState.ReadyToInstall): String = when {
    !ready.canSelfApply -> "Open Folder"
    DesktopPlatform.isWindows -> "Install & Quit"
    else -> "Restart & Apply"
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

private data class DesktopServerForm(
    val id: String? = null,
    val name: String = "",
    val protocol: ProtocolType = ProtocolType.SFTP,
    val host: String = "",
    val port: String = ProtocolType.SFTP.defaultPort.toString(),
    val basePath: String = "/",
    val username: String = "",
    val password: String = "",
    val sshPrivateKey: String = "",
    val apiToken: String = "",
    val useTls: Boolean = false,
    val hostKeyFingerprint: String = "",
    val credentialRef: String? = null,
    val jellyfinUserId: String? = null,
)

@Composable
private fun ServersPane(
    engine: DesktopSyncEngine,
    onNotify: (String) -> Unit,
) {
    val servers by engine.servers.collectAsState()
    val scope = rememberCoroutineScope()
    var editingForm by remember { mutableStateOf<DesktopServerForm?>(null) }
    var testingId by remember { mutableStateOf<String?>(null) }

    Scaffold(
        containerColor = Color.Black,
        floatingActionButton = {
            FloatingActionButton(onClick = { editingForm = DesktopServerForm() }) {
                Icon(Icons.Default.Add, contentDescription = "Add server")
            }
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding).padding(20.dp)) {
            Text("Servers", style = MaterialTheme.typography.headlineMedium)
            Text(
                "FTP/FTPS, SFTP, WebDAV, and direct Jellyfin REST API (zero transcoding).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(14.dp))

            if (servers.isEmpty()) {
                Text("No servers added yet. Click + to configure your first server.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(servers, key = { it.id }) { srv ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(srv.name, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        "${srv.protocol.displayName} · ${srv.host}:${srv.port}${srv.basePath}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (testingId == srv.id) {
                                    CircularProgressIndicator(modifier = Modifier.padding(8.dp))
                                } else {
                                    IconButton(onClick = {
                                        scope.launch {
                                            testingId = srv.id
                                            val result = engine.testConnection(srv)
                                            onNotify(
                                                when (result) {
                                                    is ConnectionTestResult.Success -> "${result.message} (Resume: ${if (result.supportsResume) "Yes" else "No"})"
                                                    is ConnectionTestResult.Failure -> "Failed: ${result.reason}"
                                                }
                                            )
                                            testingId = null
                                        }
                                    }) {
                                        Icon(Icons.Default.NetworkCheck, contentDescription = "Test connection")
                                    }
                                }
                                IconButton(onClick = {
                                    editingForm = DesktopServerForm(
                                        id = srv.id,
                                        name = srv.name,
                                        protocol = srv.protocol,
                                        host = srv.host,
                                        port = srv.port.toString(),
                                        basePath = srv.basePath,
                                        username = srv.username,
                                        useTls = srv.useTls,
                                        hostKeyFingerprint = srv.hostKeyFingerprint.orEmpty(),
                                        credentialRef = srv.credentialRef,
                                        jellyfinUserId = srv.jellyfinUserId,
                                    )
                                }) {
                                    Icon(Icons.Default.Edit, contentDescription = "Edit server")
                                }
                                IconButton(onClick = { engine.deleteServer(srv) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete server")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    editingForm?.let { initial ->
        var form by remember(initial) { mutableStateOf(initial) }
        val isEditing = initial.id != null
        AlertDialog(
            onDismissRequest = { editingForm = null },
            title = { Text(if (isEditing) "Edit Server" else "Add Server") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(ProtocolType.entries) { proto ->
                            FilterChip(
                                selected = form.protocol == proto,
                                onClick = {
                                    form = form.copy(
                                        protocol = proto,
                                        port = proto.defaultPort.toString(),
                                        useTls = proto == ProtocolType.FTPS || proto == ProtocolType.WEBDAV,
                                    )
                                },
                                label = { Text(proto.name) },
                            )
                        }
                    }
                    OutlinedTextField(value = form.name, onValueChange = { form = form.copy(name = it) }, label = { Text("Display Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(
                        value = form.host,
                        onValueChange = { form = form.copy(host = it) },
                        label = { Text("Host / IP") },
                        placeholder = { Text("192.168.1.10 or https://jellyfin.example.com") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = form.port, onValueChange = { form = form.copy(port = it) }, label = { Text("Port") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = form.basePath, onValueChange = { form = form.copy(basePath = it) }, label = { Text("Root Path") }, singleLine = true, modifier = Modifier.weight(2f))
                    }
                    OutlinedTextField(value = form.username, onValueChange = { form = form.copy(username = it) }, label = { Text("Username") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(
                        value = form.password,
                        onValueChange = { form = form.copy(password = it) },
                        label = { Text(if (isEditing) "Password (blank keeps current)" else "Password") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (form.protocol == ProtocolType.SFTP) {
                        OutlinedTextField(value = form.sshPrivateKey, onValueChange = { form = form.copy(sshPrivateKey = it) }, label = { Text("SSH Private Key (optional)") }, maxLines = 4, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = form.hostKeyFingerprint, onValueChange = { form = form.copy(hostKeyFingerprint = it) }, label = { Text("Host Key Fingerprint (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                    if (form.protocol == ProtocolType.JELLYFIN) {
                        OutlinedTextField(value = form.apiToken, onValueChange = { form = form.copy(apiToken = it) }, label = { Text("API Token (optional, or use login)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                    if (form.protocol == ProtocolType.WEBDAV || form.protocol == ProtocolType.JELLYFIN) {
                        ToggleRow("Use HTTPS / TLS", form.useTls) { form = form.copy(useTls = it) }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = form.host.isNotBlank(),
                    onClick = {
                        val id = form.id ?: UUID.randomUUID().toString()
                        val credRef = form.credentialRef ?: "srv_cred_$id"
                        val cfg = ServerConfig(
                            id = id,
                            name = form.name.trim().ifEmpty { "${form.protocol.displayName} ${form.host.trim()}" },
                            protocol = form.protocol,
                            host = form.host.trim(),
                            port = form.port.toIntOrNull() ?: form.protocol.defaultPort,
                            basePath = form.basePath.trim().ifEmpty { "/" },
                            username = form.username.trim(),
                            useTls = form.useTls || form.protocol == ProtocolType.FTPS,
                            hostKeyFingerprint = form.hostKeyFingerprint.trim().ifEmpty { null },
                            credentialRef = credRef,
                            jellyfinUserId = form.jellyfinUserId,
                        )
                        val creds = ServerCredentials(
                            password = form.password.takeIf { it.isNotEmpty() },
                            sshPrivateKey = form.sshPrivateKey.takeIf { it.isNotEmpty() },
                            apiToken = form.apiToken.takeIf { it.isNotEmpty() },
                        )
                        engine.saveServer(cfg, creds)
                        editingForm = null
                    },
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editingForm = null }) { Text("Cancel") } },
        )
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 0L) return "Unknown size"
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
    return String.format(Locale.US, "%.2f GB", mb / 1024.0)
}
