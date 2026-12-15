package com.lostf1sh.pixelplayeross.data.soundcloud

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class SoundCloudUserAgentTest {
    private val app = "PixelPlayerOSS/1.0 (Android; Music Player)"

    @Test
    fun `soundcloud hosts get the desktop agent`() {
        listOf(
            "soundcloud.com", "www.soundcloud.com", "api-v2.soundcloud.com", "m.soundcloud.com",
            "a-v2.sndcdn.com", "playback.media-streaming.soundcloud.cloud", "cf-media.sndcdn.com", "sndcdn.com", "API-V2.SoundCloud.com"
        ).forEach { host ->
            assertThat(SoundCloudUserAgent.forHost(host, app)).isEqualTo(SoundCloudUserAgent.DESKTOP)
        }
    }

    @Test
    fun `other hosts keep their agent`() {
        listOf("www.youtube.com", "googlevideo.com", "evilsoundcloud.com", "soundcloud.com.evil.example", "notsndcdn.com", null)
            .forEach { host -> assertThat(SoundCloudUserAgent.forHost(host, app)).isEqualTo(app) }
    }

    @Test
    fun `desktop agent has no android marker`() {
        assertThat(SoundCloudUserAgent.DESKTOP).doesNotContain("Android")
    }
}
