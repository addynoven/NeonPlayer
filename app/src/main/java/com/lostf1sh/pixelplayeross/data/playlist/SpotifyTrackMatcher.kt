package com.lostf1sh.pixelplayeross.data.playlist

import com.lostf1sh.pixelplayeross.data.spotify.SpotifyPlaylistTrack
import java.util.Locale

/**
 * Scores a YouTube search result against a Spotify track; the caller takes the best score at or
 * above [ACCEPT_SCORE] instead of hard accepting or rejecting on one string rule.
 *
 * Signals, strongest first:
 *  - duration: within ~3 s of Spotify's is a big bonus, beyond ~10 s a penalty;
 *  - title similarity (Dice over word tokens) after stripping artist names, feat/with credits,
 *    `- From "..."`, (Explicit Ver.), remaster tags, Official Video/Lyrics noise, punctuation,
 *    and mapping `&` to `and`;
 *  - artist: named in the title ("Artist - Song") or in the channel (Topic/VEVO count extra);
 *  - variant words (live, remix, karaoke, cover, sped up …) the Spotify title lacks are a heavy
 *    penalty.
 * A loose title (0.5-0.7) is only accepted when the duration matches closely; with a close
 * duration and a good title, a missing artist is forgiven.
 */
object SpotifyTrackMatcher {

    /** Words that name a different recording. Rejected unless the Spotify title has them too. */
    private val VARIANT_WORDS = setOf(
        "remix", "cover", "karaoke", "instrumental", "acoustic", "live", "slowed", "reverb",
        "nightcore", "sped", "speed", "8d", "edit", "extended", "tribute", "bootleg", "mix",
        "sessions", "session", "unplugged", "demo", "mashup"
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
    /** `- From "Black Panther: The Album"` style Spotify suffix. */
    private val FROM_SUFFIX = Regex("\\s-\\s*from\\s.*$")
    /** "(Explicit Ver.)", "[Clean Version]", "(Explicit)". */
    private val EXPLICIT_TAG = Regex("[(\\[]\\s*(explicit|clean)(\\s+(ver\\.?|version))?\\s*[)\\]]")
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

    /** Result of scoring one candidate; [breakdown] is what the debug log prints. */
    data class MatchScore(val total: Int, val accepted: Boolean, val breakdown: String)

    fun accepts(
        track: SpotifyPlaylistTrack,
        candidateTitle: String,
        candidateArtistText: String,
        candidateDurationMs: Long = 0L
    ): Boolean = score(track, candidateTitle, candidateArtistText, candidateDurationMs).accepted

    /** Null when the candidate scores as a match, otherwise the score breakdown (for logs and tests). */
    fun rejection(
        track: SpotifyPlaylistTrack,
        candidateTitle: String,
        candidateArtistText: String,
        candidateDurationMs: Long = 0L
    ): String? = score(track, candidateTitle, candidateArtistText, candidateDurationMs)
        .takeIf { !it.accepted }?.breakdown

    fun score(
        track: SpotifyPlaylistTrack,
        candidateTitle: String,
        candidateArtistText: String,
        candidateDurationMs: Long = 0L
    ): MatchScore {
        val expected = normalize(track.title)
        val normalizedCandidate = normalize(candidateTitle)
        val candidate = stripArtists(normalizedCandidate, track.artists, expected)
        if (expected.isEmpty() || candidate.isEmpty()) return MatchScore(0, false, "blank title")

        val similarity = titleSimilarity(expected, candidate)
        val namesArtist = candidate != normalizedCandidate
        val channelAgrees = artistAgrees(track.artists, candidateArtistText)
        val artistKnown = namesArtist || channelAgrees
        val topic = channelAgrees && isAutoGeneratedChannel(candidateArtistText)
        val variant = hasUnnamedVariant(expected, candidate)
        val durationDiff = durationDiffMs(track.durationMs, candidateDurationMs)

        var total = (similarity * TITLE_POINTS).toInt()
        val parts = StringBuilder("title=%.2f".format(Locale.ROOT, similarity))
        when {
            durationDiff == null -> parts.append(" dur=?")
            durationDiff <= CLOSE_MS -> { total += 40; parts.append(" dur=+40(${durationDiff / 1000.0}s)") }
            durationDiff <= NEAR_MS -> { total += 15; parts.append(" dur=+15(${durationDiff / 1000.0}s)") }
            durationDiff <= FAR_MS -> { total -= 25; parts.append(" dur=-25(${durationDiff / 1000.0}s)") }
            else -> { total -= 40; parts.append(" dur=-40(${durationDiff / 1000.0}s)") }
        }
        if (artistKnown) { total += ARTIST_POINTS; parts.append(" artist=+$ARTIST_POINTS") } else parts.append(" artist=none")
        if (topic) { total += 10; parts.append(" topic=+10") }
        if (variant) { total -= 60; parts.append(" variant=-60") }
        parts.append(" total=$total")

        val durationClose = durationDiff != null && durationDiff <= CLOSE_MS
        val accepted = when {
            similarity < MIN_LOOSE_SIMILARITY -> false
            // A looser title needs the duration to vouch for it.
            similarity < MIN_TITLE_SIMILARITY && !durationClose -> false
            // No Spotify artist to compare: only an exact title will do.
            track.artists.isEmpty() -> expected == candidate && !variant && (durationDiff == null || durationDiff <= FAR_MS)
            else -> total >= ACCEPT_SCORE
        }
        return MatchScore(total, accepted, parts.toString())
    }

    /** Lowercases, drops YouTube decorations, guest credits and punctuation, collapses spaces. */
    fun normalize(raw: String): String = raw
        .lowercase(Locale.ROOT)
        .replace(DECORATION, " ")
        .replace(GUEST_BRACKET, " ")
        .replace(REMASTER_SUFFIX, "")
        .replace(FROM_SUFFIX, "")
        .replace(EXPLICIT_TAG, " ")
        .replace("&", " and ")
        .replace(GUEST_TAIL, "")
        .replace(NON_TEXT, " ")
        .replace(SPACES, " ")
        .trim()
        .replace(TRAILING_NOISE, "")
        .trim()

    /**
     * "ed sheeran perfect" -> "perfect": YouTube uploads name the artist in the title. Each artist
     * is removed once as a whole phrase; if the Spotify title itself contains the name ("Killer
     * Queen"), only a leading occurrence is removed.
     */
    private fun stripArtists(candidate: String, artists: List<String>, expected: String): String {
        var result = candidate
        for (artist in artists) {
            val name = normalize(artist)
            if (name.isEmpty()) continue
            val inTitle = " $expected ".contains(" $name ")
            val padded = " $result "
            val at = padded.indexOf(" $name ")
            if (at < 0) continue
            if (inTitle && at != 0) continue
            val removed = (padded.substring(0, at) + " " + padded.substring(at + name.length + 2))
                .replace(SPACES, " ").trim()
            if (removed.isNotBlank()) result = removed
        }
        return result
    }

    private fun isAutoGeneratedChannel(channel: String): Boolean {
        val text = channel.lowercase(Locale.ROOT)
        return text.contains("topic") || text.contains("vevo")
    }

    private fun durationDiffMs(spotifyMs: Long, candidateMs: Long): Long? =
        if (spotifyMs <= 0L || candidateMs <= 0L) null else kotlin.math.abs(spotifyMs - candidateMs)

    private fun titleSimilarity(expected: String, candidate: String): Float {
        if (expected == candidate) return 1f
        val expectedTokens = expected.split(' ').toSet()
        val candidateTokens = candidate.split(' ').toSet()
        val common = expectedTokens.intersect(candidateTokens).size
        return 2f * common / (expectedTokens.size + candidateTokens.size)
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
    private const val MIN_LOOSE_SIMILARITY = 0.5f
    private const val TITLE_POINTS = 50
    private const val ARTIST_POINTS = 30
    private const val CLOSE_MS = 3_000L
    private const val NEAR_MS = 10_000L
    private const val FAR_MS = 30_000L
    /** Minimum [MatchScore.total] for a candidate to count as the track. */
    const val ACCEPT_SCORE = 60
    private const val COMPACT_ARTIST_MIN = 4
}
