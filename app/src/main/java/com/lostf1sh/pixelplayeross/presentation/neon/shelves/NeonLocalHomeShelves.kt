package com.lostf1sh.pixelplayeross.presentation.neon.shelves

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.size.Size
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.presentation.components.SmartImage
import com.lostf1sh.pixelplayeross.presentation.viewmodel.PlayerViewModel

private val ShelfCardWidth = 148.dp

/** Local Home shelves ported from Metrolist: Keep listening, Quick picks, Forgotten favorites. */
@Composable
fun NeonLocalHomeShelves(
    playerViewModel: PlayerViewModel,
    currentSongId: String?,
    modifier: Modifier = Modifier,
    viewModel: NeonLocalShelvesViewModel = hiltViewModel()
) {
    val shelves by viewModel.shelves.collectAsStateWithLifecycle()
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        NeonSongShelf(R.string.neon_shelf_keep_listening, shelves.keepListening, currentSongId, playerViewModel)
        NeonSongShelf(R.string.neon_shelf_quick_picks, shelves.quickPicks, currentSongId, playerViewModel)
        NeonSongShelf(R.string.neon_shelf_forgotten_favorites, shelves.forgottenFavorites, currentSongId, playerViewModel)
    }
}

@Composable
private fun NeonSongShelf(
    titleRes: Int,
    songs: List<Song>,
    currentSongId: String?,
    playerViewModel: PlayerViewModel
) {
    if (songs.isEmpty()) return
    val queueName = stringResource(titleRes)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = queueName,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 20.dp)
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(songs, key = { it.id }) { song ->
                NeonShelfCard(
                    song = song,
                    isCurrent = song.id == currentSongId,
                    onClick = { playerViewModel.showAndPlaySong(song, songs, queueName) }
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NeonShelfCard(song: Song, isCurrent: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Card(
        modifier = Modifier
            .width(ShelfCardWidth)
            .clip(shape)
            .combinedClickable(onClick = onClick),
        shape = shape,
        colors = CardDefaults.cardColors(
            containerColor = if (isCurrent) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(modifier = Modifier.padding(8.dp)) {
            SmartImage(
                model = song.albumArtUriString,
                contentDescription = stringResource(R.string.cd_album_art_for_title, song.title),
                targetSize = Size(256, 256),
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(ShelfCardWidth - 16.dp).clip(RoundedCornerShape(12.dp))
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = song.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = song.displayArtist,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
