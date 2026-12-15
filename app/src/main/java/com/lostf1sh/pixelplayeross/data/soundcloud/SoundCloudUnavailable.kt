package com.lostf1sh.pixelplayeross.data.soundcloud

import java.util.concurrent.ConcurrentHashMap

/** Why a track cannot be played, in the three permanent cases the UI reports. */
enum class SoundCloudUnavailableReason { GO_PLUS, GEO_BLOCKED, NOT_FOUND, NO_STREAM }

/** A track the importer could not use, for the import summary. */
data class UnavailableTrack(val title: String, val artist: String, val reason: SoundCloudUnavailableReason)

/** The permanent reason behind this error, or null for retryable ones (network, unknown). */
fun SoundCloudError.unavailableReason(): SoundCloudUnavailableReason? = when (this) {
    is SoundCloudError.GoPlusOnly -> SoundCloudUnavailableReason.GO_PLUS
    is SoundCloudError.GeoBlocked -> SoundCloudUnavailableReason.GEO_BLOCKED
    is SoundCloudError.NotFound -> SoundCloudUnavailableReason.NOT_FOUND
    is SoundCloudError.NoStream -> SoundCloudUnavailableReason.NO_STREAM
    else -> null
}

/** One short line for a toast or a summary row. */
fun SoundCloudUnavailableReason.shortMessage(): String = when (this) {
    SoundCloudUnavailableReason.GO_PLUS -> "SoundCloud Go+ track, skipped"
    SoundCloudUnavailableReason.GEO_BLOCKED -> "Blocked in your country, skipped"
    SoundCloudUnavailableReason.NOT_FOUND -> "Track unavailable on SoundCloud, skipped"
    SoundCloudUnavailableReason.NO_STREAM -> "No playable stream on SoundCloud, skipped"
}

/**
 * Remembers, for this app run, which tracks turned out to be unplayable, so that
 * 1. the player's existing "skip to the next item on error" can say why once, and
 * 2. a track already known to be Go+/blocked is not looked up again on every retry.
 * In memory only: a track can become playable later (Go+ subscription ends, region change).
 */
class SoundCloudUnavailableTracker {
    private val known = ConcurrentHashMap<String, SoundCloudUnavailableReason>()
    private val announced: MutableSet<String> = ConcurrentHashMap.newKeySet()

    fun record(ref: String, error: SoundCloudError) {
        error.unavailableReason()?.let { known[ref] = it }
    }

    fun reasonFor(ref: String): SoundCloudUnavailableReason? = known[ref]

    /** The message to show for [ref], once per track per run; null when unknown or already shown. */
    fun takeNotice(ref: String): String? {
        val reason = known[ref] ?: return null
        return if (announced.add(ref)) reason.shortMessage() else null
    }

    companion object {
        /** Shared by the repository (writes) and the player error hook (reads). */
        val shared = SoundCloudUnavailableTracker()
    }
}
