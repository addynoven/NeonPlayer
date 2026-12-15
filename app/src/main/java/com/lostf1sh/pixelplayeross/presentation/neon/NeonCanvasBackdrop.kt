package com.lostf1sh.pixelplayeross.presentation.neon

import android.content.Context
import android.net.ConnectivityManager
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.canvas.CanvasMedia
import com.lostf1sh.pixelplayeross.data.canvas.CanvasRepository
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.neon.NeonContentSettings
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class NeonCanvasViewModel @Inject constructor(
    private val repository: CanvasRepository,
    @ApplicationContext private val context: Context
) : ViewModel() {
    /** The clip and the song id it was found for, so a stale clip never shows under the next song. */
    private val _canvas = MutableStateFlow<Pair<String, CanvasMedia>?>(null)
    val canvas: StateFlow<Pair<String, CanvasMedia>?> = _canvas.asStateFlow()
    private var job: Job? = null
    private var loadedFor: String? = null

    init {
        NeonContentSettings.init(context)
    }

    fun load(song: Song) {
        if (loadedFor == song.id) return
        loadedFor = song.id
        job?.cancel()
        _canvas.value = null
        // Streaming a looping video on mobile data would be a surprise bill, so Canvas is Wi-Fi only.
        if (isMetered()) return
        job = viewModelScope.launch {
            repository.canvasFor(song)?.let { _canvas.value = song.id to it }
        }
    }

    private fun isMetered(): Boolean =
        (context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager)?.isActiveNetworkMetered ?: true
}

/**
 * Looping artwork video behind the full player. Draws nothing unless the setting is on, the sheet is
 * expanded and a clip was found. Hooked into `FullPlayerContent` with one line.
 */
@Composable
fun NeonCanvasBackdrop(song: Song?, active: Boolean, modifier: Modifier = Modifier) {
    val vm: NeonCanvasViewModel = hiltViewModel()
    val enabled by NeonContentSettings.canvasEnabled.collectAsState()
    val canvas by vm.canvas.collectAsState()
    LaunchedEffect(song?.id, enabled, active) {
        if (enabled && active && song != null) vm.load(song)
    }
    val media = canvas?.takeIf { enabled && active && it.first == song?.id }?.second ?: return
    CanvasVideo(media, modifier)
}

@OptIn(UnstableApi::class)
@Composable
private fun CanvasVideo(media: CanvasMedia, modifier: Modifier) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var firstFrame by remember(media.url) { mutableStateOf(false) }
    val alpha by animateFloatAsState(if (firstFrame) 1f else 0f, tween(600), label = "canvasFade")

    val player = remember {
        ExoPlayer.Builder(context).build().apply {
            volume = 0f
            repeatMode = Player.REPEAT_MODE_ALL
            // Canvas must never grab audio focus or fight the music player.
            setAudioAttributes(androidx.media3.common.AudioAttributes.DEFAULT, false)
        }
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                firstFrame = true
            }
        }
        player.addListener(listener)
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> player.play()
                Lifecycle.Event.ON_PAUSE -> player.pause()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            player.removeListener(listener)
            player.release()
        }
    }
    LaunchedEffect(media.url) {
        player.setMediaItem(MediaItem.fromUri(media.url))
        player.prepare()
        player.playWhenReady = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
    }

    Box(modifier.fillMaxSize().alpha(alpha)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                (android.view.LayoutInflater.from(ctx).inflate(R.layout.neon_canvas_player_view, null) as PlayerView).also {
                    it.player = player
                }
            },
            update = { it.player = player }
        )
        // Keeps the controls and lyrics readable over bright clips.
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.35f), Color.Black.copy(alpha = 0.6f)))
            )
        )
    }
}
