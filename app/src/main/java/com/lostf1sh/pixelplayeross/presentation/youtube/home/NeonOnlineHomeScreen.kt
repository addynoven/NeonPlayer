package com.lostf1sh.pixelplayeross.presentation.youtube.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.youtube.innertube.YtHomeFeed
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * The online Home: Metrolist's home rows (chips, quick picks, keep listening, new releases, charts,
 * community playlists, moods and genres, similar artists) in NeonPlayer's own Material 3 style.
 */
@Composable
internal fun NeonOnlineHomeScreen(
    state: NeonOnlineHomeState,
    actions: NeonYtActions,
    onRetry: () -> Unit,
    onOpenLibrary: () -> Unit,
    onSelectChip: (com.lostf1sh.pixelplayeross.data.youtube.innertube.BrowseLink) -> Unit,
    onLoadMore: () -> Unit,
    topPadding: Dp,
    bottomPadding: Dp,
    modifier: Modifier = Modifier,
) {
    val feed = state.shown
    when {
        state.isLoading -> Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        state.error != null && feed.isEmpty -> NeonYtErrorState(
            title = stringResource(R.string.neon_home_load_failed),
            detail = stringResource(R.string.neon_home_load_failed_hint),
            onRetry = onRetry,
            secondaryLabel = stringResource(R.string.neon_home_open_library),
            onSecondary = onOpenLibrary,
            modifier = modifier.padding(top = topPadding)
        )

        else -> {
            val listState = rememberLazyListState()
            LaunchedEffect(listState, feed.continuation) {
                snapshotFlow {
                    val info = listState.layoutInfo
                    (info.visibleItemsInfo.lastOrNull()?.index ?: 0) >= info.totalItemsCount - 3
                }.distinctUntilChanged().collect { nearEnd -> if (nearEnd) onLoadMore() }
            }
            LazyColumn(
                state = listState,
                modifier = modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = topPadding, bottom = bottomPadding),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                val chips = state.feed.chips
                if (chips.isNotEmpty()) {
                    item(key = "chips") {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(chips) { chip ->
                                FilterChip(
                                    selected = state.selectedChip == chip,
                                    onClick = { onSelectChip(chip) },
                                    label = { Text(chip.title) }
                                )
                            }
                        }
                    }
                }
                feedItems(feed, actions)
                if (state.isLoadingMore) {
                    item(key = "loading_more") {
                        Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.feedItems(feed: YtHomeFeed, actions: NeonYtActions) {
    if (feed.quickPicks.isNotEmpty()) item(key = "quick_picks") {
        NeonYtSongColumns(stringResource(R.string.neon_home_quick_picks), feed.quickPicks, actions)
    }
    if (feed.keepListening.isNotEmpty()) item(key = "keep_listening") {
        NeonYtShelf(stringResource(R.string.neon_home_keep_listening), feed.keepListening, actions)
    }
    if (feed.forgottenFavorites.isNotEmpty()) item(key = "forgotten") {
        NeonYtShelf(stringResource(R.string.neon_home_forgotten_favorites), feed.forgottenFavorites, actions)
    }
    items(feed.similar) { row ->
        NeonYtShelf(stringResource(R.string.neon_home_similar_to, row.artist.title), row.items, actions)
    }
    if (feed.newReleases.isNotEmpty()) item(key = "new_releases") {
        NeonYtShelf(stringResource(R.string.neon_home_new_releases), feed.newReleases, actions)
    }
    if (feed.charts.isNotEmpty()) item(key = "charts") {
        NeonYtShelf(stringResource(R.string.neon_home_charts), feed.charts, actions)
    }
    if (feed.albumCharts.isNotEmpty()) item(key = "album_charts") {
        NeonYtShelf(stringResource(R.string.neon_home_album_charts), feed.albumCharts, actions)
    }
    if (feed.communityPlaylists.isNotEmpty()) item(key = "community") {
        NeonYtShelf(stringResource(R.string.neon_home_community_playlists), feed.communityPlaylists, actions)
    }
    items(feed.sections) { section ->
        NeonYtSection(section, actions, songsAsList = false)
    }
    if (feed.moodsAndGenres.isNotEmpty()) item(key = "moods") {
        NeonYtMoodGrid(stringResource(R.string.neon_home_moods_genres), feed.moodsAndGenres, actions)
    }
}

@Composable
internal fun NeonYtErrorState(
    title: String,
    detail: String?,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        if (detail != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                detail,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
        Spacer(Modifier.height(16.dp))
        Button(onClick = onRetry) { Text(stringResource(R.string.neon_home_retry)) }
        if (secondaryLabel != null && onSecondary != null) {
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onSecondary) { Text(secondaryLabel) }
        }
    }
}
