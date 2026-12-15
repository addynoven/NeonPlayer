package com.lostf1sh.pixelplayeross.data.lastfm

import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

/**
 * Response bodies are written from Last.fm's documented 2.0 API reply shapes (error codes 4, 9, 11,
 * the scrobble "accepted" attribute); they were not captured from the live service.
 */
class LastFmProtocolTest {

    @Test
    fun `signature sorts params and appends the secret`() {
        val params = mapOf(
            "username" to "joe", "password" to "hunter2", "method" to "auth.getMobileSession", "api_key" to "abc123",
        )
        assertEquals("6338a6e0af8d4c2ac9d26e47b2911f7a", LastFmProtocol.generateSignature(params, "seCr3t"))
    }

    @Test
    fun `signature hashes non ascii as utf8`() {
        val params = mapOf(
            "method" to "track.scrobble", "artist" to "Björk", "track" to "Jóga",
            "timestamp" to "1700000000", "api_key" to "abc123", "sk" to "sess1",
        )
        assertEquals("70800225e50a40d00d2afec2bb4e576a", LastFmProtocol.generateSignature(params, "seCr3t"))
    }

    @Test
    fun `invalid credentials error is an authentication failure`() {
        val body = """{"error":4,"message":"Invalid authentication token supplied"}"""
        val e = assertThrows(ScrobbleApiException::class.java) { LastFmProtocol.validateResponse(403, body) }
        assertEquals(ScrobbleFailureDisposition.AUTHENTICATION, e.disposition)
        assertEquals(4, e.apiErrorCode)
        assertEquals(LastFmLoginFailure.INVALID_CREDENTIALS, e.lastFmLoginFailure())
    }

    @Test
    fun `invalid session key is error 9`() {
        val body = """{"error":9,"message":"Invalid session key - Please re-authenticate"}"""
        val e = assertThrows(ScrobbleApiException::class.java) { LastFmProtocol.validateResponse(403, body) }
        assertEquals(9, e.apiErrorCode)
        assertEquals(ScrobbleFailureDisposition.AUTHENTICATION, e.disposition)
    }

    @Test
    fun `temporary and rate limit errors are retried`() {
        for (code in listOf(11, 16, 29)) {
            val body = """{"error":$code,"message":"try later"}"""
            val e = assertThrows(ScrobbleApiException::class.java) { LastFmProtocol.validateResponse(500, body, "30") }
            assertEquals(ScrobbleFailureDisposition.RETRY, e.disposition)
            assertEquals(30_000L, e.retryAfterMs)
        }
    }

    @Test
    fun `other api errors are permanent`() {
        val e = assertThrows(ScrobbleApiException::class.java) {
            LastFmProtocol.validateResponse(400, """{"error":6,"message":"Invalid parameters"}""")
        }
        assertEquals(ScrobbleFailureDisposition.PERMANENT, e.disposition)
    }

    @Test
    fun `html error page from a gateway is retried on 502 and permanent on 404`() {
        assertEquals(
            ScrobbleFailureDisposition.RETRY,
            assertThrows(ScrobbleApiException::class.java) { LastFmProtocol.validateResponse(502, "<html>Bad Gateway</html>") }.disposition,
        )
        assertEquals(
            ScrobbleFailureDisposition.PERMANENT,
            assertThrows(ScrobbleApiException::class.java) { LastFmProtocol.validateResponse(404, "<html>Not found</html>") }.disposition,
        )
    }

    @Test
    fun `scrobble reply exposes the accepted count`() {
        val ok = """{"scrobbles":{"@attr":{"accepted":1,"ignored":0},"scrobble":{"track":{"#text":"Jóga"}}}}"""
        val rejected = """{"scrobbles":{"@attr":{"accepted":0,"ignored":1}}}"""
        assertEquals(1, LastFmProtocol.acceptedScrobbles(LastFmProtocol.validateResponse(200, ok).jsonObject))
        assertEquals(0, LastFmProtocol.acceptedScrobbles(LastFmProtocol.validateResponse(200, rejected).jsonObject))
        assertNull(LastFmProtocol.acceptedScrobbles(LastFmProtocol.validateResponse(200, "{}").jsonObject))
    }

    @Test
    fun `mobile session reply decodes`() {
        val body = """{"session":{"name":"joe","key":"d580d57f32848f5dcf574d1ce18d78b2","subscriber":0}}"""
        val auth = LastFmProtocol.json.decodeFromJsonElement(
            LastFmAuthResponse.serializer(), LastFmProtocol.validateResponse(200, body),
        )
        assertEquals("joe", auth.session?.name)
        assertNotNull(auth.session?.key)
    }

    @Test
    fun `retry after accepts seconds and http dates`() {
        assertEquals(120_000L, parseRetryAfter("120"))
        assertEquals(90_000L, parseRetryAfter("Wed, 21 Oct 2015 07:28:00 GMT", nowMs = 1445412480000L - 90_000L))
        assertEquals(0L, parseRetryAfter("Wed, 21 Oct 2015 07:28:00 GMT", nowMs = 1445412480000L + 5_000L))
        assertNull(parseRetryAfter("soon"))
        assertNull(parseRetryAfter(null))
    }
}
