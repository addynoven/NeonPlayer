package com.lostf1sh.pixelplayeross.presentation.neon.shelves

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lostf1sh.pixelplayeross.data.DailyMixManager
import com.lostf1sh.pixelplayeross.data.repository.MusicRepository
import com.lostf1sh.pixelplayeross.data.shelves.LocalHomeShelves
import com.lostf1sh.pixelplayeross.data.shelves.LocalHomeShelvesResult
import com.lostf1sh.pixelplayeross.data.shelves.ShelfPlay
import com.lostf1sh.pixelplayeross.data.stats.PlaybackStatsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.random.Random

/** Feeds the local Home shelves (Keep listening, Quick picks, Forgotten favorites). */
@OptIn(FlowPreview::class)
@HiltViewModel
class NeonLocalShelvesViewModel @Inject constructor(
    private val playbackStats: PlaybackStatsRepository,
    private val dailyMixManager: DailyMixManager,
    private val musicRepository: MusicRepository
) : ViewModel() {

    private val _shelves = MutableStateFlow(LocalHomeShelvesResult(emptyList(), emptyList(), emptyList()))
    val shelves: StateFlow<LocalHomeShelvesResult> = _shelves.asStateFlow()

    // One shuffle seed per ViewModel, so Quick picks keep their order while Home is open.
    private val shuffleSeed = Random.nextInt()

    init {
        viewModelScope.launch {
            playbackStats.refreshFlow.debounce(1_500L).collect { reload() }
        }
    }

    private suspend fun reload() {
        val result = withContext(Dispatchers.Default) {
            runCatching {
                val plays = playbackStats.exportEventsForBackup()
                    .map { ShelfPlay(it.songId, it.timestamp, it.durationMs) }
                if (plays.isEmpty()) return@runCatching null
                val songs = musicRepository.getAllSongsOnce()
                val totals = dailyMixManager.getAllEngagementStats()
                    .mapValues { it.value.totalPlayDurationMs }
                LocalHomeShelves.build(plays, songs, totals, System.currentTimeMillis(), Random(shuffleSeed))
            }.getOrNull()
        }
        _shelves.value = result ?: LocalHomeShelvesResult(emptyList(), emptyList(), emptyList())
    }
}
