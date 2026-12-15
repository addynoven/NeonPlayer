package com.lostf1sh.pixelplayeross.presentation.youtube.home

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.youtube.innertube.BrowseLink
import com.lostf1sh.pixelplayeross.data.youtube.innertube.NeonHomePrefs
import com.lostf1sh.pixelplayeross.data.youtube.innertube.SongItem
import com.lostf1sh.pixelplayeross.presentation.components.MiniPlayerHeight
import com.lostf1sh.pixelplayeross.presentation.navigation.Screen
import com.lostf1sh.pixelplayeross.presentation.viewmodel.PlayerViewModel
import kotlinx.coroutines.flow.map

private val ToggleHeight = 56.dp

/** True while the device has a network that reports internet access. */
@Composable
private fun rememberIsOnline(): Boolean {
    val context = LocalContext.current
    var online by remember { mutableStateOf(context.hasInternet()) }
    DisposableEffect(context) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { online = context.hasInternet() }
            override fun onLost(network: Network) { online = context.hasInternet() }
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) { online = context.hasInternet() }
        }
        runCatching { cm?.registerDefaultNetworkCallback(callback) }
        onDispose { runCatching { cm?.unregisterNetworkCallback(callback) } }
    }
    return online
}

private fun Context.hasInternet(): Boolean {
    val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
    val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
    return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
}

/** In-place pages opened from the online Home, kept as strings so they survive rotation. */
private object Dest {
    fun artist(id: String) = "artist|$id"
    fun album(id: String) = "album|$id"
    fun browse(id: String, params: String?, title: String) = "browse|$id|${params.orEmpty()}|$title"
}

/**
 * The single hook into Home. Shows the online YouTube Music Home when the device is online and the
 * listener has not chosen the library, and the unchanged local [localHome] otherwise. Artist and album
 * pages open inside this host, so no navigation graph entries are added.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NeonHomeHost(
    navController: NavController,
    bottomInset: Dp,
    playerViewModel: PlayerViewModel,
    localHome: @Composable () -> Unit,
) {
    val context = LocalContext.current
    remember(context) { NeonHomePrefs.init(context) }
    val preferOnline by NeonHomePrefs.online.collectAsState()
    val isConnected = rememberIsOnline()
    val showOnline = preferOnline && isConnected

    val viewModel: NeonOnlineHomeViewModel = hiltViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val artist by viewModel.artist.collectAsStateWithLifecycle()
    val album by viewModel.album.collectAsStateWithLifecycle()
    val browse by viewModel.browse.collectAsStateWithLifecycle()
    val stack = rememberSaveable(
        saver = listSaver<SnapshotStateList<String>, String>(save = { it.toList() }, restore = { it.toMutableStateList() })
    ) { mutableStateListOf<String>() }
    val currentSong by remember(playerViewModel.stablePlayerState) {
        playerViewModel.stablePlayerState.map { it.currentSong }
    }.collectAsStateWithLifecycle(initialValue = null)
    val bottomPadding = bottomInset + 38.dp + (if (currentSong != null) MiniPlayerHeight else 0.dp)

    LaunchedEffect(showOnline) { if (showOnline) viewModel.start() }

    fun push(dest: String) {
        stack.add(dest)
        val parts = dest.split('|', limit = 4)
        when (parts[0]) {
            "artist" -> viewModel.openArtist(parts[1])
            "album" -> viewModel.openAlbum(parts[1])
            "browse" -> viewModel.openBrowse(parts[1], parts[2].ifBlank { null })
        }
    }

    val actions = remember(viewModel, playerViewModel, navController) {
        object : NeonYtActions {
            override fun onSong(song: SongItem, queue: List<SongItem>, queueName: String) =
                viewModel.play(queue, song, queueName, playerViewModel)
            override fun onAlbum(browseId: String) = push(Dest.album(browseId))
            override fun onArtist(browseId: String) = push(Dest.artist(browseId))
            override fun onPlaylist(playlistId: String, title: String) {
                navController.navigate(Screen.YouTubePlaylistDetail.createRoute(playlistId, title))
            }
            override fun onBrowse(link: BrowseLink) = push(Dest.browse(link.id, link.params, link.title))
        }
    }

    BackHandler(enabled = showOnline && stack.isNotEmpty()) { stack.removeAt(stack.lastIndex) }

    Box(Modifier.fillMaxSize()) {
        if (showOnline) {
            val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
            val top = statusTop + ToggleHeight
            val current = stack.lastOrNull()?.split('|', limit = 4)
            when (current?.get(0)) {
                "artist" -> NeonYtArtistScreen(artist, actions, { stack.removeAt(stack.lastIndex) }, { viewModel.openArtist(current!![1]) }, top, bottomPadding)
                "album" -> NeonYtAlbumScreen(album, actions, { stack.removeAt(stack.lastIndex) }, { viewModel.openAlbum(current!![1]) }, top, bottomPadding)
                "browse" -> NeonYtBrowseScreen(
                    browse, current!!.getOrElse(3) { "" }, actions,
                    { stack.removeAt(stack.lastIndex) },
                    { viewModel.openBrowse(current!![1], current!![2].ifBlank { null }) },
                    top, bottomPadding
                )

                else -> NeonOnlineHomeScreen(
                    state = state,
                    actions = actions,
                    onRetry = viewModel::refresh,
                    onOpenLibrary = { NeonHomePrefs.setOnline(false) },
                    onSelectChip = viewModel::selectChip,
                    onLoadMore = viewModel::loadMore,
                    topPadding = top,
                    bottomPadding = bottomPadding,
                )
            }
        } else {
            localHome()
        }

        // One toggle for both Homes, pinned to the top. The refresh button only exists online.
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .windowInsetsPadding(WindowInsets.statusBars)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            SingleChoiceSegmentedButtonRow {
                SegmentedButton(
                    selected = showOnline,
                    onClick = { NeonHomePrefs.setOnline(true) },
                    enabled = isConnected,
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
                ) { Text(stringResource(R.string.neon_home_mode_online)) }
                SegmentedButton(
                    selected = !showOnline,
                    onClick = { NeonHomePrefs.setOnline(false) },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
                ) { Text(stringResource(R.string.neon_home_mode_library)) }
            }
            if (showOnline && stack.isEmpty()) {
                IconButton(onClick = viewModel::refresh) {
                    Icon(Icons.Rounded.Refresh, contentDescription = stringResource(R.string.neon_home_refresh))
                }
            }
        }
    }
}
