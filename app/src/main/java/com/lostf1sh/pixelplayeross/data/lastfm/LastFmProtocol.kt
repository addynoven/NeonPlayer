/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * Ported from Metrolist (GPL-3.0): shared/src/commonMain/kotlin/com/metrolist/shared/api/lastfm/LastFM.kt (validateResponse, generateSignature)
 */
package com.lostf1sh.pixelplayeross.data.lastfm

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.security.MessageDigest

/** Pure parts of the Last.fm client: request signing and response validation. */
internal object LastFmProtocol {
    val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        isLenient = true
    }

    /** Last.fm signature: sorted `keyvalue` pairs, then the shared secret, MD5 as lower-case hex. */
    fun generateSignature(params: Map<String, String>, secret: String): String {
        val raw = params.entries.sortedBy { it.key }.joinToString("") { it.key + it.value } + secret
        return MessageDigest.getInstance("MD5").digest(raw.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    /** Parses [body] and throws [ScrobbleApiException] with the right disposition on any failure. */
    fun validateResponse(statusCode: Int, body: String, retryAfter: String? = null): JsonElement {
        val element = runCatching { json.parseToJsonElement(body) }.getOrElse {
            throw ScrobbleApiException(
                "Last.fm returned an invalid response (HTTP $statusCode)",
                disposition = scrobbleStatusDisposition(statusCode),
                statusCode = statusCode,
                retryAfterMs = parseRetryAfter(retryAfter),
            )
        }
        if (element is JsonObject && element.containsKey("error")) {
            val message = element["message"]?.jsonPrimitive?.contentOrNull ?: "Unknown Last.fm error"
            val code = element["error"]?.jsonPrimitive?.intOrNull ?: 0
            val disposition = when (code) {
                4, 9, 14 -> ScrobbleFailureDisposition.AUTHENTICATION
                10 -> ScrobbleFailureDisposition.PERMANENT
                11, 16, 29 -> ScrobbleFailureDisposition.RETRY
                else -> ScrobbleFailureDisposition.PERMANENT
            }
            throw ScrobbleApiException(
                "Last.fm error ($code): $message",
                disposition,
                statusCode,
                parseRetryAfter(retryAfter),
                apiErrorCode = code,
            )
        }
        if (statusCode !in 200..299) {
            throw ScrobbleApiException(
                "Last.fm request failed (HTTP $statusCode)",
                disposition = scrobbleStatusDisposition(statusCode),
                statusCode = statusCode,
                retryAfterMs = parseRetryAfter(retryAfter),
            )
        }
        return element
    }

    /** Accepted-count of a `track.scrobble` reply; Metrolist treats anything below 1 as a rejection. */
    fun acceptedScrobbles(response: JsonObject): Int? =
        response["scrobbles"]?.jsonObject?.get("@attr")?.jsonObject?.get("accepted")
            ?.jsonPrimitive?.contentOrNull?.toIntOrNull()
}
