package com.lostf1sh.pixelplayeross.data.neon

import android.content.Context
import android.content.SharedPreferences
import com.lostf1sh.pixelplayeross.data.junk.JunkSoundFilter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * NeonPlayer's own small settings, kept in their own SharedPreferences file so the upstream
 * preferences repository stays untouched. Reads are synchronous on purpose: the local scan
 * query builder and the playback listeners are not coroutine code.
 *
 * Call [init] once from `Application.onCreate`.
 */
object NeonSettings {
    private const val FILE = "neon_settings"
    private const val KEY_HIDE_JUNK = "hide_junk_sounds"
    private const val KEY_REMEMBER_POSITION = "remember_position"
    private const val KEY_INCOGNITO = "incognito"

    private var prefs: SharedPreferences? = null

    private val _hideJunkSounds = MutableStateFlow(true)
    val hideJunkSounds: StateFlow<Boolean> = _hideJunkSounds.asStateFlow()

    private val _rememberPosition = MutableStateFlow(true)
    val rememberPosition: StateFlow<Boolean> = _rememberPosition.asStateFlow()

    private val _incognito = MutableStateFlow(false)
    val incognito: StateFlow<Boolean> = _incognito.asStateFlow()

    fun init(context: Context) {
        val p = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        prefs = p
        NeonLyricsSettings.init(p) // NEON: lyrics providers and translation
        com.lostf1sh.pixelplayeross.data.network.lyrics.NeonLyricsTranslator.attach(context) // NEON: translation cache folder
        _hideJunkSounds.value = p.getBoolean(KEY_HIDE_JUNK, true)
        _rememberPosition.value = p.getBoolean(KEY_REMEMBER_POSITION, true)
        _incognito.value = p.getBoolean(KEY_INCOGNITO, false)
        JunkSoundFilter.enabled = _hideJunkSounds.value
        IncognitoGate.enabled = _incognito.value
    }

    fun setHideJunkSounds(value: Boolean) {
        prefs?.edit()?.putBoolean(KEY_HIDE_JUNK, value)?.apply()
        _hideJunkSounds.value = value
        JunkSoundFilter.enabled = value
    }

    fun setRememberPosition(value: Boolean) {
        prefs?.edit()?.putBoolean(KEY_REMEMBER_POSITION, value)?.apply()
        _rememberPosition.value = value
    }

    fun setIncognito(value: Boolean) {
        prefs?.edit()?.putBoolean(KEY_INCOGNITO, value)?.apply()
        _incognito.value = value
        IncognitoGate.enabled = value
    }
}

/**
 * Single gate for everything that records listening. While [enabled], recording points skip
 * their write. Playback itself is never affected.
 */
object IncognitoGate {
    @Volatile
    var enabled: Boolean = false

    /** True when it is fine to record (incognito is off). */
    fun canRecord(incognito: Boolean = enabled): Boolean = !incognito
}
