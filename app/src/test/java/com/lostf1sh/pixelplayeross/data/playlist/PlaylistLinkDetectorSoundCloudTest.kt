package com.lostf1sh.pixelplayeross.data.playlist

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class PlaylistLinkDetectorSoundCloudTest {

    @Test
    fun `soundcloud set links and short links are detected`() {
        listOf(
            "https://soundcloud.com/some-user/sets/my-mix",
            "https://soundcloud.com/some-user/sets/my-mix?si=abc123&utm_source=clipboard",
            "https://m.soundcloud.com/some-user/sets/my-mix",
            "soundcloud.com/some-user/sets/my-mix",
            "https://on.soundcloud.com/AbC123xyz",
            "  https://on.soundcloud.com/AbC123xyz  "
        ).forEach { assertEquals(PlaylistImportSource.SOUNDCLOUD, PlaylistLinkDetector.detect(it), it) }
    }

    @Test
    fun `soundcloud links that are not a playlist are not detected`() {
        listOf(
            "https://soundcloud.com/some-user",
            "https://soundcloud.com/some-user/some-track",
            "https://soundcloud.com/some-user/sets",
            "https://on.soundcloud.com/"
        ).forEach { assertNull(PlaylistLinkDetector.detect(it), it) }
    }

    @Test
    fun `other services still route as before`() {
        assertEquals(
            PlaylistImportSource.YOUTUBE,
            PlaylistLinkDetector.detect("https://www.youtube.com/playlist?list=PLrAXtmErZgOeiKm4sgNOknGvNjby9efdf")
        )
        assertEquals(
            PlaylistImportSource.SPOTIFY,
            PlaylistLinkDetector.detect("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M")
        )
    }
}
