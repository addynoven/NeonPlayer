package com.lostf1sh.pixelplayeross.data.soundcloud

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast

/**
 * Glue between the player's error callback and [SoundCloudUnavailableTracker]. The player already
 * skips to the next queue item when an item fails; this only says why, once per track.
 */
object SoundCloudPlaybackNotices {

    /** Pure: the message to show for a failed item with [playbackUri], or null (not SoundCloud, unknown, already shown). */
    internal fun noticeFor(
        playbackUri: String?,
        tracker: SoundCloudUnavailableTracker = SoundCloudUnavailableTracker.shared
    ): String? {
        val ref = playbackUri?.let(SoundCloudIds::refOfPlaybackUri) ?: return null
        return tracker.takeNotice(ref)
    }

    fun onPlayerError(context: Context, playbackUri: String?) {
        val message = noticeFor(playbackUri) ?: return
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(context.applicationContext, message, Toast.LENGTH_SHORT).show()
        }
    }
}
