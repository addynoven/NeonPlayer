package com.lostf1sh.pixelplayeross.data.resume

/** All the numbers behind per-song resume, in one place. */
object ResumePolicy {
    /** Positions earlier than this are not worth resuming. */
    const val MIN_POSITION_MS = 5_000L

    /** A song with less than this left counts as finished. */
    const val END_MARGIN_MS = 10_000L

    /** Songs longer than this (podcasts, mixes) always resume when the margins above hold. */
    const val LONG_TRACK_MS = 8 * 60_000L

    /** Shorter songs resume only if they were left before this fraction played. */
    const val SHORT_TRACK_MAX_FRACTION = 0.90

    /** How often the position is saved while playing. */
    const val SAVE_INTERVAL_MS = 5_000L

    /** Position to seek to for a saved [positionMs] of a song of [durationMs], or null for a fresh start. */
    fun resumePosition(positionMs: Long, durationMs: Long): Long? {
        if (durationMs <= 0L) return null
        if (positionMs < MIN_POSITION_MS) return null
        if (positionMs > durationMs - END_MARGIN_MS) return null
        if (durationMs > LONG_TRACK_MS) return positionMs
        return if (positionMs.toDouble() / durationMs < SHORT_TRACK_MAX_FRACTION) positionMs else null
    }
}
