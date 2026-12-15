package com.lostf1sh.pixelplayeross.data.youtube

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The autoplay switch, in the same `neon_settings` file as `NeonSettings` but kept here so that
 * file stays a one-owner hot spot. [init] is idempotent; both the player and the settings screen call it.
 */
object YouTubeRadioSettings {
    private const val FILE = "neon_settings"
    private const val KEY_AUTOPLAY = "youtube_autoplay"

    private var prefs: SharedPreferences? = null
    private val _autoplay = MutableStateFlow(false)

    /** Refill the queue with similar songs when a YouTube queue is nearly over. Off by default. */
    val autoplay: StateFlow<Boolean> = _autoplay.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        prefs = p
        _autoplay.value = p.getBoolean(KEY_AUTOPLAY, false)
    }

    fun setAutoplay(value: Boolean) {
        prefs?.edit()?.putBoolean(KEY_AUTOPLAY, value)?.apply()
        _autoplay.value = value
    }
}
