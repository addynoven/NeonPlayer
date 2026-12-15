package com.lostf1sh.pixelplayeross.data.playlist

import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.spotify.SpotifyPlaylistTrack

/** How sure we are that a candidate is the Spotify track. */
enum class MatchConfidence {
    /** Score >= 100 with the duration within 3 s. */
    HIGH,
    /** Accepted by the normal rules. */
    MEDIUM,
    /** Accepted only through a loose rule (loose title, or no artist evidence). Worth a second look. */
    LOW
}

/**
 * One search hit from any audio source, in the shape the matcher needs. [song] is what gets saved
 * to the library when this candidate wins.
 */
data class MatchCandidate(
    val id: String,
    val title: String,
    /** Uploader / channel / artist text. */
    val channel: String,
    val durationMs: Long,
    val sourceName: String,
    val song: Song
)

/**
 * Somewhere tracks can be searched. YouTube is the first; a SoundCloud source can be added to the
 * [TrackResolver] list later as a fallback after YouTube finds nothing.
 */
interface TrackSearchSource {
    val name: String

    /** Throws on a failed search so the resolver can retry; an empty list means "no results". */
    suspend fun search(query: String, track: SpotifyPlaylistTrack): List<MatchCandidate>
}
