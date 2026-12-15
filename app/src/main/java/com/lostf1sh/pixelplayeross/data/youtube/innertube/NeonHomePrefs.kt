package com.lostf1sh.pixelplayeross.data.youtube.innertube

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Which Home the listener last picked: the online YouTube Music Home (default) or the local library
 * Home. Own SharedPreferences file so the upstream preferences and [NeonSettings] stay untouched.
 */
object NeonHomePrefs {
    private const val FILE = "neon_home"
    private const val KEY_ONLINE = "online_home"

    private var prefs: SharedPreferences? = null
    private val _online = MutableStateFlow(true)
    val online: StateFlow<Boolean> = _online.asStateFlow()

    /** Safe to call from every composition; loads the stored value once. */
    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        prefs = p
        _online.value = p.getBoolean(KEY_ONLINE, true)
    }

    fun setOnline(value: Boolean) {
        prefs?.edit()?.putBoolean(KEY_ONLINE, value)?.apply()
        _online.value = value
    }
}
