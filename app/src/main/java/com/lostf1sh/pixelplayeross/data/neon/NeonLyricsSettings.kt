package com.lostf1sh.pixelplayeross.data.neon

import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Which translation service turns lyrics into the listener's language. */
enum class LyricsTranslationService(val id: String) {
    GOOGLE("google"),
    DEEPL("deepl");

    companion object {
        fun fromId(id: String?): LyricsTranslationService = entries.firstOrNull { it.id == id } ?: GOOGLE
    }
}

/**
 * NeonPlayer's lyrics settings: which extra lyrics sources are on, and machine translation.
 * Lives in the same `neon_settings` file as [NeonSettings], which calls [init] once.
 */
object NeonLyricsSettings {
    private const val KEY_DISABLED_PROVIDERS = "lyrics_disabled_providers"
    private const val KEY_TRANSLATE = "lyrics_translate"
    private const val KEY_TRANSLATE_SERVICE = "lyrics_translate_service"
    private const val KEY_TRANSLATE_TARGET = "lyrics_translate_target"
    private const val KEY_ROMANIZE_ONLINE = "lyrics_romanize_online"

    private var prefs: SharedPreferences? = null

    // Stored as the set of switched-off ids, so a provider added later starts on (as in Metrolist).
    private val _disabledProviders = MutableStateFlow<Set<String>>(emptySet())
    val disabledProviders: StateFlow<Set<String>> = _disabledProviders.asStateFlow()

    private val _translate = MutableStateFlow(false)
    val translate: StateFlow<Boolean> = _translate.asStateFlow()

    private val _translateService = MutableStateFlow(LyricsTranslationService.GOOGLE)
    val translateService: StateFlow<LyricsTranslationService> = _translateService.asStateFlow()

    /** BCP-47 language code lyrics are translated into. Empty means the device language. */
    private val _translateTarget = MutableStateFlow("")
    val translateTarget: StateFlow<String> = _translateTarget.asStateFlow()

    private val _romanizeOnline = MutableStateFlow(false)
    val romanizeOnline: StateFlow<Boolean> = _romanizeOnline.asStateFlow()

    fun init(p: SharedPreferences) {
        prefs = p
        _disabledProviders.value = p.getStringSet(KEY_DISABLED_PROVIDERS, emptySet()).orEmpty().toSet()
        _translate.value = p.getBoolean(KEY_TRANSLATE, false)
        _translateService.value = LyricsTranslationService.fromId(p.getString(KEY_TRANSLATE_SERVICE, null))
        _translateTarget.value = p.getString(KEY_TRANSLATE_TARGET, "").orEmpty()
        _romanizeOnline.value = p.getBoolean(KEY_ROMANIZE_ONLINE, false)
    }

    fun isProviderEnabled(id: String): Boolean = id !in _disabledProviders.value

    fun setProviderEnabled(id: String, enabled: Boolean) {
        val next = if (enabled) _disabledProviders.value - id else _disabledProviders.value + id
        prefs?.edit()?.putStringSet(KEY_DISABLED_PROVIDERS, next)?.apply()
        _disabledProviders.value = next
    }

    fun setTranslate(value: Boolean) {
        prefs?.edit()?.putBoolean(KEY_TRANSLATE, value)?.apply()
        _translate.value = value
    }

    fun setTranslateService(value: LyricsTranslationService) {
        prefs?.edit()?.putString(KEY_TRANSLATE_SERVICE, value.id)?.apply()
        _translateService.value = value
    }

    fun setTranslateTarget(code: String) {
        prefs?.edit()?.putString(KEY_TRANSLATE_TARGET, code)?.apply()
        _translateTarget.value = code
    }

    fun setRomanizeOnline(value: Boolean) {
        prefs?.edit()?.putBoolean(KEY_ROMANIZE_ONLINE, value)?.apply()
        _romanizeOnline.value = value
    }
}
