/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * Ported from Metrolist (GPL-3.0): shared/src/commonMain/kotlin/com/metrolist/shared/api/ScrobbleApiException.kt, ScrobbleHttp.kt
 */
package com.lostf1sh.pixelplayeross.data.lastfm

import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

enum class ScrobbleFailureDisposition { RETRY, PERMANENT, AUTHENTICATION }

class ScrobbleApiException(
    message: String,
    val disposition: ScrobbleFailureDisposition,
    val statusCode: Int? = null,
    val retryAfterMs: Long? = null,
    val apiErrorCode: Int? = null,
) : Exception(message) {
    val retryable: Boolean get() = disposition == ScrobbleFailureDisposition.RETRY

    constructor(message: String, retryable: Boolean) : this(
        message,
        if (retryable) ScrobbleFailureDisposition.RETRY else ScrobbleFailureDisposition.PERMANENT,
    )
}

internal fun scrobbleStatusDisposition(statusCode: Int): ScrobbleFailureDisposition =
    when {
        statusCode == 401 || statusCode == 403 -> ScrobbleFailureDisposition.AUTHENTICATION
        statusCode in setOf(408, 425, 429) || statusCode >= 500 -> ScrobbleFailureDisposition.RETRY
        else -> ScrobbleFailureDisposition.PERMANENT
    }

/** `Retry-After` is either a number of seconds or an HTTP date (RFC 7231). */
internal fun parseRetryAfter(value: String?, nowMs: Long = System.currentTimeMillis()): Long? {
    val text = value?.trim().orEmpty()
    text.toLongOrNull()?.let { return it.coerceAtLeast(0L) * 1000L }
    val target = runCatching {
        SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("UTC"); isLenient = false }
            .parse(text)?.time
    }.getOrNull() ?: return null
    return (target - nowMs).coerceAtLeast(0L)
}
