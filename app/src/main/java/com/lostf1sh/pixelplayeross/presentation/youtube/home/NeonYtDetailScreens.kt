package com.lostf1sh.pixelplayeross.presentation.youtube.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.youtube.innertube.AlbumPage
import com.lostf1sh.pixelplayeross.data.youtube.innertube.ArtistPage
import com.lostf1sh.pixelplayeross.data.youtube.innertube.BrowsePage
import com.lostf1sh.pixelplayeross.data.youtube.innertube.YtArtwork

@Composable
private fun NeonYtTopBar(title: String, onBack: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.neon_home_back))
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun <T> NeonYtPageHost(
    state: NeonYtPageState<T>,
    title: String,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    topPadding: Dp,
    content: @Composable (T) -> Unit,
) {
    Column(Modifier.fillMaxSize().padding(top = topPadding)) {
        NeonYtTopBar(title, onBack)
        when (state) {
            NeonYtPageState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            is NeonYtPageState.Error -> NeonYtErrorState(
                title = stringResource(R.string.neon_home_page_failed),
                detail = state.message,
                onRetry = onRetry
            )

            is NeonYtPageState.Ready -> content(state.value)
        }
    }
}

/** A YouTube Music artist page: header, then the shelves the browse response carries (songs, albums, singles, related artists). */
@Composable
internal fun NeonYtArtistScreen(
    state: NeonYtPageState<ArtistPage>,
    actions: NeonYtActions,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    topPadding: Dp,
    bottomPadding: Dp,
) {
    val name = (state as? NeonYtPageState.Ready)?.value?.artist?.title.orEmpty()
    NeonYtPageHost(state, name, onBack, onRetry, topPadding) { page ->
        LazyColumn(
            contentPadding = PaddingValues(bottom = bottomPadding),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            item(key = "header") {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    AsyncImage(
                        model = YtArtwork.sized(page.artist.thumbnail, 544),
                        contentDescription = null,
                        modifier = Modifier
                            .size(140.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentScale = ContentScale.Crop
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(page.artist.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    page.subscriberCountText?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    page.description?.takeIf { it.isNotBlank() }?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            items(page.sections) { section ->
                NeonYtSection(section, actions, songsAsList = true)
            }
        }
    }
}

/** A YouTube Music album page: cover, artists, play button, track list and the shelves below it. */
@Composable
internal fun NeonYtAlbumScreen(
    state: NeonYtPageState<AlbumPage>,
    actions: NeonYtActions,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    topPadding: Dp,
    bottomPadding: Dp,
) {
    val title = (state as? NeonYtPageState.Ready)?.value?.album?.title.orEmpty()
    NeonYtPageHost(state, title, onBack, onRetry, topPadding) { page ->
        LazyColumn(
            contentPadding = PaddingValues(bottom = bottomPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "header") {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    AsyncImage(
                        model = YtArtwork.sized(page.album.thumbnail, 544),
                        contentDescription = null,
                        modifier = Modifier
                            .size(200.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentScale = ContentScale.Crop
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(page.album.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Row {
                        page.album.artists.forEachIndexed { index, artist ->
                            if (index > 0) Text(", ", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = artist.name,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.clickable(enabled = artist.id != null) { artist.id?.let(actions::onArtist) }
                            )
                        }
                    }
                    val meta = listOfNotNull(page.type, page.album.year?.toString()).joinToString(" • ")
                    if (meta.isNotBlank()) {
                        Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (page.songs.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { actions.onSong(page.songs.first(), page.songs, page.album.title) }) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.neon_home_play))
                        }
                    }
                }
            }
            itemsIndexed(page.songs) { index, song ->
                NeonYtSongRow(
                    song = song,
                    onClick = { actions.onSong(song, page.songs, page.album.title) },
                    index = index + 1,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
            }
            items(page.sections) { section ->
                NeonYtSection(section, actions, songsAsList = false)
            }
        }
    }
}

/** A generic browse page: a mood or genre category, a "more" link, charts. */
@Composable
internal fun NeonYtBrowseScreen(
    state: NeonYtPageState<BrowsePage>,
    fallbackTitle: String,
    actions: NeonYtActions,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    topPadding: Dp,
    bottomPadding: Dp,
) {
    val title = (state as? NeonYtPageState.Ready)?.value?.title?.takeIf { it.isNotBlank() } ?: fallbackTitle
    NeonYtPageHost(state, title, onBack, onRetry, topPadding) { page ->
        LazyColumn(
            contentPadding = PaddingValues(bottom = bottomPadding),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            items(page.sections) { section ->
                NeonYtSection(section, actions, songsAsList = true)
            }
        }
    }
}
