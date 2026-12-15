package com.lostf1sh.pixelplayeross.data.soundcloud

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class SoundCloudIdsTest {

    @Test
    fun `ids stay in their own bands above jellyfin and youtube`() {
        val song = SoundCloudIds.songId("artist/track")
        val artist = SoundCloudIds.artistId("Some Artist")
        val album = SoundCloudIds.albumId("SoundCloud")
        assertThat(song).isAtLeast(16_000_000_000_000L)
        assertThat(song).isLessThan(17_000_000_000_000L)
        assertThat(artist).isAtLeast(17_000_000_000_000L)
        assertThat(artist).isLessThan(18_000_000_000_000L)
        assertThat(album).isAtLeast(18_000_000_000_000L)
        assertThat(album).isLessThan(19_000_000_000_000L)
    }

    @Test
    fun `song ids are stable and case insensitive`() {
        assertThat(SoundCloudIds.songId("Artist/Track")).isEqualTo(SoundCloudIds.songId("artist/track"))
        assertThat(SoundCloudIds.songId("a/b")).isNotEqualTo(SoundCloudIds.songId("a/c"))
    }

    @Test
    fun `track ref from links and uris`() {
        val expected = "some-artist/my_track-1"
        listOf(
            "https://soundcloud.com/Some-Artist/My_Track-1",
            "https://www.soundcloud.com/some-artist/my_track-1?si=abc&utm_source=clipboard",
            "https://m.soundcloud.com/some-artist/my_track-1/",
            "soundcloud.com/some-artist/my_track-1",
            "soundcloud://some-artist/my_track-1",
            "some-artist/my_track-1",
            "  https://soundcloud.com/some-artist/my_track-1#t=30  "
        ).forEach { assertThat(SoundCloudIds.trackRefOf(it)).isEqualTo(expected) }
    }

    @Test
    fun `non track links give no ref`() {
        listOf(
            "https://soundcloud.com/some-artist",
            "https://soundcloud.com/some-artist/sets/mix",
            "https://soundcloud.com/some-artist/likes",
            "https://soundcloud.com/discover/sets",
            "https://soundcloud.com/search/sounds",
            "https://youtube.com/some-artist/track",
            "https://evilsoundcloud.com/a/b",
            "https://soundcloud.com.evil.example/a/b",
            "not a link",
            ""
        ).forEach { assertThat(SoundCloudIds.trackRefOf(it)).isNull() }
    }

    @Test
    fun `uri round trip`() {
        val uri = SoundCloudIds.uriOf("a/b")
        assertThat(uri).isEqualTo("soundcloud://a/b")
        assertThat(SoundCloudIds.refOfUri(uri)).isEqualTo("a/b")
        assertThat(SoundCloudIds.refOfUri("youtube://dQw4w9WgXcQ")).isNull()
        assertThat(SoundCloudIds.permalinkOf("a/b")).isEqualTo("https://soundcloud.com/a/b")
    }

    @Test
    fun `proxy id is one path segment and round trips`() {
        assertThat(SoundCloudIds.proxyIdOf("a/b")).isEqualTo("a~b")
        assertThat(SoundCloudIds.refOfProxyId("a~b")).isEqualTo("a/b")
        assertThat(SoundCloudIds.refOfProxyId("a~b~c")).isNull()
        assertThat(SoundCloudIds.refOfProxyId("ab")).isNull()
    }

    @Test
    fun `playlist links`() {
        assertThat(SoundCloudIds.isPlaylistLink("https://soundcloud.com/user/sets/my-mix")).isTrue()
        assertThat(SoundCloudIds.isPlaylistLink("soundcloud.com/user/sets/my-mix?si=1")).isTrue()
        assertThat(SoundCloudIds.isPlaylistLink("https://soundcloud.com/user/track")).isFalse()
        assertThat(SoundCloudIds.isPlaylistLink("https://soundcloud.com/user/sets")).isFalse()
        assertThat(SoundCloudIds.isPlaylistLink("https://example.com/user/sets/mix")).isFalse()
    }
}
