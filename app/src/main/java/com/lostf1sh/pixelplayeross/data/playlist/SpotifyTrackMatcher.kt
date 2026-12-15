package com.lostf1sh.pixelplayeross.data.playlist

import com.lostf1sh.pixelplayeross.data.spotify.SpotifyPlaylistTrack
import java.util.Locale

/**
 * Decides whether a YouTube search result is the same recording as a Spotify track.
 *
 * The rule is deliberately strict. A wrong match is worse than a gap in the playlist, so
 * anything doubtful is rejected and counted as not found:
 *  - the titles must agree (Dice similarity over word tokens, at least 0.7);
 *  - a variant the Spotify title does not name (remix, cover, live, karaoke, slowed …) is rejected;
 *  - one of the track's artists must appear in the result's channel or artist text;
 *  - a track with no artist metadata only matches an exact normalized title.
 */
object SpotifyTrackMatcher {

    /** Words that name a different recording. Rejected unless the Spotify title has them too. */
    private val VARIANT_WORDS = setOf(
        "remix", "cover", "karaoke", "instrumental", "acoustic", "live", "slowed", "reverb",
        "nightcore", "sped", "8d", "edit", "extended", "tribute", "bootleg", "mix"
    )

    /** Parenthesized or bracketed YouTube decorations that carry no recording information. */
    private val DECORATION = Regex(
        "[(\\[][^)\\]]*\\b(official|lyrics?|audio|video|hd|hq|mv|visualizer|remaster(ed)?)\\b[^)\\]]*[)\\]]"
    )
    private val NON_TEXT = Regex("[^\\p{L}\\p{Nd} ]")
    private val SPACES = Regex("\\s+")

    /** Query for the first pass: "artist title". */
    fun primaryQuery(track: SpotifyPlaylistTrack): String {
        val artist = track.artists.firstOrNull()
        return listOfNotNull(artist, track.title).joinToString(" ").trim()
    }

    /** Query for the retry pass: the bare title, so a wrong artist spelling cannot hide the track. */
    fun retryQuery(track: SpotifyPlaylistTrack): String = track.title.trim()

    fun accepts(track: SpotifyPlaylistTrack, candidateTitle: String, candidateArtistText: String): Boolean {
        val expected = normalize(track.title)
        val candidate = normalize(candidateTitle)
        if (expected.isEmpty() || candidate.isEmpty()) return false

        if (track.artists.isEmpty()) return expected == candidate
        if (!titlesAgree(expected, candidate)) return false
        if (hasUnnamedVariant(expected, candidate)) return false
        return artistAgrees(track.artists, candidateArtistText)
    }

    /** Lowercases, drops YouTube decorations and punctuation, collapses spaces. */
    fun normalize(raw: String): String = raw
        .lowercase(Locale.ROOT)
        .replace(DECORATION, " ")
        .replace(NON_TEXT, " ")
        .replace(SPACES, " ")
        .trim()

    private fun titlesAgree(expected: String, candidate: String): Boolean {
        if (expected == candidate) return true
        val expectedTokens = expected.split(' ').toSet()
        val candidateTokens = candidate.split(' ').toSet()
        val common = expectedTokens.intersect(candidateTokens).size
        val dice = 2f * common / (expectedTokens.size + candidateTokens.size)
        return dice >= MIN_TITLE_SIMILARITY
    }

    private fun hasUnnamedVariant(expected: String, candidate: String): Boolean {
        val expectedTokens = expected.split(' ').toSet()
        return candidate.split(' ').any { token -> token in VARIANT_WORDS && token !in expectedTokens }
    }

    private fun artistAgrees(artists: List<String>, candidateArtistText: String): Boolean {
        val haystack = normalize(candidateArtistText)
        if (haystack.isEmpty()) return false
        val paddedHaystack = " $haystack "
        val compactHaystack = haystack.replace(" ", "")
        return artists.any { artist ->
            val name = normalize(artist)
            val compact = name.replace(" ", "")
            when {
                // "EdSheeranVEVO" should still match "Ed Sheeran"; short names need whole words.
                compact.length >= COMPACT_ARTIST_MIN -> compactHaystack.contains(compact)
                name.length >= 2 -> paddedHaystack.contains(" $name ")
                else -> false
            }
        }
    }

    private const val MIN_TITLE_SIMILARITY = 0.7f
    private const val COMPACT_ARTIST_MIN = 4
}
