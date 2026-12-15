/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * Ported from Metrolist (GPL-3.0): shared/src/commonMain/kotlin/com/metrolist/shared/scrobble/ScrobbleManager.kt (thresholds, nextAttemptAt, failure handling)
 */
package com.lostf1sh.pixelplayeross.data.lastfm

import kotlin.math.min

/** Scrobble timing rules, with Metrolist's defaults (lastFmMinDuration 30 s, delay 50 %, max delay 180 s). */
object LastFmScrobbleRules {
    const val MIN_SONG_DURATION_SEC = 30
    const val DELAY_PERCENT = 0.5f
    const val MAX_DELAY_SEC = 180
    const val BASE_RETRY_MS = 30_000L
    const val MAX_RETRY_MS = 6 * 60 * 60 * 1000L

    /** Listening time needed before a scrobble counts, or null when the track is never scrobbled. */
    fun thresholdMs(trackDurationMs: Long): Long? {
        val durationSec = trackDurationMs / 1000
        if (trackDurationMs <= 0L || durationSec < MIN_SONG_DURATION_SEC) return null
        return min((trackDurationMs * DELAY_PERCENT).toLong(), MAX_DELAY_SEC * 1000L)
    }

    fun meetsThreshold(listenedMs: Long, trackDurationMs: Long): Boolean {
        val threshold = thresholdMs(trackDurationMs) ?: return false
        return listenedMs >= threshold
    }

    /** Exponential backoff with a stable per-scrobble jitter; never earlier than the server's Retry-After. */
    fun nextAttemptAt(nowMs: Long, attempt: Int, retryAfterMs: Long?, seed: Int): Long {
        val exponent = (attempt - 1).coerceIn(0, 10)
        val backoff = (BASE_RETRY_MS * (1L shl exponent)).coerceAtMost(MAX_RETRY_MS)
        val jitter = seed.toLong().and(0x7fffffffL) % 10_000L
        return nowMs + maxOf(backoff + jitter, retryAfterMs ?: 0L)
    }
}
