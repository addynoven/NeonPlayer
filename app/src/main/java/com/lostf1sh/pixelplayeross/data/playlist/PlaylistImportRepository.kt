package com.lostf1sh.pixelplayeross.data.playlist

import com.lostf1sh.pixelplayeross.data.model.Playlist
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.preferences.PlaylistPreferencesRepository
import com.lostf1sh.pixelplayeross.data.spotify.SpotifyFetchError
import com.lostf1sh.pixelplayeross.data.spotify.SpotifyImportException
import com.lostf1sh.pixelplayeross.data.spotify.SpotifyPlaylistRepository
import com.lostf1sh.pixelplayeross.data.spotify.SpotifyPlaylistTrack
import com.lostf1sh.pixelplayeross.data.youtube.YouTubeMusicRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

enum class PlaylistImportSource {
    YOUTUBE,
    SPOTIFY,
    SOUNDCLOUD // NEON:
}

/** Playlist.source values for playlists created by an import. Other code reads these. */
object ImportedPlaylistSources {
    const val YOUTUBE = "YOUTUBE"
    const val SPOTIFY = "SPOTIFY"
    const val SOUNDCLOUD = "SOUNDCLOUD" // NEON:

    fun isImported(source: String): Boolean = PlaylistImportSource.entries.any { it.name == source }
}

/** Why an import stopped. The UI turns each value into a message. */
enum class PlaylistImportError {
    INVALID_LINK,
    SPOTIFY_REFUSED,
    SPOTIFY_FORMAT_CHANGED,
    SPOTIFY_NOT_FOUND,
    SPOTIFY_UNAVAILABLE,
    SPOTIFY_EMPTY,
    YOUTUBE_FAILED,
    SOUNDCLOUD_FAILED, // NEON:
    NO_MATCHES,
    SAVE_FAILED,
    CANCELLED
}

enum class MissReason {
    /** YouTube answered and no result was a believable match. */
    NOT_FOUND,
    /** The YouTube search itself failed, so the track was never really checked. */
    SEARCH_FAILED
}

data class MissedTrack(val track: SpotifyPlaylistTrack, val reason: MissReason)

/**
 * Live state of an import, so the dialog can show "matched 12 · not found 3 of 47" instead of a
 * blind spinner. A Spotify import matches every track against YouTube and can take a minute or two.
 */
data class PlaylistImportProgress(
    val source: PlaylistImportSource,
    val playlistTitle: String? = null,
    val totalTracks: Int = 0,
    val checkedTracks: Int = 0,
    val matchedTracks: Int = 0,
    val misses: List<MissedTrack> = emptyList(),
    /** Matches accepted only through a loose rule (LOW confidence): worth double-checking. */
    val doubtful: List<SpotifyPlaylistTrack> = emptyList(),
    /** Spotify tracks past [PlaylistImportRepository.MAX_SPOTIFY_TRACKS] that were not searched. */
    val skippedBeyondLimit: Int = 0,
    /** Spotify's embed page caps playlists at 100 tracks, so this one may be incomplete. */
    val spotifyCapped: Boolean = false,
    val currentTrack: String? = null,
    val isRetrying: Boolean = false,
    val retryTotal: Int = 0,
    val isDone: Boolean = false,
    val error: PlaylistImportError? = null,
    val importedPlaylistId: String? = null,
    /** SoundCloud tracks left out because they cannot be played (Go+, blocked, deleted). */
    val unavailable: List<com.lostf1sh.pixelplayeross.data.soundcloud.UnavailableTrack> = emptyList() // NEON:
)

/**
 * Turns a YouTube or Spotify playlist link into a library playlist.
 *
 * Every song ends up sourced from YouTube. A YouTube link resolves through the existing
 * extractor. A Spotify link only yields catalog metadata, so each track is searched on YouTube and
 * kept only when [SpotifyTrackMatcher] accepts it. Matched songs are saved to the library before
 * the playlist is created, because playlist song ids only resolve for songs the library knows.
 *
 * Nothing is saved until matching finishes, so a cancelled import leaves no playlist behind.
 */
@Singleton
class PlaylistImportRepository @Inject constructor(
    private val spotifyRepository: SpotifyPlaylistRepository,
    private val youtubeMusicRepository: YouTubeMusicRepository,
    youtubeSearchSource: YouTubeTrackSearchSource,
    private val playlistPreferencesRepository: PlaylistPreferencesRepository,
    private val soundCloudImporter: com.lostf1sh.pixelplayeross.data.soundcloud.SoundCloudPlaylistImporter, // NEON:
    private val soundCloudLibrary: com.lostf1sh.pixelplayeross.data.soundcloud.SoundCloudLibrary // NEON:
) {
    /** YouTube first; a SoundCloud source could be appended here as a fallback. */
    private val resolver = TrackResolver(listOf(youtubeSearchSource))

    private val _progress = MutableStateFlow<PlaylistImportProgress?>(null)
    val progress: StateFlow<PlaylistImportProgress?> = _progress.asStateFlow()

    fun begin(source: PlaylistImportSource) {
        _progress.value = PlaylistImportProgress(source = source)
    }

    /** Forgets a finished import. A running one is left alone. */
    fun clearFinished() {
        _progress.update { current -> if (current?.isDone == true) null else current }
    }

    /** Called when the user cancels. Nothing has been saved yet, so there is nothing to undo. */
    fun markCancelled() {
        mutate { it.copy(isDone = true, isRetrying = false, error = PlaylistImportError.CANCELLED) }
    }

    suspend fun importYouTube(link: String): Result<Playlist> {
        val playlist = youtubeMusicRepository.fetchPlaylist(link).getOrElse { error ->
            Timber.w(error, "YouTube playlist import failed")
            return fail(PlaylistImportError.YOUTUBE_FAILED, error)
        }
        mutate { it.copy(playlistTitle = playlist.title, totalTracks = playlist.songs.size) }
        if (playlist.songs.isEmpty()) {
            return fail(PlaylistImportError.NO_MATCHES, IllegalStateException("YouTube playlist is empty"))
        }
        return saveAsPlaylist(
            source = PlaylistImportSource.YOUTUBE,
            title = playlist.title,
            songs = playlist.songs,
            misses = emptyList()
        )
    }

    // NEON: SoundCloud import. No matching step; the work lives in data/soundcloud.
    suspend fun importSoundCloud(link: String): Result<Playlist> {
        val loaded = soundCloudImporter.load(
            link = link,
            onLoaded = { title, total -> mutate { it.copy(playlistTitle = title, totalTracks = total) } },
            onChecked = { missing ->
                mutate {
                    it.copy(
                        checkedTracks = it.checkedTracks + 1,
                        matchedTracks = it.matchedTracks + if (missing == null) 1 else 0,
                        unavailable = if (missing == null) it.unavailable else it.unavailable + missing
                    )
                }
            }
        ).getOrElse { error ->
            Timber.w(error, "SoundCloud playlist import failed")
            return fail(PlaylistImportError.SOUNDCLOUD_FAILED, error)
        }
        if (loaded.songs.isEmpty()) {
            return fail(PlaylistImportError.NO_MATCHES, IllegalStateException("No playable SoundCloud tracks"))
        }
        soundCloudLibrary.saveSongs(loaded.songs).onFailure { error ->
            Timber.e(error, "Could not save imported SoundCloud songs")
            return fail(PlaylistImportError.SAVE_FAILED, error)
        }
        val created = playlistPreferencesRepository.createPlaylist(
            name = loaded.title.ifBlank { "Imported playlist" },
            songIds = loaded.songs.map { it.id },
            source = PlaylistImportSource.SOUNDCLOUD.name
        )
        mutate {
            it.copy(
                isDone = true, error = null, importedPlaylistId = created.id,
                matchedTracks = loaded.songs.size, unavailable = loaded.unavailable, currentTrack = null
            )
        }
        return Result.success(created)
    }

    suspend fun importSpotify(link: String): Result<Playlist> {
        val spotify = try {
            spotifyRepository.fetchPlaylist(link)
        } catch (e: SpotifyImportException) {
            Timber.w(e, "Spotify playlist import failed: %s", e.reason)
            return fail(e.reason.toImportError(), e)
        }

        val tracks = spotify.tracks.take(MAX_SPOTIFY_TRACKS)
        mutate {
            it.copy(
                playlistTitle = spotify.name,
                totalTracks = tracks.size,
                skippedBeyondLimit = spotify.tracks.size - tracks.size,
                spotifyCapped = spotify.possiblyTruncated
            )
        }

        val results = matchAll(tracks, relaxed = false) { result ->
            mutate { progress ->
                when (result) {
                    is TrackResult.Matched -> progress.copy(
                        checkedTracks = progress.checkedTracks + 1,
                        matchedTracks = progress.matchedTracks + 1,
                        doubtful = if (result.confidence == MatchConfidence.LOW) progress.doubtful + result.track else progress.doubtful,
                        currentTrack = result.track.title
                    )
                    is TrackResult.Missed -> progress.copy(
                        checkedTracks = progress.checkedTracks + 1,
                        misses = progress.misses + result.missed,
                        currentTrack = result.missed.track.title
                    )
                }
            }
        }

        val songs = results.filterIsInstance<TrackResult.Matched>().map { it.song }.distinctBy { it.id }
        val misses = results.filterIsInstance<TrackResult.Missed>().map { it.missed }
        if (songs.isEmpty()) {
            mutate { it.copy(misses = misses, currentTrack = null) }
            return fail(PlaylistImportError.NO_MATCHES, IllegalStateException("No Spotify track matched on YouTube"))
        }
        return saveAsPlaylist(
            source = PlaylistImportSource.SPOTIFY,
            title = spotify.name,
            songs = songs,
            misses = misses
        )
    }

    /**
     * Searches again for the tracks that were not found, with the looser title-only query and
     * more candidates per track. New matches are added to the imported playlist. Returns how many
     * tracks were newly matched.
     */
    suspend fun retryMisses(): Result<Int> {
        val current = _progress.value
            ?: return Result.failure(IllegalStateException("No import to retry"))
        val playlistId = current.importedPlaylistId
            ?: return Result.failure(IllegalStateException("The import created no playlist"))
        val retrying = current.misses
        if (retrying.isEmpty()) return Result.success(0)

        mutate {
            it.copy(
                isDone = false,
                isRetrying = true,
                error = null,
                retryTotal = retrying.size,
                checkedTracks = 0,
                currentTrack = null
            )
        }
        val results = matchAll(retrying.map { it.track }, relaxed = true) { result ->
            mutate { progress ->
                progress.copy(checkedTracks = progress.checkedTracks + 1, currentTrack = result.trackTitle)
            }
        }

        val retried = results.filterIsInstance<TrackResult.Matched>()
        val stillMissing = results.filterIsInstance<TrackResult.Missed>().map { it.missed }
        val songs = retried.map { it.song }.distinctBy { it.id }
        if (songs.isNotEmpty()) {
            youtubeMusicRepository.saveSongsToLibrary(songs).onFailure { error ->
                Timber.e(error, "Could not save retried songs")
                return fail(PlaylistImportError.SAVE_FAILED, error)
            }
            playlistPreferencesRepository.addSongsToPlaylist(playlistId, songs.map { it.id })
        }
        mutate {
            it.copy(
                isDone = true,
                isRetrying = false,
                error = null,
                checkedTracks = it.totalTracks,
                matchedTracks = it.matchedTracks + retried.size,
                misses = stillMissing,
                doubtful = it.doubtful + retried.filter { m -> m.confidence == MatchConfidence.LOW }.map { m -> m.track },
                currentTrack = null
            )
        }
        return Result.success(retried.size)
    }

    private suspend fun saveAsPlaylist(
        source: PlaylistImportSource,
        title: String,
        songs: List<Song>,
        misses: List<MissedTrack>
    ): Result<Playlist> {
        mutate { it.copy(currentTrack = null, matchedTracks = songs.size, misses = misses) }
        youtubeMusicRepository.saveSongsToLibrary(songs).onFailure { error ->
            Timber.e(error, "Could not save imported songs for %s", title)
            return fail(PlaylistImportError.SAVE_FAILED, error)
        }
        val created = playlistPreferencesRepository.createPlaylist(
            name = title.ifBlank { "Imported playlist" },
            songIds = songs.map { it.id },
            source = source.name
        )
        mutate { it.copy(isDone = true, error = null, importedPlaylistId = created.id) }
        Timber.d("Imported %s playlist with %d tracks, %d not found", source, songs.size, misses.size)
        return Result.success(created)
    }

    /**
     * Resolves tracks against YouTube, [MATCH_CONCURRENCY] at a time. Results keep Spotify's order.
     * [onResult] is called as each track finishes.
     */
    private suspend fun matchAll(
        tracks: List<SpotifyPlaylistTrack>,
        relaxed: Boolean,
        onResult: (TrackResult) -> Unit
    ): List<TrackResult> = coroutineScope {
        val permits = Semaphore(MATCH_CONCURRENCY)
        tracks.map { track ->
            async(Dispatchers.IO) {
                permits.withPermit {
                    resolve(track, relaxed).also(onResult)
                }
            }
        }.awaitAll()
    }

    private suspend fun resolve(track: SpotifyPlaylistTrack, relaxed: Boolean): TrackResult {
        val resolution = resolver.resolve(track, relaxed)
        val match = resolution.match
        return if (match != null) {
            TrackResult.Matched(track, match.candidate.song, match.score.confidence ?: MatchConfidence.MEDIUM)
        } else {
            TrackResult.Missed(
                MissedTrack(track, if (resolution.searchFailed) MissReason.SEARCH_FAILED else MissReason.NOT_FOUND)
            )
        }
    }

    private fun mutate(transform: (PlaylistImportProgress) -> PlaylistImportProgress) {
        _progress.update { current -> current?.let(transform) }
    }

    private fun <T> fail(error: PlaylistImportError, cause: Throwable): Result<T> {
        mutate { it.copy(isDone = true, isRetrying = false, error = error, currentTrack = null) }
        return Result.failure(cause)
    }

    private sealed interface TrackResult {
        val trackTitle: String

        data class Matched(val track: SpotifyPlaylistTrack, val song: Song, val confidence: MatchConfidence) : TrackResult {
            override val trackTitle: String get() = track.title
        }

        data class Missed(val missed: MissedTrack) : TrackResult {
            override val trackTitle: String get() = missed.track.title
        }
    }

    companion object {
        /** A Spotify import searches YouTube per track; this keeps a very long list bounded. */
        const val MAX_SPOTIFY_TRACKS = 100
        private const val MATCH_CONCURRENCY = 3
    }
}

private fun SpotifyFetchError.toImportError(): PlaylistImportError = when (this) {
    SpotifyFetchError.INVALID_LINK -> PlaylistImportError.INVALID_LINK
    SpotifyFetchError.REFUSED -> PlaylistImportError.SPOTIFY_REFUSED
    SpotifyFetchError.FORMAT_CHANGED -> PlaylistImportError.SPOTIFY_FORMAT_CHANGED
    SpotifyFetchError.NOT_FOUND -> PlaylistImportError.SPOTIFY_NOT_FOUND
    SpotifyFetchError.UNAVAILABLE -> PlaylistImportError.SPOTIFY_UNAVAILABLE
    SpotifyFetchError.EMPTY -> PlaylistImportError.SPOTIFY_EMPTY
}
