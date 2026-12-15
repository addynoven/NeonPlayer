package com.lostf1sh.pixelplayeross.data.playlist

import com.lostf1sh.pixelplayeross.data.spotify.SpotifyPlaylistTrack
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

class SpotifyTrackMatcherTest {

    private val shapeOfYou = track("Shape of You", "Ed Sheeran")

    @Test
    fun `accepts the official upload, with the uploader's VEVO name and decorations`() {
        assertTrue(
            SpotifyTrackMatcher.accepts(
                shapeOfYou,
                candidateTitle = "Ed Sheeran - Shape of You (Official Video)",
                candidateArtistText = "EdSheeranVEVO"
            )
        )
    }

    @Test
    fun `accepts the auto-generated topic channel`() {
        assertTrue(
            SpotifyTrackMatcher.accepts(
                shapeOfYou,
                candidateTitle = "Shape of You",
                candidateArtistText = "Ed Sheeran - Topic"
            )
        )
    }

    @ParameterizedTest
    @CsvSource(
        "Shape of You (Acoustic Version)",
        "Shape of You (Remix)",
        "Shape of You (Live at Wembley)",
        "Shape of You (Karaoke Version)",
        "Shape of You (Slowed + Reverb)",
        "Shape of You (Nightcore)"
    )
    fun `rejects a variant the Spotify title does not name`(candidateTitle: String) {
        assertFalse(SpotifyTrackMatcher.accepts(shapeOfYou, candidateTitle, "Ed Sheeran"))
    }

    @Test
    fun `accepts a variant word the Spotify title itself contains`() {
        val live = track("Live Forever", "Oasis")
        assertTrue(SpotifyTrackMatcher.accepts(live, "Oasis - Live Forever", "Oasis"))
    }

    @Test
    fun `rejects a different artist even when the title matches exactly`() {
        assertFalse(SpotifyTrackMatcher.accepts(shapeOfYou, "Shape of You", "Some Cover Band"))
    }

    @Test
    fun `a short artist name must match a whole word, not a substring`() {
        val sia = track("Chandelier", "Sia")
        assertFalse(SpotifyTrackMatcher.accepts(sia, "Chandelier", "Siamese Dreams Fan Club"))
        assertTrue(SpotifyTrackMatcher.accepts(sia, "Chandelier", "Sia - Topic"))
    }

    @Test
    fun `rejects a longer title that only starts with the expected words`() {
        // "Love" by Taylor Swift must not take "Love Story" by the same artist.
        val love = track("Love", "Taylor Swift")
        assertFalse(SpotifyTrackMatcher.accepts(love, "Love Story", "Taylor Swift"))
    }

    @Test
    fun `accepts a title that adds only a lyric-video tag`() {
        assertTrue(SpotifyTrackMatcher.accepts(shapeOfYou, "Shape of You lyric video", "Ed Sheeran"))
    }

    @Test
    fun `a track with no artist metadata needs an exact normalized title`() {
        val intro = SpotifyPlaylistTrack(title = "Intro", artists = emptyList(), album = null, durationMs = 0)

        assertTrue(SpotifyTrackMatcher.accepts(intro, "Intro (Official Audio)", "Anybody"))
        assertFalse(SpotifyTrackMatcher.accepts(intro, "Intro Skit", "Anybody"))
    }

    @Test
    fun `a blank candidate title is never a match`() {
        assertFalse(SpotifyTrackMatcher.accepts(shapeOfYou, "   ", "Ed Sheeran"))
        assertFalse(SpotifyTrackMatcher.accepts(shapeOfYou, "(Official Video)", "Ed Sheeran"))
    }

    @ParameterizedTest
    @CsvSource(
        "'Song (Official Music Video) [HD]', song",
        "'Don''t Stop Me Now (2011 Remaster)', don t stop me now",
        "'Café Noir (Lyrics)', café noir",
        "'Hello, World!', hello world",
        "'Track [Official Visualizer]', track"
    )
    fun `normalize drops YouTube decorations and punctuation but keeps remix tags`(raw: String, expected: String) {
        assertEquals(expected, SpotifyTrackMatcher.normalize(raw))
    }

    @Test
    fun `normalize keeps a remix tag because it names a different recording`() {
        assertEquals("song remix", SpotifyTrackMatcher.normalize("Song (Remix)"))
    }

    @Test
    fun `the first query is artist then title, the retry query is the bare title`() {
        val track = track("Shape of You", "Ed Sheeran", "Other Guest")

        assertEquals("Ed Sheeran Shape of You", SpotifyTrackMatcher.primaryQuery(track))
        assertEquals("Shape of You", SpotifyTrackMatcher.retryQuery(track))
    }

    @ParameterizedTest
    @CsvSource(
        "Blinding Lights, The Weeknd, The Weeknd - Blinding Lights (Official Audio), The Weeknd",
        "Starboy, The Weeknd, The Weeknd - Starboy ft. Daft Punk (Official Video), TheWeekndVEVO",
        "One Dance, Drake, Drake - One Dance (Lyrics) ft. Wizkid & Kyla, Drake",
        "Perfect, Ed Sheeran, Ed Sheeran - Perfect (Official Music Video), Ed Sheeran",
        "Perfect, Ed Sheeran, Perfect, Ed Sheeran - Topic",
        "Die With A Smile, Lady Gaga, Lady Gaga - Die With A Smile (Official Music Video), Lady Gaga",
        "Die With A Smile, Lady Gaga, Die With A Smile Official Video, Lady Gaga"
    )
    fun `accepts uploads titled with the artist prefix or trailing tags (the 47 misses)`(
        title: String, artist: String, candidate: String, channel: String
    ) {
        assertTrue(SpotifyTrackMatcher.accepts(track(title, artist), candidate, channel))
    }

    @Test
    fun `guest credits and remaster suffixes on the Spotify title are ignored`() {
        val song = track("Starboy (feat. Daft Punk)", "The Weeknd")
        assertTrue(SpotifyTrackMatcher.accepts(song, "The Weeknd - Starboy", "The Weeknd"))
        val remaster = track("Don't Stop Me Now - Remastered 2011", "Queen")
        assertTrue(SpotifyTrackMatcher.accepts(remaster, "Don't Stop Me Now", "Queen Official"))
    }

    @Test
    fun `stripping the artist does not let a different song through`() {
        val love = track("Love", "Taylor Swift")
        assertFalse(SpotifyTrackMatcher.accepts(love, "Taylor Swift - Love Story", "Taylor Swift"))
        assertFalse(SpotifyTrackMatcher.accepts(track("Perfect", "Ed Sheeran"), "Ed Sheeran - Perfect (Remix)", "Ed Sheeran"))
    }

    @Test
    fun `rejection explains why a candidate is turned down`() {
        val reason = SpotifyTrackMatcher.rejection(shapeOfYou, "Shape of You", "Some Cover Band")
        assertTrue(reason!!.contains("artist=none"))
        assertEquals(null, SpotifyTrackMatcher.rejection(shapeOfYou, "Shape of You", "Ed Sheeran"))
    }

    @Test
    fun `query forms are artist title, title artist and artist dash title`() {
        assertEquals("Ed Sheeran Perfect", SpotifyTrackMatcher.primaryQuery(shapeOfYou.copy(title = "Perfect")))
        assertEquals("Perfect Ed Sheeran", SpotifyTrackMatcher.swappedQuery(shapeOfYou.copy(title = "Perfect")))
        assertEquals("Ed Sheeran - Perfect", SpotifyTrackMatcher.dashedQuery(shapeOfYou.copy(title = "Perfect")))
    }

    @ParameterizedTest
    @CsvSource(
        "Flowers, Miley Cyrus, Miley Cyrus - Flowers (Official Video), MILEY",
        "Flowers, Miley Cyrus, Miley Cyrus - Flowers (Lyrics), 7clouds",
        "Dreams - 2004 Remaster, Fleetwood Mac, Fleetwood Mac - Dreams (Lyrics), 7clouds",
        "Dreams - 2004 Remaster, Fleetwood Mac, Dreams, Fleetwood Mac - Topic",
        "Blinding Lights, The Weeknd, Blinding Lights (Official Audio), The Weeknd",
        "Flowers, Miley Cyrus, Flowers (Official Video), MILEY"
    )
    fun `accepts official uploads from a channel that is not the artist`(
        title: String, artist: String, candidate: String, channel: String
    ) {
        assertTrue(SpotifyTrackMatcher.accepts(track(title, artist), candidate, "$channel $channel"))
    }

    @ParameterizedTest
    @CsvSource(
        "Flowers, Miley Cyrus, Miley Cyrus - Flowers (Backyard Sessions), MILEY",
        "Flowers, Miley Cyrus, Miley Cyrus - Flowers (Live), MILEY",
        "Flowers, Miley Cyrus, Miley Cyrus - Flowers (Karaoke Version), 7clouds",
        "Flowers, Miley Cyrus, Miley Cyrus - Flowers (Sped Up), 7clouds",
        "Flowers, Miley Cyrus, Miley Cyrus - Flowers (Cover), SomeSinger",
        "Flowers, Miley Cyrus, Flowers (Lyrics), 7clouds",
        "Flowers, Miley Cyrus, Flowers, Jessie Ware",
        "Dreams, Fleetwood Mac, Dreams, The Cranberries"
    )
    fun `still rejects variants and unrelated channels without the artist in the title`(
        title: String, artist: String, candidate: String, channel: String
    ) {
        assertFalse(SpotifyTrackMatcher.accepts(track(title, artist), candidate, "$channel $channel"))
    }

    // --- The four misses from the phone log (run 4) ---

    @Test
    fun `and and ampersand are the same in artist names`() {
        val song = track("Till the End of Time", "Chris Johnson and the Hollywood Hillbillies")
        assertTrue(
            SpotifyTrackMatcher.accepts(
                song, "Chris Johnson & The Hollywood Hillbillies - Till The End Of Time (Official Video)",
                "Rustbelt Electric Records"
            )
        )
        assertTrue(
            SpotifyTrackMatcher.accepts(song, "Till the End of Time", "Chris Johnson & The Hollywood Hillbillies - Topic")
        )
    }

    @Test
    fun `from-album suffix and with-credit are stripped from the Spotify title`() {
        val song = track("All The Stars (with SZA) - From \"Black Panther: The Album\"", "Kendrick Lamar", "SZA")
        assertTrue(SpotifyTrackMatcher.accepts(song, "Kendrick Lamar, SZA - All The Stars", "Kendrick Lamar"))
    }

    @Test
    fun `a label topic upload with the exact title and matching duration is accepted`() {
        val song = track("Champagne to me", "Christian Schaeffer", durationMs = 203_000L)
        assertTrue(SpotifyTrackMatcher.accepts(song, "Champagne to me", "Release - Topic", 203_900L))
        // Same upload without a duration to vouch for it stays rejected.
        assertFalse(SpotifyTrackMatcher.accepts(song, "Champagne to me", "Release - Topic"))
    }

    @Test
    fun `explicit tag, feat credit and a Hangul artist alias do not hide a track when the duration matches`() {
        val song = track("Seven (feat. Latto) (Explicit Ver.)", "Jung Kook", "Latto", durationMs = 184_000L)
        assertTrue(
            SpotifyTrackMatcher.accepts(song, "정국 (Jung Kook) Seven (feat. Latto) Official MV", "HYBE LABELS", 185_000L)
        )
    }

    // --- Duration and variant behaviour ---

    @Test
    fun `a wrong duration sinks an otherwise good title`() {
        val song = track("Perfect", "Ed Sheeran", durationMs = 263_000L)
        assertTrue(SpotifyTrackMatcher.accepts(song, "Ed Sheeran - Perfect (Official Audio)", "Ed Sheeran", 263_500L))
        assertFalse(SpotifyTrackMatcher.accepts(song, "Ed Sheeran - Perfect", "Ed Sheeran", 480_000L))
    }

    @Test
    fun `a matching duration does not rescue a live, cover or remix`() {
        val song = track("Flowers", "Miley Cyrus", durationMs = 200_000L)
        listOf(
            "Miley Cyrus - Flowers (Live)",
            "Flowers (Cover) - Miley Cyrus",
            "Miley Cyrus - Flowers (Sped Up)",
            "Miley Cyrus - Flowers (Remix)"
        ).forEach { title ->
            assertFalse(SpotifyTrackMatcher.accepts(song, title, "Miley Cyrus", 200_500L), title)
        }
    }

    @Test
    fun `a similar title of a different song is rejected even from the right artist`() {
        val love = track("Love", "Taylor Swift", durationMs = 200_000L)
        assertFalse(SpotifyTrackMatcher.accepts(love, "Taylor Swift - Love Story", "Taylor Swift", 235_000L))
        val dreams = track("Dreams", "Fleetwood Mac", durationMs = 257_000L)
        assertFalse(SpotifyTrackMatcher.accepts(dreams, "Dreams Come True (Remix)", "Fleetwood Mac", 300_000L))
    }

    @Test
    fun `an artist name inside the Spotify title is not stripped away`() {
        val song = track("Killer Queen", "Queen")
        assertTrue(SpotifyTrackMatcher.accepts(song, "Queen - Killer Queen (Official Video)", "Queen Official"))
    }

    @Test
    fun `the topic upload outscores an equal lyric upload`() {
        val song = track("Dreams", "Fleetwood Mac", durationMs = 257_000L)
        val topic = SpotifyTrackMatcher.score(song, "Dreams", "Fleetwood Mac - Topic", 257_000L)
        val lyrics = SpotifyTrackMatcher.score(song, "Fleetwood Mac - Dreams (Lyrics)", "7clouds", 257_000L)
        assertTrue(topic.total > lyrics.total)
    }

    // --- Hard duration cut-off, smooth curve, artist gate, confidence ---

    @Test
    fun `more than 8 s off is cut unless the title is exact on a Topic or official audio upload`() {
        val song = track("Perfect", "Ed Sheeran", durationMs = 263_000L)
        // A music video with a long intro: right title, right artist, 12 s longer.
        assertFalse(SpotifyTrackMatcher.accepts(song, "Ed Sheeran - Perfect (Official Music Video)", "Ed Sheeran", 275_000L))
        // The auto-generated Topic upload of the same song, 9 s off, is still allowed (but only LOW).
        val topic = SpotifyTrackMatcher.score(song, "Perfect", "Ed Sheeran - Topic", 272_000L)
        assertTrue(topic.accepted)
        assertEquals(MatchConfidence.LOW, topic.confidence)
        // 9 s off with a loose title is cut.
        assertFalse(SpotifyTrackMatcher.accepts(song, "Ed Sheeran - Perfect (Acoustic Cover)", "Ed Sheeran - Topic", 272_000L))
    }

    @Test
    fun `the duration bonus decays smoothly with the seconds off`() {
        val song = track("Perfect", "Ed Sheeran", durationMs = 263_000L)
        val totals = listOf(0L, 2_000L, 5_000L, 8_000L).map { off ->
            SpotifyTrackMatcher.score(song, "Ed Sheeran - Perfect", "Ed Sheeran", 263_000L + off).total
        }
        assertEquals(totals.sortedDescending(), totals)
        assertEquals(totals.distinct().size, totals.size)
    }

    @Test
    fun `artist gate rejects a stranger unless the title is exact and the duration within 2 s`() {
        val song = track("Dreams", "Fleetwood Mac", durationMs = 257_000L)
        assertTrue(SpotifyTrackMatcher.accepts(song, "Dreams", "Random Uploader", 258_000L))
        assertFalse(SpotifyTrackMatcher.accepts(song, "Dreams", "Random Uploader", 260_500L))
        assertFalse(SpotifyTrackMatcher.accepts(song, "Dreams (Lyrics)", "Random Uploader"))
        // Any one artist of several is enough.
        val duo = track("All The Stars", "Kendrick Lamar", "SZA", durationMs = 232_000L)
        assertTrue(SpotifyTrackMatcher.accepts(duo, "All The Stars", "SZA - Topic", 232_500L))
    }

    @Test
    fun `confidence is HIGH, MEDIUM or LOW`() {
        val song = track("Perfect", "Ed Sheeran", durationMs = 263_000L)
        val high = SpotifyTrackMatcher.score(song, "Perfect", "Ed Sheeran - Topic", 263_400L)
        assertEquals(MatchConfidence.HIGH, high.confidence)

        // No duration to check: accepted by title + artist, but not HIGH.
        val medium = SpotifyTrackMatcher.score(song, "Ed Sheeran - Perfect (Official Video)", "Ed Sheeran")
        assertEquals(MatchConfidence.MEDIUM, medium.confidence)

        // Exact title and duration but no artist evidence: only the gate exemption lets it in.
        val low = SpotifyTrackMatcher.score(song, "Perfect", "Random Uploader", 263_900L)
        assertEquals(MatchConfidence.LOW, low.confidence)

        val rejected = SpotifyTrackMatcher.score(song, "Perfect (Live)", "Ed Sheeran")
        assertEquals(null, rejected.confidence)
    }

    @Test
    fun `best takes the highest score and the earlier candidate on a tie`() {
        val song = track("Dreams", "Fleetwood Mac", durationMs = 257_000L)
        val first = candidate("a", "Dreams", "Fleetwood Mac - Topic", 257_000L)
        val twin = first.copy(id = "b")
        val worse = candidate("c", "Fleetwood Mac - Dreams (Lyrics)", "7clouds", 259_000L)
        assertEquals("a", SpotifyTrackMatcher.best(song, listOf(worse, first, twin))!!.candidate.id)
        assertEquals("a", SpotifyTrackMatcher.best(song, listOf(first, twin))!!.candidate.id)
        assertEquals(null, SpotifyTrackMatcher.best(song, listOf(candidate("x", "Other Song", "Nobody", 100_000L))))
    }

    private fun candidate(id: String, title: String, channel: String, durationMs: Long) = MatchCandidate(
        id = id, title = title, channel = channel, durationMs = durationMs, sourceName = "Test",
        song = com.lostf1sh.pixelplayeross.data.model.Song.emptySong().copy(id = id, title = title)
    )

    private fun track(title: String, vararg artists: String, durationMs: Long = 0L) = SpotifyPlaylistTrack(
        title = title,
        artists = artists.toList(),
        album = null,
        durationMs = durationMs
    )
}
