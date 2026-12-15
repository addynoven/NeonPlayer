package com.lostf1sh.pixelplayeross.data.soundcloud

import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.GeographicRestrictionException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.exceptions.SoundCloudGoPlusContentException
import java.io.IOException

/**
 * Why a SoundCloud call failed, in terms the UI can act on. Every failure of [SoundCloudRepository]
 * is one of these (inside `Result.failure`), never a raw extractor exception, so a Go+ or blocked
 * track becomes a greyed-out row instead of a crash.
 */
sealed class SoundCloudError(message: String, cause: Throwable? = null) : Exception(message, cause) {
    /** SoundCloud Go+ track (policy SNIP): only a 30 s preview exists, we do not play it. */
    class GoPlusOnly(cause: Throwable? = null) : SoundCloudError("SoundCloud Go+ track", cause)

    /** Blocked in the user's country (policy BLOCK). */
    class GeoBlocked(cause: Throwable? = null) : SoundCloudError("Track blocked in this country", cause)

    /** Deleted, private or never existed. */
    class NotFound(cause: Throwable? = null) : SoundCloudError("Track or playlist not found", cause)

    /** No connection, timeout, or SoundCloud asked for a captcha / rate-limited us. Worth retrying. */
    class Network(cause: Throwable? = null) : SoundCloudError("SoundCloud is unreachable", cause)

    /** The input was not a SoundCloud link we understand. */
    class InvalidLink(input: String) : SoundCloudError("Not a SoundCloud link: $input")

    /** The track resolved but has no audio stream we can play. */
    class NoStream : SoundCloudError("No playable audio stream")

    class Unknown(cause: Throwable) : SoundCloudError(cause.message ?: "SoundCloud error", cause)

    /** True when the row should be shown as unavailable rather than offered for a retry. */
    val isPermanentlyUnavailable: Boolean
        get() = this is GoPlusOnly || this is GeoBlocked || this is NotFound

    companion object {
        /** Maps anything thrown by the extractor (or a fake) to a [SoundCloudError]. */
        fun from(t: Throwable): SoundCloudError = when (t) {
            is SoundCloudError -> t
            // Order matters: all three of these extend ContentNotAvailableException.
            is SoundCloudGoPlusContentException -> GoPlusOnly(t)
            is GeographicRestrictionException -> GeoBlocked(t)
            is ContentNotAvailableException -> NotFound(t)
            is ReCaptchaException -> Network(t)
            is IOException -> Network(t)
            else -> Unknown(t)
        }
    }
}
