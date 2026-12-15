package com.lostf1sh.pixelplayeross.data.soundcloud

import com.lostf1sh.pixelplayeross.data.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import javax.inject.Inject
import javax.inject.Singleton

/** A SoundCloud playlist ready to save: the playable tracks and the ones that cannot be played. */
data class LoadedSoundCloudPlaylist(
    val title: String,
    val songs: List<Song>,
    val unavailable: List<UnavailableTrack>
)

/**
 * The SoundCloud half of playlist import. No matching step: the tracks carry their own audio.
 * Each track is probed once (one extractor call) so Go+ / blocked / deleted tracks are left out of
 * the playlist and reported, instead of becoming rows that error when reached in the queue.
 * A probe that fails for a network reason does not count as unavailable: the track is kept.
 */
@Singleton
class SoundCloudPlaylistImporter @Inject constructor(
    private val repository: SoundCloudRepository
) {
    /**
     * [onLoaded] runs once with the playlist title and the number of tracks that will be probed;
     * [onChecked] runs after each probe with the unavailable entry, or null when playable.
     */
    suspend fun load(
        link: String,
        onLoaded: (title: String, total: Int) -> Unit,
        onChecked: (UnavailableTrack?) -> Unit
    ): Result<LoadedSoundCloudPlaylist> {
        val playlist = repository.fetchPlaylist(link, MAX_TRACKS).getOrElse { return Result.failure(it) }
        val tracks = playlist.tracks
        onLoaded(playlist.title, tracks.size)

        val permits = Semaphore(PROBE_CONCURRENCY)
        val probes = coroutineScope {
            tracks.map { track ->
                async(Dispatchers.IO) {
                    permits.withPermit { probe(track).also(onChecked) }
                }
            }.awaitAll()
        }
        val songs = tracks.filterIndexed { i, _ -> probes[i] == null }.map { it.toSong() }
        return Result.success(
            LoadedSoundCloudPlaylist(
                title = playlist.title,
                songs = songs,
                unavailable = probes.filterNotNull()
            )
        )
    }

    private suspend fun probe(track: SoundCloudTrack): UnavailableTrack? {
        val result = repository.resolveStream(track.ref)
        val reason = result.exceptionOrNull()?.let { SoundCloudError.from(it).unavailableReason() }
            ?: result.getOrNull()
                ?.takeIf { it.delivery != SoundCloudDelivery.PROGRESSIVE }
                ?.let { SoundCloudUnavailableReason.NO_STREAM }
        return reason?.let { UnavailableTrack(track.title, track.artist, it) }
    }

    companion object {
        const val MAX_TRACKS = 200
        private const val PROBE_CONCURRENCY = 3
    }
}
