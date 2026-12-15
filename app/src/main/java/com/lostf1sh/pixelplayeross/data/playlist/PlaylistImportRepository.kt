package com.lostf1sh.pixelplayeross.data.playlist

import com.lostf1sh.pixelplayeross.data.model.Playlist
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.preferences.PlaylistPreferencesRepository
import com.lostf1sh.pixelplayeross.data.spotify.SpotifyPlaylistRepository
import com.lostf1sh.pixelplayeross.data.youtube.YouTubeMusicRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

enum class PlaylistImportSource(val label: String) {
    YOUTUBE("YouTube"),
    SPOTIFY("Spotify")
}

/**
 * Live status of a playlist import, so the dialog can show "resolved 12 of 47" instead of a
 * blind spinner — a Spotify import of a 100-track list can run for a couple of minutes.
 */
data class PlaylistImportProgress(
    val source: PlaylistImportSource,
    val playlistTitle: String? = null,
    val resolvedTracks: Int = 0,
    val totalTracks: Int = 0,
    val failedTracks: Int = 0,
    val currentTrack: String? = null,
    val isDone: Boolean = false,
    val errorMessage: String? = null,
    val importedPlaylistId: String? = null
)

/**
 * Turns a pasted YouTube or Spotify playlist link into a real library playlist.
 *
 * Every track ends up sourced from YouTube: a YouTube link resolves through the existing
 * extractor, and a Spotify link — which only ever yields catalog metadata — is matched
 * track-by-track against YouTube search. The matched songs are saved into the library
 * database first, because playlist song ids only resolve for songs the library knows.
 */
@Singleton
class PlaylistImportRepository @Inject constructor(
    private val spotifyRepository: SpotifyPlaylistRepository,
    private val youtubeMusicRepository: YouTubeMusicRepository,
    private val playlistPreferencesRepository: PlaylistPreferencesRepository
) {
    private val _progress = MutableStateFlow<PlaylistImportProgress?>(null)
    val progress: StateFlow<PlaylistImportProgress?> = _progress.asStateFlow()

    fun clearProgress() {
        _progress.value = null
    }

    suspend fun importYouTubePlaylist(linkOrId: String): Result<Playlist> {
        _progress.value = PlaylistImportProgress(source = PlaylistImportSource.YOUTUBE)
        val result = youtubeMusicRepository.fetchPlaylist(linkOrId)
        val playlist = result.getOrNull()
        if (playlist == null) {
            val error = result.exceptionOrNull()
            Timber.w(error, "YouTube playlist import failed for %s", linkOrId)
            _progress.update {
                it?.copy(
                    isDone = true,
                    errorMessage = error?.message ?: "Could not load that playlist"
                )
            }
            return Result.failure(error ?: IllegalStateException("Could not load that playlist"))
        }
        _progress.update { it?.copy(playlistTitle = playlist.title, totalTracks = playlist.songs.size) }
        return saveImportedSongs(
            source = PlaylistImportSource.YOUTUBE,
            title = playlist.title,
            songs = playlist.songs
        )
    }

    suspend fun importSpotifyPlaylist(linkOrId: String): Result<Playlist> {
        _progress.value = PlaylistImportProgress(source = PlaylistImportSource.SPOTIFY)
        val spotify = spotifyRepository.fetchPlaylist(linkOrId)
        val spotifyPlaylist = spotify.getOrNull()
        if (spotifyPlaylist == null) {
            val error = spotify.exceptionOrNull()
            Timber.w(error, "Spotify playlist import failed for %s", linkOrId)
            _progress.update {
                it?.copy(
                    isDone = true,
                    errorMessage = error?.message ?: "Could not load that Spotify playlist"
                )
            }
            return Result.failure(error ?: IllegalStateException("Could not load that Spotify playlist"))
        }

        _progress.update {
            it?.copy(
                playlistTitle = spotifyPlaylist.name,
                totalTracks = spotifyPlaylist.tracks.size
            )
        }
        val resolved = matchTracksToYouTube(spotifyPlaylist.tracks)
        if (resolved.isEmpty()) {
            val message = "Could not find any of these tracks on YouTube"
            Timber.w(message)
            _progress.update { it?.copy(isDone = true, errorMessage = message) }
            return Result.failure(IllegalStateException(message))
        }
        return saveImportedSongs(
            source = PlaylistImportSource.SPOTIFY,
            title = spotifyPlaylist.name,
            songs = resolved
        )
    }

    /**
     * Resolves every Spotify track against YouTube search, [SPOTIFY_MATCH_CONCURRENCY] at a
     * time. Tracks with no believable match are skipped and counted, never guessed: a wrong
     * match is worse than a gap in the playlist.
     */
    private suspend fun matchTracksToYouTube(
        tracks: List<com.lostf1sh.pixelplayeross.data.spotify.SpotifyPlaylistTrack>
    ): List<Song> = coroutineScope {
        val semaphore = Semaphore(SPOTIFY_MATCH_CONCURRENCY)
        val progressMutex = Mutex()

        // Each track resolves into its own slot, so the playlist keeps Spotify's order even
        // though the searches themselves race in parallel.
        val slots = tracks.take(MAX_SPOTIFY_TRACKS)
            .mapIndexed { index, track ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        // A light stagger keeps NewPipe search requests from landing in one burst.
                        delay((index % SPOTIFY_MATCH_CONCURRENCY) * SPOTIFY_SEARCH_STAGGER_MS)
                        val song = resolveTrackOnYouTube(track)
                        progressMutex.withLock {
                            _progress.update {
                                it?.copy(
                                    resolvedTracks = it.resolvedTracks + (if (song != null) 1 else 0),
                                    failedTracks = it.failedTracks + (if (song == null) 1 else 0),
                                    currentTrack = track.title
                                )
                            }
                        }
                        song
                    }
                }
            }
            .awaitAll()
        slots.filterNotNull().distinctBy { it.id }
    }

    /** Searches "artist track" on YouTube and keeps the result that actually matches both. */
    private suspend fun resolveTrackOnYouTube(track: com.lostf1sh.pixelplayeross.data.spotify.SpotifyPlaylistTrack): Song? {
        val query = (track.artists.joinToString(" ") + " " + track.title).trim()
        return try {
            val results = youtubeMusicRepository.searchSongs(query).getOrNull().orEmpty()
            results.firstOrNull { candidate -> isAcceptableMatch(track, candidate) }
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "YouTube match failed for Spotify track %s", track.title)
            null
        }
    }

    /**
     * Accepts a result when the normalized titles overlap strongly and at least one artist
     * name appears in the uploader or title. Tighter than "first hit" on purpose: remixes,
     * covers and radio cuts of the same song all surface on page one.
     */
    private fun isAcceptableMatch(
        track: com.lostf1sh.pixelplayeross.data.spotify.SpotifyPlaylistTrack,
        candidate: Song
    ): Boolean {
        val candidateTitle = normalizeForMatch(candidate.title)
        val expectedTitle = normalizeForMatch(track.title)
        if (expectedTitle.isBlank()) return true // Unmatchable metadata; take the top hit.

        val titleOverlap = if (candidateTitle.contains(expectedTitle) || expectedTitle.contains(candidateTitle)) {
            1f
        } else {
            val expectedWords = expectedTitle.split(' ').filter { it.length > 1 }
            if (expectedWords.isEmpty()) return true
            val hitWords = expectedWords.count { word -> candidateTitle.contains(word) }
            hitWords.toFloat() / expectedWords.size
        }
        if (titleOverlap < MIN_TITLE_OVERLAP) return false

        val haystack = normalizeForMatch(
            candidate.title + " " + candidate.artist + " " + candidate.displayArtist
        )
        val artistMatches = track.artists.any { artist ->
            val normalized = normalizeForMatch(artist)
            normalized.length > 2 && haystack.contains(normalized)
        }
        return artistMatches
    }

    private suspend fun saveImportedSongs(
        source: PlaylistImportSource,
        title: String,
        songs: List<Song>
    ): Result<Playlist> {
        _progress.update { it?.copy(currentTrack = null) }
        youtubeMusicRepository.saveSongsToLibrary(songs)
            .onFailure { error ->
                Timber.e(error, "Could not save imported songs for %s", title)
                val message = "Could not save the tracks to the library"
                _progress.update { it?.copy(isDone = true, errorMessage = message) }
                return Result.failure(error)
            }

        val created = playlistPreferencesRepository.createPlaylist(
            name = title.ifBlank { "Imported playlist" },
            songIds = songs.map { it.id },
            source = source.name
        )
        _progress.update {
            it?.copy(
                isDone = true,
                errorMessage = null,
                importedPlaylistId = created.id
            )
        }
        Timber.d("Imported %s playlist %s with %d tracks", source, created.id, songs.size)
        return Result.success(created)
    }

    companion object {
        /** A Spotify import searches YouTube per track; this keeps a 5000-track list sane. */
        const val MAX_SPOTIFY_TRACKS = 100
        private const val SPOTIFY_MATCH_CONCURRENCY = 3
        private const val SPOTIFY_SEARCH_STAGGER_MS = 250L
        private const val MIN_TITLE_OVERLAP = 0.5f

        /** Strips what YouTube titles decorate with (remix tags, "Official Video", HD…) and case. */
        fun normalizeForMatch(raw: String): String = raw
            .lowercase()
            .replace(Regex("\\((official\\b|lyric|audio|video|hd|hq|mv|visualizer|remaster)[^)]*\\)"), " ")
            .replace(Regex("\\[(official\\b|lyric|audio|video|hd|hq|mv|visualizer|remaster)[^]]*]"), " ")
            .replace(Regex("[^\\p{L}\\p{Nd} ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}
