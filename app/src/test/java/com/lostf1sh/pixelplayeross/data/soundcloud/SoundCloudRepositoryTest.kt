package com.lostf1sh.pixelplayeross.data.soundcloud

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.schabi.newpipe.extractor.exceptions.GeographicRestrictionException
import org.schabi.newpipe.extractor.exceptions.SoundCloudGoPlusContentException
import java.io.IOException

class SoundCloudRepositoryTest {

    private class FakeSource(
        var tracks: List<SoundCloudTrack> = emptyList(),
        var streams: List<SoundCloudAudioStream> = emptyList(),
        var failure: Throwable? = null
    ) : SoundCloudSource {
        var lastQuery: String? = null
        var lastStreamUrl: String? = null
        override fun search(query: String): List<SoundCloudTrack> {
            failure?.let { throw it }
            lastQuery = query
            return tracks
        }
        override fun playlist(url: String, maxItems: Int): SoundCloudPlaylist {
            failure?.let { throw it }
            return SoundCloudPlaylist(url, "Mix", "owner", null, tracks.take(maxItems))
        }
        override fun audioStreams(trackUrl: String): List<SoundCloudAudioStream> {
            failure?.let { throw it }
            lastStreamUrl = trackUrl
            return streams
        }
    }

    private val track = SoundCloudTrack("a/b", "T", "A", 1000, "https://soundcloud.com/a/b", null)

    @Test
    fun `search trims the query and a blank one never reaches the source`() = runTest {
        val source = FakeSource(tracks = listOf(track))
        val repo = SoundCloudRepository(source, SoundCloudUnavailableTracker())
        assertThat(repo.searchTracks("  lofi ").getOrThrow()).containsExactly(track)
        assertThat(source.lastQuery).isEqualTo("lofi")
        source.lastQuery = null
        assertThat(repo.searchTracks("   ").getOrThrow()).isEmpty()
        assertThat(source.lastQuery).isNull()
    }

    @Test
    fun `track carries uri and song id`() {
        assertThat(track.playbackUri).isEqualTo("soundcloud://a/b")
        assertThat(track.songId).isEqualTo(SoundCloudIds.songId("a/b"))
    }

    @Test
    fun `go plus and geo block surface as typed errors`() = runTest {
        val source = FakeSource(failure = SoundCloudGoPlusContentException())
        val repo = SoundCloudRepository(source, SoundCloudUnavailableTracker())
        assertThat(repo.resolveStream("a/b").exceptionOrNull()).isInstanceOf(SoundCloudError.GoPlusOnly::class.java)
        source.failure = GeographicRestrictionException("x")
        // A different track: "a/b" is now remembered as Go+ and would answer from memory.
        assertThat(repo.resolveStream("a/c").exceptionOrNull()).isInstanceOf(SoundCloudError.GeoBlocked::class.java)
        source.failure = IOException("offline")
        assertThat(repo.searchTracks("q").exceptionOrNull()).isInstanceOf(SoundCloudError.Network::class.java)
    }

    @Test
    fun `resolve stream asks for the permalink and picks hls`() = runTest {
        val source = FakeSource(
            streams = listOf(
                SoundCloudAudioStream("https://h/hls", SoundCloudDelivery.HLS, 160),
                SoundCloudAudioStream("https://h/prog", SoundCloudDelivery.PROGRESSIVE, 128)
            )
        )
        val stream = SoundCloudRepository(source, SoundCloudUnavailableTracker()).resolveStream("soundcloud://A/B").getOrThrow()
        assertThat(source.lastStreamUrl).isEqualTo("https://soundcloud.com/a/b")
        assertThat(stream.url).isEqualTo("https://h/hls")
        assertThat(stream.delivery).isEqualTo(SoundCloudDelivery.HLS)
    }

    @Test
    fun `no usable stream and bad links are typed failures`() = runTest {
        val repo = SoundCloudRepository(FakeSource(), SoundCloudUnavailableTracker())
        assertThat(repo.resolveStream("a/b").exceptionOrNull()).isInstanceOf(SoundCloudError.NoStream::class.java)
        assertThat(repo.resolveStream("https://example.com/x").exceptionOrNull())
            .isInstanceOf(SoundCloudError.InvalidLink::class.java)
        assertThat(repo.fetchPlaylist("https://soundcloud.com/a/b").exceptionOrNull())
            .isInstanceOf(SoundCloudError.InvalidLink::class.java)
    }

    @Test
    fun `playlist by link`() = runTest {
        val repo = SoundCloudRepository(FakeSource(tracks = listOf(track)), SoundCloudUnavailableTracker())
        val playlist = repo.fetchPlaylist("soundcloud.com/u/sets/mix?si=1").getOrThrow()
        assertThat(playlist.url).isEqualTo("https://soundcloud.com/u/sets/mix?si=1")
        assertThat(playlist.tracks).containsExactly(track)
    }

    @Test
    fun `stream choice prefers hls mp3 or aac then progressive and never opus`() {
        fun s(u: String, d: SoundCloudDelivery, b: Int, opus: Boolean = false) =
            SoundCloudAudioStream(u, d, b, opus)
        assertThat(chooseSoundCloudStream(emptyList())).isNull()
        assertThat(chooseSoundCloudStream(listOf(s("", SoundCloudDelivery.HLS, 320)))).isNull()
        // HLS only, which is what most tracks offer now, plays.
        assertThat(
            chooseSoundCloudStream(
                listOf(s("https://a", SoundCloudDelivery.HLS, 64), s("https://b", SoundCloudDelivery.HLS, 160))
            )?.url
        ).isEqualTo("https://b")
        // Opus HLS is skipped even when it has the higher bitrate.
        assertThat(
            chooseSoundCloudStream(
                listOf(s("https://opus", SoundCloudDelivery.HLS, 256, opus = true), s("https://mp3", SoundCloudDelivery.HLS, 128))
            )?.url
        ).isEqualTo("https://mp3")
        // Only opus: nothing the player can use.
        assertThat(chooseSoundCloudStream(listOf(s("https://opus", SoundCloudDelivery.HLS, 64, opus = true)))).isNull()
        // Progressive is the fallback when there is no HLS.
        assertThat(
            chooseSoundCloudStream(
                listOf(s("https://a", SoundCloudDelivery.PROGRESSIVE, 64), s("https://b", SoundCloudDelivery.PROGRESSIVE, 128))
            )?.url
        ).isEqualTo("https://b")
    }

    @Test
    fun `playlist search and the playlist bridge`() = runTest {
        val source = object : SoundCloudSource {
            override fun search(query: String) = emptyList<SoundCloudTrack>()
            override fun playlist(url: String, maxItems: Int) =
                SoundCloudPlaylist(url, "Mix", "owner", null, listOf(track))
            override fun audioStreams(trackUrl: String) = emptyList<SoundCloudAudioStream>()
            override fun searchPlaylists(query: String) =
                listOf(SoundCloudPlaylistSummary("sc~u~mix", "Mix", "u", 5, null))
        }
        val repo = SoundCloudRepository(source, SoundCloudUnavailableTracker())
        assertThat(repo.searchPlaylists("mix").getOrThrow().single().id).isEqualTo("sc~u~mix")
        assertThat(repo.searchPlaylists(" ").getOrThrow()).isEmpty()

        SoundCloudPlaylistBridge.repository = repo
        try {
            val loaded = SoundCloudPlaylistBridge.load("sc~u~mix")!!.getOrThrow()
            assertThat(loaded.id).isEqualTo("sc~u~mix")
            assertThat(loaded.songs.single().contentUriString).isEqualTo("soundcloud://a/b")
            // Anything that is not a SoundCloud id is left to YouTube.
            assertThat(SoundCloudPlaylistBridge.load("PLrAXtmErZgOeiKm4sgNOknGvNjby9efdf")).isNull()
        } finally {
            SoundCloudPlaylistBridge.repository = null
        }
    }
}
