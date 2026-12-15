package com.lostf1sh.pixelplayeross.data.soundcloud

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.schabi.newpipe.extractor.exceptions.SoundCloudGoPlusContentException
import java.io.IOException

class SoundCloudUnavailableTest {

    @Test
    fun `error to reason mapping`() {
        assertThat(SoundCloudError.GoPlusOnly().unavailableReason()).isEqualTo(SoundCloudUnavailableReason.GO_PLUS)
        assertThat(SoundCloudError.GeoBlocked().unavailableReason()).isEqualTo(SoundCloudUnavailableReason.GEO_BLOCKED)
        assertThat(SoundCloudError.NotFound().unavailableReason()).isEqualTo(SoundCloudUnavailableReason.NOT_FOUND)
        assertThat(SoundCloudError.NoStream().unavailableReason()).isEqualTo(SoundCloudUnavailableReason.NO_STREAM)
        assertThat(SoundCloudError.Network().unavailableReason()).isNull()
        assertThat(SoundCloudError.Unknown(RuntimeException("x")).unavailableReason()).isNull()
    }

    @Test
    fun `every reason has a message that says it was skipped`() {
        SoundCloudUnavailableReason.entries.forEach {
            assertThat(it.shortMessage()).contains("skipped")
        }
        assertThat(SoundCloudUnavailableReason.GO_PLUS.shortMessage()).contains("Go+")
    }

    @Test
    fun `notice is given once per track and only for known tracks`() {
        val tracker = SoundCloudUnavailableTracker()
        assertThat(tracker.takeNotice("a/b")).isNull()
        tracker.record("a/b", SoundCloudError.GoPlusOnly())
        assertThat(tracker.takeNotice("a/b")).contains("Go+")
        assertThat(tracker.takeNotice("a/b")).isNull()
        tracker.record("c/d", SoundCloudError.Network())
        assertThat(tracker.takeNotice("c/d")).isNull()
    }

    @Test
    fun `player error notice reads the ref from either uri form`() {
        val tracker = SoundCloudUnavailableTracker()
        tracker.record("a/b", SoundCloudError.GeoBlocked())
        assertThat(SoundCloudPlaybackNotices.noticeFor("http://127.0.0.1:4000/soundcloud/a~b?t=x", tracker))
            .contains("Blocked")
        assertThat(SoundCloudPlaybackNotices.noticeFor("soundcloud://a/b", tracker)).isNull() // already shown
        assertThat(SoundCloudPlaybackNotices.noticeFor("youtube://dQw4w9WgXcQ", tracker)).isNull()
        assertThat(SoundCloudPlaybackNotices.noticeFor(null, tracker)).isNull()
    }

    @Test
    fun `go plus is remembered so the track is not looked up again`() = runTest {
        var calls = 0
        val source = object : SoundCloudSource {
            override fun search(query: String) = emptyList<SoundCloudTrack>()
            override fun playlist(url: String, maxItems: Int) = SoundCloudPlaylist(url, "", "", null, emptyList())
            override fun audioStreams(trackUrl: String): List<SoundCloudAudioStream> {
                calls++
                throw SoundCloudGoPlusContentException()
            }
        }
        val tracker = SoundCloudUnavailableTracker()
        val repo = SoundCloudRepository(source, tracker)
        assertThat(repo.resolveStream("a/b").exceptionOrNull()).isInstanceOf(SoundCloudError.GoPlusOnly::class.java)
        assertThat(repo.resolveStream("a/b").exceptionOrNull()).isInstanceOf(SoundCloudError.GoPlusOnly::class.java)
        assertThat(calls).isEqualTo(1)
        assertThat(tracker.reasonFor("a/b")).isEqualTo(SoundCloudUnavailableReason.GO_PLUS)
    }

    @Test
    fun `network failures are not remembered`() = runTest {
        val source = object : SoundCloudSource {
            override fun search(query: String) = emptyList<SoundCloudTrack>()
            override fun playlist(url: String, maxItems: Int) = SoundCloudPlaylist(url, "", "", null, emptyList())
            override fun audioStreams(trackUrl: String): List<SoundCloudAudioStream> = throw IOException("offline")
        }
        val tracker = SoundCloudUnavailableTracker()
        SoundCloudRepository(source, tracker).resolveStream("a/b")
        assertThat(tracker.reasonFor("a/b")).isNull()
    }
}
