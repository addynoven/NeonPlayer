package com.lostf1sh.pixelplayeross.data.playlist

import com.lostf1sh.pixelplayeross.data.spotify.SpotifyPlaylistTrack
import kotlin.math.exp
import java.util.Locale

/**
 * Scores a YouTube search result against a Spotify track; the caller takes the best score at or
 * above [ACCEPT_SCORE] instead of hard accepting or rejecting on one string rule.
 *
 * Signals, strongest first:
 *  - duration: spotDL's smooth curve, 45 * exp(-0.1 * secondsOff); more than 8 s off is a hard
 *    reject unless the title is ~exact and the upload is a Topic / official-audio one;
 *  - title similarity (Dice over word tokens) after stripping artist names, feat/with credits,
 *    `- From "..."`, (Explicit Ver.), remaster tags, Official Video/Lyrics noise, punctuation,
 *    and mapping `&` to `and`;
 *  - artist gate: a Spotify artist must be named in the title or the channel, unless the title is
 *    exact and the duration within 2 s; Topic/VEVO channels add a bonus (ties go to Topic);
 *  - variant words (live, remix, karaoke, cover, sped up …) the Spotify title lacks are a heavy
 *    penalty (spotDL's forbidden words).
 * A loose title (0.5-0.7) is only accepted when the duration is within 3 s. Each accepted
 * candidate carries a [MatchConfidence] so the UI can list the shaky ones.
 *
 * The album signal other tools use is skipped: Spotify's embed page gives no album per track.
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
    data class MatchScore(
        val total: Int,
        val accepted: Boolean,
        val breakdown: String,
        /** Null when not [accepted]. */
        val confidence: MatchConfidence? = null
    )

    /** A candidate with its score; [best] picks the winner. */
    data class Ranked(val candidate: MatchCandidate, val score: MatchScore)

    fun score(track: SpotifyPlaylistTrack, candidate: MatchCandidate): MatchScore =
        score(track, candidate.title, candidate.channel, candidate.durationMs)

    /** Best accepted candidate; ties keep search order (so songs rank before videos). */
    fun best(track: SpotifyPlaylistTrack, candidates: List<MatchCandidate>): Ranked? {
        var best: Ranked? = null
        for (candidate in candidates) {
            val ranked = Ranked(candidate, score(track, candidate))
            if (ranked.score.accepted && (best == null || ranked.score.total > best.score.total)) best = ranked
        }
        return best
    }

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

        val seconds = durationDiff?.let { it / 1000.0 }
        val officialAudio = topic || candidateTitle.lowercase(Locale.ROOT).contains("audio")
        val exactTitle = similarity >= 0.999f
        val farOff = durationDiff != null && durationDiff > HARD_CUT_MS
        // Beyond the cut-off only an exact title on an auto-generated/official-audio upload survives.
        val cutOff = farOff && !(exactTitle && officialAudio)

        var total = (similarity * TITLE_POINTS).toInt()
        val parts = StringBuilder("title=%.2f".format(Locale.ROOT, similarity))
        if (seconds == null) {
            parts.append(" dur=?")
        } else if (farOff) {
            total -= 15
            parts.append(" dur=-15(%.1fs)".format(Locale.ROOT, seconds))
        } else {
            val points = Math.round(DURATION_POINTS * exp(-0.1 * seconds)).toInt()
            total += points
            parts.append(" dur=+$points(%.1fs)".format(Locale.ROOT, seconds))
        }
        if (artistKnown) { total += ARTIST_POINTS; parts.append(" artist=+$ARTIST_POINTS") } else parts.append(" artist=none")
        if (topic) { total += 10; parts.append(" topic=+10") }
        if (variant) { total -= 60; parts.append(" variant=-60") }
        parts.append(" total=$total")

        val durationClose = durationDiff != null && durationDiff <= CLOSE_MS
        // Artist gate: an exact title with a near-identical duration is evidence enough.
        val gateExempt = exactTitle && durationDiff != null && durationDiff <= GATE_EXEMPT_MS
        val accepted = when {
            cutOff -> { parts.append(" CUT(duration)"); false }
            similarity < MIN_LOOSE_SIMILARITY -> false
            // A looser title needs the duration to vouch for it.
            similarity < MIN_TITLE_SIMILARITY && !durationClose -> false
            // No Spotify artist to compare: only an exact title will do.
            track.artists.isEmpty() -> expected == candidate && !variant && !farOff
            !artistKnown && !gateExempt -> { parts.append(" GATE(artist)"); false }
            else -> total >= ACCEPT_SCORE
        }
        val confidence = if (!accepted) null else when {
            total >= HIGH_SCORE && durationClose && similarity >= MIN_TITLE_SIMILARITY && artistKnown && !farOff ->
                MatchConfidence.HIGH
            similarity < MIN_TITLE_SIMILARITY || !artistKnown || farOff || track.artists.isEmpty() ->
                MatchConfidence.LOW
            else -> MatchConfidence.MEDIUM
        }
        return MatchScore(total, accepted, parts.toString(), confidence)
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
    private const val DURATION_POINTS = 45
    private const val CLOSE_MS = 3_000L
    private const val GATE_EXEMPT_MS = 2_000L
    /** spotDL-style curve is cut hard beyond this. */
    private const val HARD_CUT_MS = 8_000L
    private const val HIGH_SCORE = 100
    /** Minimum [MatchScore.total] for a candidate to count as the track. */
    const val ACCEPT_SCORE = 60
    private const val COMPACT_ARTIST_MIN = 4
}
