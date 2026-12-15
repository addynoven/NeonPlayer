package com.lostf1sh.pixelplayeross.presentation.youtube.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lostf1sh.pixelplayeross.data.youtube.YouTubeMusicRepository
import com.lostf1sh.pixelplayeross.data.youtube.innertube.AlbumPage
import com.lostf1sh.pixelplayeross.data.youtube.innertube.ArtistPage
import com.lostf1sh.pixelplayeross.data.youtube.innertube.BrowseLink
import com.lostf1sh.pixelplayeross.data.youtube.innertube.BrowsePage
import com.lostf1sh.pixelplayeross.data.youtube.innertube.SongItem
import com.lostf1sh.pixelplayeross.data.youtube.innertube.YtHomeFeed
import com.lostf1sh.pixelplayeross.data.youtube.innertube.YtMusicHomeRepository
import com.lostf1sh.pixelplayeross.data.youtube.innertube.YtPersonalRows
import com.lostf1sh.pixelplayeross.data.youtube.innertube.toLibrarySong
import com.lostf1sh.pixelplayeross.data.youtube.innertube.withPersonal
import com.lostf1sh.pixelplayeross.presentation.viewmodel.PlayerViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

data class NeonOnlineHomeState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val isLoadingMore: Boolean = false,
    val error: String? = null,
    val feed: YtHomeFeed = YtHomeFeed(),
    val personal: YtPersonalRows = YtPersonalRows(),
    val selectedChip: BrowseLink? = null,
    /** True when the shelves shown belong to [selectedChip] instead of the main page. */
    val chipFeed: YtHomeFeed? = null,
) {
    /** What the screen lists: the chip's page when a chip is selected, else the main page with the personal rows. */
    val shown: YtHomeFeed
        get() = chipFeed ?: feed.withPersonal(personal)
}

sealed interface NeonYtPageState<out T> {
    data object Loading : NeonYtPageState<Nothing>
    data class Error(val message: String) : NeonYtPageState<Nothing>
    data class Ready<T>(val value: T) : NeonYtPageState<T>
}

@HiltViewModel
class NeonOnlineHomeViewModel @Inject constructor(
    private val repository: YtMusicHomeRepository,
    private val youTube: YouTubeMusicRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(NeonOnlineHomeState())
    val state: StateFlow<NeonOnlineHomeState> = _state.asStateFlow()

    private val _artist = MutableStateFlow<NeonYtPageState<ArtistPage>>(NeonYtPageState.Loading)
    val artist: StateFlow<NeonYtPageState<ArtistPage>> = _artist.asStateFlow()

    private val _album = MutableStateFlow<NeonYtPageState<AlbumPage>>(NeonYtPageState.Loading)
    val album: StateFlow<NeonYtPageState<AlbumPage>> = _album.asStateFlow()

    private val _browse = MutableStateFlow<NeonYtPageState<BrowsePage>>(NeonYtPageState.Loading)
    val browse: StateFlow<NeonYtPageState<BrowsePage>> = _browse.asStateFlow()

    private var loadJob: Job? = null
    private var started = false

    fun start() {
        if (started) return
        started = true
        load(refresh = false)
    }

    fun refresh() = load(refresh = true)

    private fun load(refresh: Boolean) {
        loadJob?.cancel()
        _state.update { it.copy(isLoading = !refresh && it.feed.isEmpty, isRefreshing = refresh, error = null, selectedChip = null, chipFeed = null) }
        loadJob = viewModelScope.launch {
            try {
                val feed = repository.loadHome()
                _state.update { it.copy(isLoading = false, isRefreshing = false, feed = feed) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Online Home failed")
                _state.update { it.copy(isLoading = false, isRefreshing = false, error = e.localizedMessage ?: "YouTube Music Home failed") }
                return@launch
            }
            // The listener's own rows arrive after the page so the page is never held back by them.
            try {
                val personal = repository.personalRows()
                _state.update { it.copy(personal = personal) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Personal Home rows failed")
            }
        }
    }

    fun loadMore() {
        val current = _state.value
        val feed = current.chipFeed ?: current.feed
        if (current.isLoadingMore || feed.continuation == null) return
        _state.update { it.copy(isLoadingMore = true) }
        viewModelScope.launch {
            try {
                val next = repository.loadMore(feed)
                _state.update {
                    if (it.chipFeed != null) it.copy(isLoadingMore = false, chipFeed = next) else it.copy(isLoadingMore = false, feed = next)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "More Home shelves failed")
                // Drop the token so a failing continuation does not retry on every scroll.
                _state.update {
                    if (it.chipFeed != null) it.copy(isLoadingMore = false, chipFeed = feed.copy(continuation = null))
                    else it.copy(isLoadingMore = false, feed = feed.copy(continuation = null))
                }
            }
        }
    }

    /** Selecting the selected chip again returns to the main page. */
    fun selectChip(chip: BrowseLink) {
        if (_state.value.selectedChip == chip) {
            _state.update { it.copy(selectedChip = null, chipFeed = null) }
            return
        }
        _state.update { it.copy(selectedChip = chip, chipFeed = YtHomeFeed(), isLoadingMore = true) }
        viewModelScope.launch {
            try {
                val feed = repository.loadChip(chip)
                _state.update { if (it.selectedChip == chip) it.copy(isLoadingMore = false, chipFeed = feed) else it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Home chip failed")
                _state.update { if (it.selectedChip == chip) it.copy(isLoadingMore = false, selectedChip = null, chipFeed = null) else it }
            }
        }
    }

    fun openArtist(browseId: String) {
        _artist.value = NeonYtPageState.Loading
        viewModelScope.launch {
            _artist.value = try {
                repository.artist(browseId)?.let { NeonYtPageState.Ready(it) } ?: NeonYtPageState.Error("Artist not found")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                NeonYtPageState.Error(e.localizedMessage ?: "Artist failed to load")
            }
        }
    }

    fun openAlbum(browseId: String) {
        _album.value = NeonYtPageState.Loading
        viewModelScope.launch {
            _album.value = try {
                repository.album(browseId)?.let { NeonYtPageState.Ready(it) } ?: NeonYtPageState.Error("Album not found")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                NeonYtPageState.Error(e.localizedMessage ?: "Album failed to load")
            }
        }
    }

    fun openBrowse(browseId: String, params: String?) {
        _browse.value = NeonYtPageState.Loading
        viewModelScope.launch {
            _browse.value = try {
                NeonYtPageState.Ready(repository.browse(browseId, params))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                NeonYtPageState.Error(e.localizedMessage ?: "Page failed to load")
            }
        }
    }

    /** Plays [tapped] through the existing YouTube path, with [songs] as the queue. */
    fun play(songs: List<SongItem>, tapped: SongItem, queueName: String, player: PlayerViewModel) {
        viewModelScope.launch {
            val queue = songs.ifEmpty { listOf(tapped) }.map { it.toLibrarySong() }
            val start = tapped.toLibrarySong()
            // Same as the YouTube dashboard: save the tapped song so it has a library row, play regardless.
            youTube.saveSongsToLibrary(listOf(start)).onFailure { Timber.e(it, "Failed to save YouTube track to library") }
            val startInQueue = queue.firstOrNull { it.id == start.id } ?: start
            player.playSongs(if (startInQueue in queue) queue else listOf(start), startInQueue, queueName)
        }
    }
}
