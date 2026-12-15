package com.lostf1sh.pixelplayeross.data.spotify

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.NullAndEmptySource
import org.junit.jupiter.params.provider.ValueSource

/**
 * The sample files under src/test/resources/spotify are hand-written from the documented Web API
 * and share-page shapes. They were not captured from Spotify, so they pin our parser's behaviour
 * rather than Spotify's current output. Recapture them on a device if Spotify changes its pages.
 */
class SpotifyPlaylistParserTest {

    private val id = "37i9dQZF1DXcBWIGoYBM5M"

    @ParameterizedTest
    @ValueSource(
        strings = [
            "https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M",
            "https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M?si=abc123",
            "https://open.spotify.com/intl-de/playlist/37i9dQZF1DXcBWIGoYBM5M?si=abc123",
            "open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M#section",
            "spotify:playlist:37i9dQZF1DXcBWIGoYBM5M",
            "37i9dQZF1DXcBWIGoYBM5M",
            "   37i9dQZF1DXcBWIGoYBM5M  "
        ]
    )
    fun `extracts the playlist id from every shape a user pastes`(link: String) {
        assertEquals(id, SpotifyPlaylistParser.extractPlaylistId(link))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC",
            "https://open.spotify.com/album/1DFixLWuPkv3KT3TnV35m3",
            "https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5",
            "https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M!",
            "spotify:track:37i9dQZF1DXcBWIGoYBM5M",
            "not a link at all",
            "https://www.youtube.com/playlist?list=PL1234567890"
        ]
    )
    fun `rejects anything that is not a playlist id`(link: String) {
        assertNull(SpotifyPlaylistParser.extractPlaylistId(link))
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = ["   "])
    fun `rejects blank input`(link: String?) {
        assertNull(SpotifyPlaylistParser.extractPlaylistId(link ?: ""))
    }

    @Test
    fun `parses the first Web API page with its header and nested items`() {
        val page = SpotifyPlaylistParser.parseApiPage(sample("sample_api_page1.json"))

        assertEquals("Sample Road Trip", page.name)
        assertEquals("sample_owner", page.ownerName)
        assertEquals("https://i.scdn.co/image/sample-playlist-cover", page.coverUrl)
        assertTrue(page.nextUrl!!.contains("offset=3"))

        // The null track entry is dropped, the other two are kept in order.
        assertEquals(listOf("First Song", "Second Song"), page.tracks.map { it.title })
        val first = page.tracks[0]
        assertEquals(listOf("Artist One", "Artist Two"), first.artists)
        assertEquals("Album A", first.album)
        assertEquals(201_000L, first.durationMs)
        assertEquals("https://i.scdn.co/image/album-a", first.albumArtUrl)
    }

    @Test
    fun `a track with no album images has no art url and keeps its album name`() {
        val second = SpotifyPlaylistParser.parseApiPage(sample("sample_api_page1.json")).tracks[1]
        assertEquals("Album B", second.album)
        assertNull(second.albumArtUrl)
    }

    @Test
    fun `a later page carries tracks only and a null next link ends paging`() {
        val page = SpotifyPlaylistParser.parseApiPage(sample("sample_api_page2.json"))

        assertNull(page.name)
        assertNull(page.nextUrl)
        assertEquals(1, page.tracks.size)
        assertEquals("Third: Song (Remastered 2011)", page.tracks[0].title)
        assertEquals(245_000L, page.tracks[0].durationMs)
    }

    @Test
    fun `parses the share page trackList including a string-encoded artists field`() {
        val playlist = SpotifyPlaylistParser.parseSharePage(sample("sample_share_page.html"), id)

        assertEquals(id, playlist.id)
        assertEquals("Sample Road Trip", playlist.name)
        assertEquals("https://i.scdn.co/image/share-cover", playlist.coverUrl)
        assertEquals(2, playlist.tracks.size)

        val first = playlist.tracks[0]
        assertEquals("First Song", first.title)
        // artists arrives as a JSON string holding an array; it must still be read.
        assertEquals(listOf("Artist One", "Artist Two"), first.artists)
        assertEquals(201_000L, first.durationMs)
        assertEquals("https://i.scdn.co/image/album-a", first.albumArtUrl)
    }

    @Test
    fun `share page titles keep brackets and escaped quotes intact`() {
        val second = SpotifyPlaylistParser.parseSharePage(sample("sample_share_page.html"), id).tracks[1]

        // The bracket inside the title must not end the trackList early, and \" must unescape.
        assertEquals("Song [Live] \"quoted\"", second.title)
        assertEquals(listOf("Artist Three"), second.artists)
        assertNull(second.albumArtUrl)
    }

    @Test
    fun `a share page without a trackList is an unavailable error`() {
        val html = "<html><head><meta property=\"og:title\" content=\"X\"></head><body></body></html>"

        val error = assertThrows(SpotifyImportException::class.java) {
            SpotifyPlaylistParser.parseSharePage(html, id)
        }
        assertEquals(SpotifyFetchError.UNAVAILABLE, error.reason)
    }

    @Test
    fun `an empty share page trackList is reported as empty`() {
        val html = "window.x = {\"trackList\":[]};"

        val error = assertThrows(SpotifyImportException::class.java) {
            SpotifyPlaylistParser.parseSharePage(html, id)
        }
        assertEquals(SpotifyFetchError.EMPTY, error.reason)
    }

    @Test
    fun `falls back to the subtitle when a share track has no artists array`() {
        val tracks = SpotifyPlaylistParser.parseTrackList(
            """[{"title":"Duet","subtitle":"Ann, Ben , ,Cara"}]"""
        )
        assertEquals(listOf("Ann", "Ben", "Cara"), tracks.single().artists)
    }

    @Test
    fun `json array extraction skips brackets that sit inside strings and nested arrays`() {
        val html = """x={"trackList":[{"title":"a ] b [ c","n":[1,[2,3]]}],"after":true}"""

        val extracted = SpotifyPlaylistParser.extractJsonArrayAfter(html, "\"trackList\":")

        assertEquals("""[{"title":"a ] b [ c","n":[1,[2,3]]}]""", extracted)
    }

    @Test
    fun `json array extraction returns null when the marker is missing or not followed by an array`() {
        assertNull(SpotifyPlaylistParser.extractJsonArrayAfter("no marker here", "\"trackList\":"))
        assertNull(SpotifyPlaylistParser.extractJsonArrayAfter("\"trackList\": 5", "\"trackList\":"))
    }

    private fun sample(name: String): String =
        checkNotNull(javaClass.classLoader?.getResource("spotify/$name")) { "missing fixture $name" }
            .readText()
}
