package com.lostf1sh.pixelplayeross.data.playlist

import com.lostf1sh.pixelplayeross.data.spotify.SpotifyPlaylistTrack
import java.util.Locale

/**
 * Decides whether a YouTube search result is the same recording as a Spotify track.
 *
 * The rule is deliberately strict. A wrong match is worse than a gap in the playlist, so
 * anything doubtful is rejected and counted as not found:
 *  - the titles must agree (Dice similarity over word tokens, at least 0.7) once the track's own
 *    artist names ("Ed Sheeran - Perfect") and tags like (feat. X), "- Remastered 2011" and
 *    "Official Video" are stripped from both sides;
 *  - a variant the Spotify title does not name (remix, cover, live, karaoke, slowed …) is rejected;
 *  - one of the track's artists must be named in the result's title ("Artist - Song"), or appear
 *    in (or loosely match, "MILEY" for "Miley Cyrus") its channel or artist text;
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
    /** "(feat. X)", "[ft. X]", "(with X)": guest credits that Spotify and YouTube spell differently. */
    private val GUEST_BRACKET = Regex("[(\\[]\\s*(feat|ft|featuring|with)\\b[^)\\]]*[)\\]]")
    /** " feat. X" left unbracketed. */
    private val GUEST_TAIL = Regex("\\s(feat|ft|featuring)\\.?\\s.*$")
    /** "- Remastered 2011", "- 2011 Remaster", "- Radio Edit" style Spotify suffixes. */
    private val REMASTER_SUFFIX = Regex("\\s-\\s[^-]*remaster(ed)?[^-]*$")
    /** Unbracketed trailing "Official Video", "Lyrics", "HD". */
    private val TRAILING_NOISE = Regex("(\\s(official|music|video|audio|lyrics?|visualizer|hd|hq|mv))+$")
    private val NON_TEXT = Regex("[^\\p{L}\\p{Nd} ]")
    private val SPACES = Regex("\\s+")

    /** Query for the first pass: "artist title". */
    fun primaryQuery(track: SpotifyPlaylistTrack): String {
        val artist = track.artists.firstOrNull()
        return listOfNotNull(artist, track.title).joinToString(" ").trim()
    }

    /** Query for the retry pass: the bare title, so a wrong artist spelling cannot hide the track. */
    fun retryQuery(track: SpotifyPlaylistTrack): String = track.title.trim()

    /** Second-form query: "title artist". */
    fun swappedQuery(track: SpotifyPlaylistTrack): String =
        listOfNotNull(track.title, track.artists.firstOrNull()).joinToString(" ").trim()

    /** Third-form query: "artist - title". */
    fun dashedQuery(track: SpotifyPlaylistTrack): String =
        listOfNotNull(track.artists.firstOrNull(), track.title).joinToString(" - ").trim()

    fun accepts(track: SpotifyPlaylistTrack, candidateTitle: String, candidateArtistText: String): Boolean =
        rejection(track, candidateTitle, candidateArtistText) == null

    /** Why a candidate is not the track, or null when it is. Used for the import debug log. */
    fun rejection(track: SpotifyPlaylistTrack, candidateTitle: String, candidateArtistText: String): String? {
        val expected = normalize(track.title)
        val normalizedCandidate = normalize(candidateTitle)
        val candidate = stripArtists(normalizedCandidate, track.artists)
        // "Miley Cyrus - Flowers" already names the artist, whatever channel uploaded it.
        val titleNamesArtist = candidate != normalizedCandidate
        if (expected.isEmpty() || candidate.isEmpty()) return "blank title"

        if (track.artists.isEmpty()) return if (expected == candidate) null else "no artist, titles differ"
        if (!titlesAgree(expected, candidate)) return "title mismatch ('$expected' vs '$candidate')"
        if (hasUnnamedVariant(expected, candidate)) return "unnamed variant in '$candidate'"
        if (!titleNamesArtist && !artistAgrees(track.artists, candidateArtistText)) return "artist mismatch ('$candidateArtistText')"
        return null
    }

    /** Lowercases, drops YouTube decorations, guest credits and punctuation, collapses spaces. */
    fun normalize(raw: String): String = raw
        .lowercase(Locale.ROOT)
        .replace(DECORATION, " ")
        .replace(GUEST_BRACKET, " ")
        .replace(REMASTER_SUFFIX, "")
        .replace(GUEST_TAIL, "")
        .replace(NON_TEXT, " ")
        .replace(SPACES, " ")
        .trim()
        .replace(TRAILING_NOISE, "")
        .trim()

    /** "ed sheeran perfect" -> "perfect": YouTube uploads often prefix or suffix the artist. */
    private fun stripArtists(candidate: String, artists: List<String>): String {
        var result = candidate
        for (artist in artists) {
            val name = normalize(artist)
            if (name.isEmpty()) continue
            val prefixed = result.removePrefix("$name ")
            if (prefixed != result && prefixed.isNotBlank()) { result = prefixed; continue }
            val suffixed = result.removeSuffix(" $name")
            if (suffixed != result && suffixed.isNotBlank()) result = suffixed
        }
        return result
    }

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
                compact.length >= COMPACT_ARTIST_MIN && compactHaystack.contains(compact) -> true
                name.length >= 2 && paddedHaystack.contains(" $name ") -> true
                else -> tokensOverlap(name, haystack)
            }
        }
    }

    /** Loose channel match: channel "MILEY" for artist "Miley Cyrus" (one side's words all inside the other). */
    private fun tokensOverlap(artist: String, channel: String): Boolean {
        val artistTokens = artist.split(' ').filter { it.isNotEmpty() }.toSet()
        val channelTokens = channel.split(' ').filter { it.isNotEmpty() }.toSet()
        if (artistTokens.isEmpty() || channelTokens.isEmpty()) return false
        val shared = artistTokens.intersect(channelTokens)
        if (shared.none { it.length >= COMPACT_ARTIST_MIN }) return false
        return channelTokens.all { it in artistTokens } || artistTokens.all { it in channelTokens }
    }

    private const val MIN_TITLE_SIMILARITY = 0.7f
    private const val COMPACT_ARTIST_MIN = 4
}
