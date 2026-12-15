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
        assertTrue(reason!!.startsWith("artist mismatch"))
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

    private fun track(title: String, vararg artists: String) = SpotifyPlaylistTrack(
        title = title,
        artists = artists.toList(),
        album = null,
        durationMs = 0L
    )
}
