package com.lostf1sh.pixelplayeross.data.playlist

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.NullAndEmptySource
import org.junit.jupiter.params.provider.ValueSource

class PlaylistLinkDetectorTest {

    @ParameterizedTest
    @ValueSource(
        strings = [
            "https://www.youtube.com/playlist?list=PLAFA884C3B5DC349D",
            "https://youtube.com/playlist?list=PLAFA884C3B5DC349D",
            "https://m.youtube.com/playlist?list=PLAFA884C3B5DC349D",
            "https://www.youtube.com/playlist?list=PLAFA884C3B5DC349D&si=abc123",
            "https://www.youtube.com/playlist?list=PLAFA884C3B5DC349D#top",
            "https://www.youtube.com/playlist?list=UUAFA884C3B5DC349D",
            "https://music.youtube.com/playlist?list=OLAK5uy_kExampleId123",
            "https://music.youtube.com/watch?v=dQw4w9WgXcQ&list=RDAMVMdQw4w9WgXcQ",
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=PLAFA884C3B5DC349D&index=2",
            "https://youtu.be/dQw4w9WgXcQ?list=PLAFA884C3B5DC349D",
            "youtu.be/dQw4w9WgXcQ?list=PLAFA884C3B5DC349D",
            "  https://www.youtube.com/playlist?list=PLAFA884C3B5DC349D  ",
            "https://www.youtube.com/playlist?list=PLAFA884C3B5DC349D\n",
            "PLAFA884C3B5DC349D",
            "VLPLAFA884C3B5DC349D",
        ]
    )
    fun `YouTube playlist links and ids are recognized as YouTube`(link: String) {
        assertEquals(PlaylistImportSource.YOUTUBE, PlaylistLinkDetector.detect(link))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M",
            "https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M?si=abcdef",
            "https://open.spotify.com/intl-de/playlist/37i9dQZF1DXcBWIGoYBM5M?si=abcdef",
            "open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M",
            "  https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M  ",
            "spotify:playlist:37i9dQZF1DXcBWIGoYBM5M",
            "37i9dQZF1DXcBWIGoYBM5M",
        ]
    )
    fun `Spotify playlist links, URIs and ids are recognized as Spotify`(link: String) {
        assertEquals(PlaylistImportSource.SPOTIFY, PlaylistLinkDetector.detect(link))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC",
            "https://open.spotify.com/album/1DFixLWuPkv3KT3TnV35m3",
            "https://open.spotify.com/playlist/short",
            "https://open.spotify.com/",
            "spotify:track:4uLU6hMCjMI75M1A2tKUQC",
            "spotify",
            "spotify.com",
        ]
    )
    fun `Spotify links that are not playlists are not recognized`(link: String) {
        assertNull(PlaylistLinkDetector.detect(link))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            "https://youtu.be/dQw4w9WgXcQ",
            "https://www.youtube.com",
            "https://www.youtube.com/playlist?list=PL123",
            "https://www.youtube.com/playlist?list=",
            "https://example.com/playlist?list=PLAFA884C3B5DC349D",
            "https://music.apple.com/playlist/pl.u-abc",
            "youtube playlist",
            "need for speed most wanted soundtrack",
            "PL",
            "37i9dQZF1DXcBWIGoYBM5M!",
            "   \t  ",
        ]
    )
    fun `junk and links from other services are not recognized`(link: String) {
        assertNull(PlaylistLinkDetector.detect(link))
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = ["   ", "\n"])
    fun `blank input is not recognized`(link: String?) {
        assertNull(PlaylistLinkDetector.detect(link ?: ""))
    }
}
