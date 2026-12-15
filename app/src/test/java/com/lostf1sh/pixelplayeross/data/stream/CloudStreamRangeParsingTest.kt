package com.lostf1sh.pixelplayeross.data.stream

import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.youtube.YouTubeMusicRepository
import com.lostf1sh.pixelplayeross.data.youtube.YouTubeStreamProxy
import io.mockk.mockk
import okhttp3.OkHttpClient
import org.junit.jupiter.api.Test

/**
 * The bounded-range relay turns a player's `Range` header and the upstream URL's own query
 * parameters into the byte window it fetches. These are pure helpers on [CloudStreamProxy];
 * a [YouTubeStreamProxy] is only the cheapest concrete subclass to call them through.
 */
class CloudStreamRangeParsingTest {

    private val proxy = YouTubeStreamProxy(
        repository = mockk<YouTubeMusicRepository>(relaxed = true),
        okHttpClient = OkHttpClient()
    )

    private val total = 1_000L

    @Test
    fun `missing or blank range covers the whole file`() {
        assertThat(proxy.parsePlayerRange(null, total)).isEqualTo(0L to 999L)
        assertThat(proxy.parsePlayerRange("", total)).isEqualTo(0L to 999L)
    }

    @Test
    fun `closed range is returned as requested`() {
        assertThat(proxy.parsePlayerRange("bytes=100-199", total)).isEqualTo(100L to 199L)
    }

    @Test
    fun `open ended range runs to the last byte`() {
        assertThat(proxy.parsePlayerRange("bytes=100-", total)).isEqualTo(100L to 999L)
    }

    @Test
    fun `end past the file is capped at the last byte`() {
        assertThat(proxy.parsePlayerRange("bytes=900-5000", total)).isEqualTo(900L to 999L)
    }

    @Test
    fun `start past the file is pulled back onto the last byte`() {
        assertThat(proxy.parsePlayerRange("bytes=5000-", total)).isEqualTo(999L to 999L)
    }

    @Test
    fun `suffix and malformed ranges fall back to the whole file`() {
        assertThat(proxy.parsePlayerRange("bytes=-500", total)).isEqualTo(0L to 999L)
        assertThat(proxy.parsePlayerRange("items=1-2", total)).isEqualTo(0L to 999L)
    }

    @Test
    fun `url parameter is read and percent decoded`() {
        val url = "https://rr1.googlevideo.com/videoplayback?clen=1234&mime=audio%2Fwebm%3B+codecs%3D%22opus%22"
        assertThat(proxy.extractUrlParam(url, "clen")).isEqualTo("1234")
        assertThat(proxy.extractUrlParam(url, "mime")).isEqualTo("audio/webm; codecs=\"opus\"")
    }

    @Test
    fun `a key is only matched as a whole parameter`() {
        assertThat(proxy.extractUrlParam("https://host.example/v?xclen=5", "clen")).isNull()
        assertThat(proxy.extractUrlParam("https://host.example/v?other=1", "clen")).isNull()
    }
}
