package com.lostf1sh.pixelplayeross.presentation.youtube.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.youtube.innertube.AlbumItem
import com.lostf1sh.pixelplayeross.data.youtube.innertube.ArtistItem
import com.lostf1sh.pixelplayeross.data.youtube.innertube.BrowseLink
import com.lostf1sh.pixelplayeross.data.youtube.innertube.EpisodeItem
import com.lostf1sh.pixelplayeross.data.youtube.innertube.PlaylistItem
import com.lostf1sh.pixelplayeross.data.youtube.innertube.PodcastItem
import com.lostf1sh.pixelplayeross.data.youtube.innertube.Section
import com.lostf1sh.pixelplayeross.data.youtube.innertube.SongItem
import com.lostf1sh.pixelplayeross.data.youtube.innertube.YTItem
import com.lostf1sh.pixelplayeross.data.youtube.innertube.YtArtwork

/** What a tap on a card does. The host turns these into playback or an in-place page. */
interface NeonYtActions {
    fun onSong(song: SongItem, queue: List<SongItem>, queueName: String)
    fun onAlbum(browseId: String)
    fun onArtist(browseId: String)
    fun onPlaylist(playlistId: String, title: String)
    fun onBrowse(link: BrowseLink)
}

internal fun NeonYtActions.onItem(item: YTItem, siblings: List<YTItem>, queueName: String) {
    when (item) {
        is SongItem -> onSong(item, siblings.filterIsInstance<SongItem>(), queueName)
        is AlbumItem -> onAlbum(item.id)
        is ArtistItem -> if (item.id.isNotBlank()) onArtist(item.id)
        is PlaylistItem -> onPlaylist(item.playlistId, item.title)
        is BrowseLink -> onBrowse(item)
        is EpisodeItem, is PodcastItem -> Unit
    }
}

internal fun YTItem.subtitleText(): String? = when (this) {
    is SongItem -> artists.joinToString(", ") { it.name }.takeIf { it.isNotBlank() }
    is AlbumItem -> (artists.joinToString(", ") { it.name } + (year?.let { " • $it" } ?: "")).trim(' ', '•').takeIf { it.isNotBlank() }
    is ArtistItem -> subtitle
    is PlaylistItem -> author?.name ?: subtitle
    is EpisodeItem -> author?.name
    is PodcastItem -> author?.name
    is BrowseLink -> null
}

/** A square card (round for artists) with the title and subtitle under it. */
@Composable
internal fun NeonYtCard(item: YTItem, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = if (item is ArtistItem) CircleShape else RoundedCornerShape(12.dp)
    Column(
        modifier = modifier
            .width(140.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        horizontalAlignment = if (item is ArtistItem) Alignment.CenterHorizontally else Alignment.Start
    ) {
        AsyncImage(
            model = YtArtwork.sized(item.thumbnail, 544),
            contentDescription = null,
            modifier = Modifier
                .size(140.dp)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentScale = ContentScale.Crop
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = item.title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        item.subtitleText()?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** A song row: cover, title, artists. Used for quick picks and for song lists on artist and album pages. */
@Composable
internal fun NeonYtSongRow(
    song: SongItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    index: Int? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (index != null) {
            Text(
                text = index.toString(),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(28.dp)
            )
        } else {
            AsyncImage(
                model = YtArtwork.sized(song.thumbnail, 226),
                contentDescription = null,
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentScale = ContentScale.Crop
            )
            Spacer(Modifier.width(12.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = song.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            song.subtitleText()?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        song.durationSeconds?.let {
            Text(
                text = "%d:%02d".format(it / 60, it % 60),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
internal fun NeonYtSectionHeader(title: String, onMore: (() -> Unit)? = null, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (onMore != null) {
            TextButton(onClick = onMore) { Text(stringResource(R.string.neon_home_more)) }
        }
    }
}

/** A titled shelf of cards. */
@Composable
internal fun NeonYtShelf(
    title: String,
    items: List<YTItem>,
    actions: NeonYtActions,
    onMore: (() -> Unit)? = null,
) {
    if (items.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        NeonYtSectionHeader(title, onMore)
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(items) { item ->
                NeonYtCard(item = item, onClick = { actions.onItem(item, items, title) })
            }
        }
    }
}

/** Quick picks: columns of four song rows that scroll sideways. */
@Composable
internal fun NeonYtSongColumns(title: String, songs: List<SongItem>, actions: NeonYtActions) {
    if (songs.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        NeonYtSectionHeader(title)
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(songs.chunked(4)) { column ->
                Column(modifier = Modifier.width(320.dp)) {
                    column.forEach { song ->
                        NeonYtSongRow(song = song, onClick = { actions.onSong(song, songs, title) })
                    }
                }
            }
        }
    }
}

/** Mood and genre buttons in three rows, each with the colour stripe YouTube sends. */
@Composable
internal fun NeonYtMoodGrid(title: String, links: List<BrowseLink>, actions: NeonYtActions) {
    if (links.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        NeonYtSectionHeader(title)
        LazyHorizontalGrid(
            rows = GridCells.Fixed(3),
            modifier = Modifier
                .fillMaxWidth()
                .height(3 * 52.dp + 2 * 8.dp),
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(links) { link ->
                NeonYtMoodButton(link = link, onClick = { actions.onBrowse(link) })
            }
        }
    }
}

@Composable
private fun NeonYtMoodButton(link: BrowseLink, onClick: () -> Unit) {
    val stripe = link.color?.let { Color(it) } ?: MaterialTheme.colorScheme.primary
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .width(160.dp)
            .height(52.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .width(6.dp)
                    .height(52.dp)
                    .background(stripe)
            )
            Text(
                text = link.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 12.dp)
            )
        }
    }
}

/** One shelf of an artist, album or browse page: songs as rows, moods as a grid, anything else as cards. */
@Composable
internal fun NeonYtSection(section: Section, actions: NeonYtActions, songsAsList: Boolean) {
    val title = section.title.orEmpty()
    val onMore = section.more?.let { link -> { actions.onBrowse(link) } }
    when {
        section.items.isNotEmpty() && section.items.all { it is BrowseLink } ->
            NeonYtMoodGrid(title, section.items.filterIsInstance<BrowseLink>(), actions)

        songsAsList && section.items.isNotEmpty() && section.items.all { it is SongItem } -> {
            val songs = section.items.filterIsInstance<SongItem>()
            Column {
                if (title.isNotBlank()) NeonYtSectionHeader(title, onMore)
                songs.forEach { song ->
                    NeonYtSongRow(
                        song = song,
                        onClick = { actions.onSong(song, songs, title) },
                        modifier = Modifier.padding(horizontal = 8.dp)
                    )
                }
            }
        }

        else -> NeonYtShelf(title, section.items, actions, onMore)
    }
}
