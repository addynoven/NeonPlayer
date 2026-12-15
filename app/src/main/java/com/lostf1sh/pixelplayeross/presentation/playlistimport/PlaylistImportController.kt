package com.lostf1sh.pixelplayeross.presentation.playlistimport

import com.lostf1sh.pixelplayeross.data.playlist.PlaylistImportProgress
import com.lostf1sh.pixelplayeross.data.playlist.PlaylistImportRepository
import com.lostf1sh.pixelplayeross.data.playlist.PlaylistImportSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * The ViewModel-side half of playlist import. [PlaylistViewModel] owns one of these and hands it
 * its own scope, so an import survives the dialog closing ("keep in background") and ends with
 * the ViewModel.
 *
 * It owns the job, so it can cancel a run and refuse a second start while one is active.
 */
class PlaylistImportController(
    private val repository: PlaylistImportRepository,
    private val scope: CoroutineScope
) {
    val progress: StateFlow<PlaylistImportProgress?> = repository.progress

    private var job: Job? = null

    val isRunning: Boolean
        get() = job?.isActive == true

    /** Starts an import of a pasted link. Ignored while another one runs or the link is blank. */
    fun start(source: PlaylistImportSource, link: String) {
        val trimmed = link.trim()
        if (trimmed.isEmpty() || isRunning) return
        // Set the state here, not inside the coroutine, so the dialog flips to progress at once.
        repository.begin(source)
        job = scope.launch {
            val result = when (source) {
                PlaylistImportSource.YOUTUBE -> repository.importYouTube(trimmed)
                PlaylistImportSource.SPOTIFY -> repository.importSpotify(trimmed)
                PlaylistImportSource.SOUNDCLOUD -> repository.importSoundCloud(trimmed) // NEON:
            }
            result.onFailure { error -> Timber.w(error, "Playlist import ended with an error (%s)", source) }
        }
    }

    /** Searches again for the tracks that were not found. Ignored while a run is active. */
    fun retryMisses() {
        if (isRunning) return
        job = scope.launch {
            repository.retryMisses()
                .onFailure { error -> Timber.w(error, "Retrying not-found tracks failed") }
        }
    }

    /** Stops a running import. Nothing is saved until matching ends, so nothing is left behind. */
    fun cancel() {
        job?.cancel()
        job = null
        repository.markCancelled()
    }

    /** Forgets a finished import so the dialog shows the form again. A running import is kept. */
    fun dismissFinished() {
        if (!isRunning) repository.clearFinished()
    }
}
