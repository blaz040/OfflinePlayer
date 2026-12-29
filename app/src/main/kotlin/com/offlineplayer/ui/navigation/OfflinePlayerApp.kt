package com.offlineplayer.ui.navigation

import android.net.Uri
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.offlineplayer.core.sync.SyncScheduler
import com.offlineplayer.ui.browse.BrowseScreen
import com.offlineplayer.ui.downloads.DownloadsScreen
import com.offlineplayer.ui.library.LibraryScreen
import com.offlineplayer.ui.player.PlayerScreen
import com.offlineplayer.ui.player.RemoteStreamRequest
import com.offlineplayer.ui.player.StreamRequestStore
import com.offlineplayer.ui.servers.ServersScreen

sealed interface LaunchAction {
    data class OpenTab(val tab: String) : LaunchAction
    data class PlayOffline(val mediaKey: String) : LaunchAction
}

private enum class TopTab(val route: String, val label: String, val icon: ImageVector) {
    Library("library", "Library", Icons.Default.VideoLibrary),
    Browse("browse", "Browse", Icons.Default.CloudQueue),
    Downloads("downloads", "Sync", Icons.Default.Download),
    Servers("servers", "Servers", Icons.Default.Dns),
}

@Composable
fun OfflinePlayerApp(
    streamRequestStore: StreamRequestStore,
    launchAction: LaunchAction?,
    onLaunchActionHandled: () -> Unit,
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBottomBar = currentRoute?.startsWith("player/") != true && currentRoute?.startsWith("stream/") != true

    LaunchedEffect(launchAction) {
        when (launchAction) {
            is LaunchAction.OpenTab -> {
                val route = if (launchAction.tab == SyncScheduler.TAB_DOWNLOADS) {
                    TopTab.Downloads.route
                } else {
                    TopTab.Library.route
                }
                navController.navigate(route) {
                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                }
                onLaunchActionHandled()
            }

            is LaunchAction.PlayOffline -> {
                navController.navigate("player/${Uri.encode(launchAction.mediaKey)}") {
                    launchSingleTop = true
                }
                onLaunchActionHandled()
            }

            null -> Unit
        }
    }

    Scaffold(
        containerColor = Color.Black,
        bottomBar = {
            if (showBottomBar) {
                NavigationBar(containerColor = Color(0xFF0A0A0A)) {
                    TopTab.entries.forEach { tab ->
                        val selected = backStackEntry?.destination?.hierarchy?.any { it.route == tab.route } == true
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                navController.navigate(tab.route) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) },
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = TopTab.Library.route,
            modifier = Modifier.padding(innerPadding),
        ) {
            composable(TopTab.Library.route) {
                LibraryScreen(
                    onPlayMedia = { mediaKey ->
                        navController.navigate("player/${Uri.encode(mediaKey)}")
                    },
                    onOpenBrowse = {
                        navController.navigate(TopTab.Browse.route)
                    },
                )
            }
            composable(TopTab.Browse.route) {
                BrowseScreen(
                    onOpenServers = { navController.navigate(TopTab.Servers.route) },
                    onPlayMedia = { mediaKey ->
                        navController.navigate("player/${Uri.encode(mediaKey)}")
                    },
                    onStreamMedia = { serverId, title, remotePath, sizeBytes ->
                        val streamId = streamRequestStore.put(
                            RemoteStreamRequest(
                                serverId = serverId,
                                title = title,
                                remotePath = remotePath,
                                sizeBytes = sizeBytes,
                            )
                        )
                        navController.navigate("stream/${Uri.encode(streamId)}")
                    },
                )
            }
            composable(TopTab.Downloads.route) {
                DownloadsScreen(
                    onPlayMedia = { mediaKey ->
                        navController.navigate("player/${Uri.encode(mediaKey)}")
                    },
                )
            }
            composable(TopTab.Servers.route) {
                ServersScreen()
            }
            composable(
                route = "player/{mediaKey}",
                arguments = listOf(navArgument("mediaKey") { type = NavType.StringType }),
            ) { backStack ->
                val encoded = backStack.arguments?.getString("mediaKey").orEmpty()
                PlayerScreen(
                    mediaKey = Uri.decode(encoded),
                    streamId = null,
                    onBack = { navController.popBackStack() },
                )
            }
            composable(
                route = "stream/{streamId}",
                arguments = listOf(navArgument("streamId") { type = NavType.StringType }),
            ) { backStack ->
                val encoded = backStack.arguments?.getString("streamId").orEmpty()
                PlayerScreen(
                    mediaKey = null,
                    streamId = Uri.decode(encoded),
                    onBack = { navController.popBackStack() },
                )
            }
        }
    }
}
