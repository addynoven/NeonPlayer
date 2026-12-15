package com.lostf1sh.pixelplayeross.data.neon

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Switches for the Metrolist-derived features: Canvas (looping artwork behind the player) and
 * the YouTube content filters. Own SharedPreferences file so [NeonSettings] stays untouched.
 *
 * [init] is idempotent; every Hilt class that reads a flag calls it with its application context.
 */
object NeonContentSettings {
    private const val FILE = "neon_content_settings"
    private const val KEY_CANVAS = "canvas_enabled"
    private const val KEY_EXPLICIT_ONLY = "explicit_only"
    private const val KEY_HIDE_EXPLICIT = "hide_explicit"
    private const val KEY_HIDE_AI = "hide_ai_music"

    private var prefs: SharedPreferences? = null

    private val _canvasEnabled = MutableStateFlow(false)
    val canvasEnabled: StateFlow<Boolean> = _canvasEnabled.asStateFlow()

    private val _explicitOnly = MutableStateFlow(false)
    val explicitOnly: StateFlow<Boolean> = _explicitOnly.asStateFlow()

    /** "SFW only": drop songs YouTube marks Explicit. Ignored while [explicitOnly] is on (Metrolist rule). */
    private val _hideExplicit = MutableStateFlow(false)
    val hideExplicit: StateFlow<Boolean> = _hideExplicit.asStateFlow()

    private val _hideAiMusic = MutableStateFlow(false)
    val hideAiMusic: StateFlow<Boolean> = _hideAiMusic.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        prefs = p
        _canvasEnabled.value = p.getBoolean(KEY_CANVAS, false)
        _explicitOnly.value = p.getBoolean(KEY_EXPLICIT_ONLY, false)
        _hideExplicit.value = p.getBoolean(KEY_HIDE_EXPLICIT, false)
        _hideAiMusic.value = p.getBoolean(KEY_HIDE_AI, false)
    }

    fun setCanvasEnabled(value: Boolean) = put(KEY_CANVAS, value, _canvasEnabled)
    fun setExplicitOnly(value: Boolean) = put(KEY_EXPLICIT_ONLY, value, _explicitOnly)
    fun setHideExplicit(value: Boolean) = put(KEY_HIDE_EXPLICIT, value, _hideExplicit)
    fun setHideAiMusic(value: Boolean) = put(KEY_HIDE_AI, value, _hideAiMusic)

    private fun put(key: String, value: Boolean, flow: MutableStateFlow<Boolean>) {
        prefs?.edit()?.putBoolean(key, value)?.apply()
        flow.value = value
    }

    /** True when any YouTube filter needs a per-song lookup. */
    fun anyFilterActive(): Boolean = _explicitOnly.value || _hideExplicit.value || _hideAiMusic.value
}
