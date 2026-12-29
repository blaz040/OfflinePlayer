package com.offlineplayer

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import com.offlineplayer.core.sync.SyncScheduler
import com.offlineplayer.ui.navigation.LaunchAction
import com.offlineplayer.ui.navigation.OfflinePlayerApp
import com.offlineplayer.ui.player.StreamRequestStore
import com.offlineplayer.ui.theme.OfflinePlayerTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.MutableStateFlow
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var streamRequestStore: StreamRequestStore

    private val launchAction = MutableStateFlow<LaunchAction?>(null)

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* Optional for sync progress */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        handleIntent(intent)
        setContent {
            OfflinePlayerTheme {
                val pendingAction by launchAction.collectAsState()
                OfflinePlayerApp(
                    streamRequestStore = streamRequestStore,
                    launchAction = pendingAction,
                    onLaunchActionHandled = { launchAction.value = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        val playMediaKey = intent.getStringExtra(SyncScheduler.EXTRA_PLAY_MEDIA_KEY)
        if (!playMediaKey.isNullOrBlank()) {
            launchAction.value = LaunchAction.PlayOffline(playMediaKey)
            return
        }
        val targetTab = intent.getStringExtra(SyncScheduler.EXTRA_TARGET_TAB)
        if (!targetTab.isNullOrBlank()) {
            launchAction.value = LaunchAction.OpenTab(targetTab)
        }
    }
}
