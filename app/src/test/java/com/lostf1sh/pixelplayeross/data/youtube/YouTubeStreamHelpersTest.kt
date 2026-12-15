package com.lostf1sh.pixelplayeross.data.youtube

import android.content.Context
import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.database.MusicDao
import io.mockk.every
import io.mockk.mockk
import java.io.File
import java.io.IOException
import okhttp3.OkHttpClient
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/**
 * Pure helpers behind stream resolution: which node a PoToken URL is pinned to, how a stream
 * host is labelled in logs, which Invidious endpoints are tried, and which playlist failures
 * are worth one retry.
 */
class YouTubeStreamHelpersTest {

    @TempDir
    lateinit var tempDir: File

    private lateinit var repository: YouTubeMusicRepository

    @BeforeEach
    fun setUp() {
        val context = mockk<Context>(relaxed = true)
        every { context.cacheDir } returns tempDir
        every { context.filesDir } returns tempDir
        repository = YouTubeMusicRepository(
            downloader = mockk(relaxed = true),
            musicDao = mockk<MusicDao>(relaxed = true),
            okHttpClient = OkHttpClient(),
            context = context
        )
    }

    @Test
    fun `pinning rewrites the host to the node named by issuer`() {
        val url = "https://rr1---sn.googlevideo.com/videoplayback?expire=1&issuer=yt-comp1.example.net&pot=abc"
        assertThat(repository.pinToIssuerNode(url))
            .isEqualTo("https://yt-comp1.example.net/videoplayback?expire=1&issuer=yt-comp1.example.net&pot=abc")
    }

    @Test
    fun `a url without an issuer is returned untouched`() {
        val url = "https://rr1---sn.googlevideo.com/videoplayback?expire=1&pot=abc"
        assertThat(repository.pinToIssuerNode(url)).isEqualTo(url)
    }

    @Test
    fun `an empty issuer value is ignored`() {
        val url = "https://rr1.googlevideo.com/videoplayback?issuer=&pot=abc"
        assertThat(repository.pinToIssuerNode(url)).isEqualTo(url)
    }

    @Test
    fun `stream host label keeps only the host and flags pot urls`() {
        assertThat(repository.describeStreamHost("https://host.example/videoplayback?x=1"))
            .isEqualTo("host.example")
        assertThat(repository.describeStreamHost("https://host.example/videoplayback?pot=token"))
            .isEqualTo("host.example [pot]")
    }

    @Test
    fun `invidious endpoints are built for every configured host`() {
        val endpoints = repository.invidiousVideoEndpoints("abc123")

        assertThat(endpoints).hasSize(4)
        assertThat(endpoints.first())
            .isEqualTo("https://yt.chocolatemoo53.com/api/v1/videos/abc123?local=true")
        endpoints.forEach { endpoint ->
            assertThat(endpoint).startsWith("https://")
            assertThat(endpoint).endsWith("/api/v1/videos/abc123?local=true")
        }
    }

    @Test
    fun `html and sign-in walls are transient playlist failures`() {
        assertThat(repository.isTransientPlaylistFailure(IllegalStateException("Got HTML document instead of JSON")))
            .isTrue()
        assertThat(repository.isTransientPlaylistFailure(RuntimeException("Sign in to confirm you're not a bot")))
            .isTrue()
        assertThat(repository.isTransientPlaylistFailure(RuntimeException("got html DOCUMENT")))
            .isTrue()
    }

    @Test
    fun `other failures and failures without a message are not retried`() {
        assertThat(repository.isTransientPlaylistFailure(IOException("connection reset"))).isFalse()
        assertThat(repository.isTransientPlaylistFailure(RuntimeException())).isFalse()
    }
}
