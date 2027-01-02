package com.offlineplayer.ui.player

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.util.Rational
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import com.offlineplayer.core.player.OfflinePlayerFactory
import com.offlineplayer.core.player.PlayerTrackHelper
import com.offlineplayer.ui.common.openInExternalPlayer
import kotlinx.coroutines.delay

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    mediaKey: String?,
    streamId: String?,
    onBack: () -> Unit,
    viewModel: PlayerViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val media by viewModel.media.collectAsState()
    val remoteTarget by viewModel.remoteTarget.collectAsState()
    val error by viewModel.error.collectAsState()

    var showAudioDialog by remember { mutableStateOf(false) }
    var showSubtitleDialog by remember { mutableStateOf(false) }
    var showSpeedDialog by remember { mutableStateOf(false) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }

    val exoPlayer = remember(context) { OfflinePlayerFactory.create(context) }

    LaunchedEffect(mediaKey, streamId) {
        when {
            !mediaKey.isNullOrBlank() -> viewModel.loadOffline(mediaKey)
            !streamId.isNullOrBlank() -> viewModel.loadRemoteStream(streamId)
        }
    }

    LaunchedEffect(media?.mediaKey) {
        val item = media ?: return@LaunchedEffect
        exoPlayer.setMediaItem(OfflinePlayerFactory.buildMediaItem(item))
        exoPlayer.prepare()
        if (item.positionMs > 0L) {
            exoPlayer.seekTo(item.positionMs)
        }
        exoPlayer.playWhenReady = true
    }

    LaunchedEffect(remoteTarget?.remotePath) {
        val target = remoteTarget ?: return@LaunchedEffect
        val source = OfflinePlayerFactory.buildRemoteMediaSource(
            provider = target.provider,
            remotePath = target.remotePath,
            sizeBytes = target.sizeBytes,
            title = target.title,
        )
        exoPlayer.setMediaSource(source)
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
    }

    LaunchedEffect(exoPlayer, mediaKey) {
        val key = mediaKey ?: return@LaunchedEffect
        while (true) {
            delay(5_000L)
            if (exoPlayer.duration > 0L && exoPlayer.isPlaying) {
                viewModel.saveProgress(key, exoPlayer.currentPosition, exoPlayer.duration)
            }
        }
    }

    DisposableEffect(exoPlayer, lifecycleOwner, activity) {
        val window = activity?.window
        val insetsController = window?.let { WindowCompat.getInsetsController(it, view) }
        insetsController?.let {
            it.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            it.hide(WindowInsetsCompat.Type.systemBars())
        }

        val playerListener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                view.keepScreenOn = isPlaying
            }
        }
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                val inPip = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && activity?.isInPictureInPictureMode == true
                if (!inPip) {
                    exoPlayer.pause()
                    if (!mediaKey.isNullOrBlank() && exoPlayer.duration > 0L) {
                        viewModel.saveProgress(mediaKey, exoPlayer.currentPosition, exoPlayer.duration)
                    }
                }
            }
        }

        exoPlayer.addListener(playerListener)
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)
        onDispose {
            view.keepScreenOn = false
            insetsController?.show(WindowInsetsCompat.Type.systemBars())
            if (!mediaKey.isNullOrBlank() && exoPlayer.duration > 0L) {
                viewModel.saveProgress(mediaKey, exoPlayer.currentPosition, exoPlayer.duration)
            }
            lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
            exoPlayer.removeListener(playerListener)
            exoPlayer.release()
        }
    }

    val isInPip = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && activity?.isInPictureInPictureMode == true
    val title = media?.displayTitle ?: remoteTarget?.title ?: error ?: "Loading..."

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = !isInPip
                }
            },
            update = { pv -> pv.useController = !isInPip },
            modifier = Modifier.fillMaxSize(),
        )

        if (!isInPip) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                }
                Text(
                    title,
                    color = Color.White,
                    modifier = Modifier.weight(1f),
                )
                media?.let { local ->
                    IconButton(onClick = { openInExternalPlayer(context, local.localFilePath) }) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "Open externally", tint = Color.White)
                    }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && activity != null) {
                    IconButton(onClick = {
                        val params = PictureInPictureParams.Builder()
                            .setAspectRatio(Rational(16, 9))
                            .build()
                        runCatching { activity.enterPictureInPictureMode(params) }
                    }) {
                        Icon(Icons.Default.PictureInPictureAlt, contentDescription = "Picture in picture", tint = Color.White)
                    }
                }
                IconButton(onClick = { showSpeedDialog = true }) {
                    Icon(Icons.Default.Speed, contentDescription = "Speed", tint = Color.White)
                }
                IconButton(onClick = { showAudioDialog = true }) {
                    Icon(Icons.Default.Audiotrack, contentDescription = "Audio track", tint = Color.White)
                }
                IconButton(onClick = { showSubtitleDialog = true }) {
                    Icon(Icons.Default.Subtitles, contentDescription = "Subtitles", tint = Color.White)
                }
            }
        }
    }

    if (showAudioDialog) {
        val options = remember(exoPlayer.currentTracks) {
            PlayerTrackHelper.extractTracks(exoPlayer, C.TRACK_TYPE_AUDIO)
        }
        AlertDialog(
            onDismissRequest = { showAudioDialog = false },
            title = { Text("Audio Track") },
            text = {
                Column {
                    options.forEach { opt ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    PlayerTrackHelper.selectTrack(exoPlayer, C.TRACK_TYPE_AUDIO, opt)
                                    showAudioDialog = false
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = opt.selected, onClick = {
                                PlayerTrackHelper.selectTrack(exoPlayer, C.TRACK_TYPE_AUDIO, opt)
                                showAudioDialog = false
                            })
                            Text(opt.label)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showAudioDialog = false }) { Text("Close") } },
        )
    }

    if (showSubtitleDialog) {
        val options = remember(exoPlayer.currentTracks) {
            PlayerTrackHelper.extractTracks(exoPlayer, C.TRACK_TYPE_TEXT)
        }
        AlertDialog(
            onDismissRequest = { showSubtitleDialog = false },
            title = { Text("Subtitles") },
            text = {
                Column {
                    options.forEach { opt ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    PlayerTrackHelper.selectTrack(exoPlayer, C.TRACK_TYPE_TEXT, opt)
                                    showSubtitleDialog = false
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = opt.selected, onClick = {
                                PlayerTrackHelper.selectTrack(exoPlayer, C.TRACK_TYPE_TEXT, opt)
                                showSubtitleDialog = false
                            })
                            Text(opt.label)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSubtitleDialog = false }) { Text("Close") } },
        )
    }

    if (showSpeedDialog) {
        val speeds = listOf(0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
        AlertDialog(
            onDismissRequest = { showSpeedDialog = false },
            title = { Text("Playback Speed") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    speeds.forEach { s ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    playbackSpeed = s
                                    exoPlayer.setPlaybackSpeed(s)
                                    showSpeedDialog = false
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = playbackSpeed == s, onClick = {
                                playbackSpeed = s
                                exoPlayer.setPlaybackSpeed(s)
                                showSpeedDialog = false
                            })
                            Text("${s}x")
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSpeedDialog = false }) { Text("Close") } },
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
