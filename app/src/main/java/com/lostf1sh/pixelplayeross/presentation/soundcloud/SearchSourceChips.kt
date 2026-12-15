package com.lostf1sh.pixelplayeross.presentation.soundcloud

import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.soundcloud.SearchSourceFilter
import com.lostf1sh.pixelplayeross.presentation.viewmodel.PlayerViewModel

/** Three chips (All sources / YouTube / SoundCloud) that narrow the remote half of search results. */
@Composable
fun SearchSourceChips(playerViewModel: PlayerViewModel) {
    val current by playerViewModel.searchSourceFilter.collectAsState()
    SearchSourceFilter.entries.forEach { filter ->
        FilterChip(
            selected = filter == current,
            onClick = { playerViewModel.setSearchSourceFilter(filter) },
            label = {
                Text(
                    stringResource(
                        when (filter) {
                            SearchSourceFilter.ALL -> R.string.search_source_all
                            SearchSourceFilter.YOUTUBE -> R.string.source_youtube
                            SearchSourceFilter.SOUNDCLOUD -> R.string.source_soundcloud
                        }
                    )
                )
            }
        )
    }
}
