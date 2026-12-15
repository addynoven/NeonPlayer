package com.lostf1sh.pixelplayeross.data.canvas

import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Base64

class AppleAnimatedCoverTest {
    private fun resource(name: String) = javaClass.getResource("/canvas/$name")!!.readText()

    @Test
    fun `motion videos parse from a real AMP album response`() {
        // Captured 2026-12-15: amp-api.music.apple.com albums/1524801260 (folklore), editorialVideo only.
        val parsed = Json.parseToJsonElement(resource("amp_album_editorial_video.json"))
        val videos = AppleAnimatedCoverClient.parseMotionVideos(parsed, 1524801260L)
        assertNotNull(videos)
        assertTrue(videos!!.url.startsWith("https://mvod.itunes.apple.com/"))
        assertTrue(videos.tallUrl!!.endsWith("P359221057_default.m3u8"))
        assertFalse(videos.squareIsTallFallback)
    }

    @Test
    fun `album without editorialVideo gives null`() {
        val parsed = Json.parseToJsonElement("""{"resources":{"albums":{"1":{"attributes":{"name":"x"}}}}}""")
        assertNull(AppleAnimatedCoverClient.parseMotionVideos(parsed, 1L))
    }

    @Test
    fun `best hls variant respects the 720 cap and only picks trusted media playlists`() {
        val master = "https://mvod.itunes.apple.com/itunes-assets/HLSMusic115/v4/cb/b5/04/x/P359221057_default.m3u8"
        val variant = AppleAnimatedCoverClient.selectBestHlsVariant(master, resource("hls_master.m3u8"), 720)
        assertNotNull(variant)
        assertTrue(variant!!.contains("664x886"), variant)
        assertTrue(variant.endsWith(".m3u8"))
        // Uncapped picks the largest picture.
        val original = AppleAnimatedCoverClient.selectBestHlsVariant(master, resource("hls_master.m3u8"), Int.MAX_VALUE)!!
        assertTrue(original.contains("2048x2732"), original)
        // Nothing fits under 100px: Metrolist falls back to the smallest variant.
        assertTrue(AppleAnimatedCoverClient.selectBestHlsVariant(master, resource("hls_master.m3u8"), 100)!!.contains("310x414"))
    }

    @Test
    fun `artwork url trust rules`() {
        assertTrue(isTrustedAnimatedArtworkUrl("https://mvod.itunes.apple.com/a/b.m3u8"))
        assertTrue(isTrustedAnimatedArtworkUrl("https://is1-ssl.mzstatic.com/x.jpg"))
        assertFalse(isTrustedAnimatedArtworkUrl("http://mvod.itunes.apple.com/a.m3u8"))
        assertFalse(isTrustedAnimatedArtworkUrl("https://evil.example.com/a.m3u8"))
        assertFalse(isTrustedAnimatedArtworkUrl("https://apple.com.evil.example/a.m3u8"))
        assertFalse(isTrustedAnimatedArtworkUrl("https://user@mvod.itunes.apple.com/a.m3u8"))
        assertFalse(isTrustedAnimatedArtworkUrl("https://mvod.itunes.apple.com:8443/a.m3u8"))
    }

    @Test
    fun `relative playlist urls resolve against the master`() {
        val master = "https://mvod.itunes.apple.com/a/b/master.m3u8"
        assertEquals("https://mvod.itunes.apple.com/a/b/v.m3u8", resolveAnimatedArtworkPlaylistUrl(master, "v.m3u8"))
        assertEquals("https://mvod.itunes.apple.com/v.m3u8", resolveAnimatedArtworkPlaylistUrl(master, "/v.m3u8"))
    }

    @Test
    fun `dev token is the AMPWebPlay jwt with the latest expiry`() {
        fun jwt(iss: String, exp: Long): String {
            val enc = Base64.getUrlEncoder().withoutPadding()
            val header = enc.encodeToString("""{"alg":"ES256","kid":"ABCDEFGHIJKLMNOP"}""".toByteArray())
            val payload = enc.encodeToString("""{"iss":"$iss","exp":$exp}""".toByteArray())
            return "$header.$payload.c2lnbmF0dXJlLXNpZ25hdHVyZQ"
        }
        val now = 1_800_000_000L
        val js = "a='${jwt("OTHER", now + 9999)}';b='${jwt("AMPWebPlay", now + 1000)}';c='${jwt("AMPWebPlay", now + 5000)}';d='${jwt("AMPWebPlay", now + 10)}'"
        val client = AppleAnimatedCoverClient(CanvasHttp(okhttp3.OkHttpClient()))
        val token = client.extractDevToken(js, now)
        assertEquals(now + 5000, token!!.second)
        assertNull(client.extractDevToken("nothing here", now))
    }

    @Test
    fun `album and title normalisation ported from Metrolist`() {
        assertEquals(true, resolveArtworkExplicitness("Album (Explicit)", null))
        assertEquals(false, resolveArtworkExplicitness("Album (Clean)", null))
        assertNull(resolveArtworkExplicitness("Album", null))
        assertEquals("taylor swift", normalizeArtist("Taylor Swift feat. Bon Iver"))
        assertEquals("cardigan", cleanTitleText("cardigan (Official Video)"))
    }
}
