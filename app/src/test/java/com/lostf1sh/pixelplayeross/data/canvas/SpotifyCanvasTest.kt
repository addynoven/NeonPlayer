package com.lostf1sh.pixelplayeross.data.canvas

import com.lostf1sh.pixelplayeross.data.canvas.spotify.SpotifyCanvasProvider
import com.lostf1sh.pixelplayeross.data.canvas.spotify.SpotifyTotp
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SpotifyCanvasTest {
    private fun resource(name: String) = javaClass.getResource("/canvas/$name")!!.readText()

    @Test
    fun `totp matches an independent implementation`() {
        // Expected values computed with a separate Python HMAC-SHA1 implementation of the same scheme.
        assertEquals("371599", SpotifyTotp.code(1_700_000_000_000L))
        assertEquals("661409", SpotifyTotp.code(1_765_000_000_000L))
        assertEquals(61, SpotifyTotp.version())
    }

    @Test
    fun `trusted media is https scdn only`() {
        assertTrue(SpotifyCanvasProvider.trustedMedia("https://canvaz.scdn.co/upload/artist/x/video/y.cnvs.mp4"))
        assertFalse(SpotifyCanvasProvider.trustedMedia("http://canvaz.scdn.co/a.mp4"))
        assertFalse(SpotifyCanvasProvider.trustedMedia("https://scdn.co.evil.example/a.mp4"))
        assertFalse(SpotifyCanvasProvider.trustedMedia("https://evil.example/scdn.co"))
        assertFalse(SpotifyCanvasProvider.trustedMedia(null))
    }

    @Test
    fun `public index responses carry a trusted canvas url`() {
        // Captured 2026-12-15 for track 4cOdK2wGLETKBW3PvgPWqT.
        val aura = Json.parseToJsonElement(resource("aura_canvas.json")).jsonObject
        assertTrue(SpotifyCanvasProvider.trustedMedia(aura["canvasUrl"]!!.jsonPrimitive.content))
    }

    @Test
    fun `track matching needs the same artist, a close title and duration`() {
        fun m(foundTitle: String, foundArtist: String, foundDuration: Long?, foundAlbum: String? = "Album") =
            SpotifyCanvasProvider.matches("Blinding Lights", "The Weeknd", "Album", 200_000, foundTitle, foundArtist, foundAlbum, foundDuration)
        assertTrue(m("Blinding Lights", "The Weeknd", 200_500))
        assertFalse(m("Blinding Lights", "Someone Else", 200_500))
        assertFalse(m("Starboy", "The Weeknd", 200_500))
        assertFalse(m("Blinding Lights", "The Weeknd", 260_000))
        assertTrue(m("Blinding Lights", "The Weeknd", null, null))
    }
}
