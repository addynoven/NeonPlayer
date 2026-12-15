package com.lostf1sh.pixelplayeross.data.soundcloud

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.schabi.newpipe.extractor.exceptions.GeographicRestrictionException
import org.schabi.newpipe.extractor.exceptions.SoundCloudGoPlusContentException
import java.io.IOException

class SoundCloudPlaylistImporterTest {

    private fun track(name: String) =
        SoundCloudTrack("u/$name", name, "U", 1000, "https://soundcloud.com/u/$name", null)

    private fun importer(
        tracks: List<SoundCloudTrack>,
        streams: (String) -> List<SoundCloudAudioStream>
    ): SoundCloudPlaylistImporter {
        val source = object : SoundCloudSource {
            override fun search(query: String) = emptyList<SoundCloudTrack>()
            override fun playlist(url: String, maxItems: Int) = SoundCloudPlaylist(url, "Mix", "owner", null, tracks)
            override fun audioStreams(trackUrl: String) = streams(trackUrl.substringAfterLast('/'))
        }
        return SoundCloudPlaylistImporter(SoundCloudRepository(source, SoundCloudUnavailableTracker()))
    }

    private val ok = listOf(SoundCloudAudioStream("https://cdn/x", SoundCloudDelivery.HLS, 128))

    @Test
    fun `playable tracks are kept and go plus blocked and progressive only are reported`() = runTest {
        val importer = importer(listOf(track("free"), track("goplus"), track("blocked"), track("progonly"), track("flaky"), track("hls"))) { name ->
            when (name) {
                "goplus" -> throw SoundCloudGoPlusContentException()
                "blocked" -> throw GeographicRestrictionException("no")
                "hls" -> listOf(SoundCloudAudioStream("https://cdn/h", SoundCloudDelivery.HLS, 160))
                "progonly" -> listOf(SoundCloudAudioStream("https://cdn/p", SoundCloudDelivery.PROGRESSIVE, 128))
                "flaky" -> throw IOException("offline")
                else -> ok
            }
        }
        val checks = java.util.Collections.synchronizedList(mutableListOf<UnavailableTrack?>())
        var loaded: Pair<String, Int>? = null
        val result = importer.load(
            "https://soundcloud.com/u/sets/mix",
            onLoaded = { t, n -> loaded = t to n },
            onChecked = { checks += it }
        ).getOrThrow()

        assertThat(loaded).isEqualTo("Mix" to 6)
        assertThat(checks).hasSize(6)
        // A network blip must not drop a track from the playlist.
        assertThat(result.songs.map { it.title }).containsExactly("free", "flaky", "hls").inOrder()
        assertThat(result.unavailable.map { it.title to it.reason }).containsExactly(
            "goplus" to SoundCloudUnavailableReason.GO_PLUS,
            "blocked" to SoundCloudUnavailableReason.GEO_BLOCKED,
            "progonly" to SoundCloudUnavailableReason.NO_STREAM
        ).inOrder()
        assertThat(result.songs.first().contentUriString).isEqualTo("soundcloud://u/free")
    }

    @Test
    fun `not a playlist link is a typed failure`() = runTest {
        val result = importer(emptyList()) { ok }.load("https://soundcloud.com/u/track", { _, _ -> }, { })
        assertThat(result.exceptionOrNull()).isInstanceOf(SoundCloudError.InvalidLink::class.java)
    }
}
