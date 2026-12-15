package com.lostf1sh.pixelplayeross.data.lastfm

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

data class LastFmAccountState(
    val isConnected: Boolean = false,
    val userName: String? = null,
    /** Last.fm error 9: the stored session no longer matches the API key; sign in again. */
    val needsReauth: Boolean = false,
)

/** Last.fm session key in EncryptedSharedPreferences, the same pattern as the ListenBrainz token. */
@Singleton
class LastFmAccountStore @Inject constructor(@ApplicationContext private val context: Context) {
    private val prefs: SharedPreferences = createPrefs()

    @Volatile
    private var sessionKey: String? = prefs.getString(KEY_SESSION, null)

    private val _state = MutableStateFlow(
        LastFmAccountState(
            isConnected = sessionKey != null,
            userName = prefs.getString(KEY_USER, null),
            needsReauth = prefs.getBoolean(KEY_REAUTH, false),
        )
    )
    val state: StateFlow<LastFmAccountState> = _state.asStateFlow()

    fun session(): String? = sessionKey
    fun userName(): String? = _state.value.userName

    /** Session key when connected and not known to be expired. */
    fun usableSession(): String? = sessionKey.takeIf { !_state.value.needsReauth }

    fun save(session: LastFmSession) {
        sessionKey = session.key
        prefs.edit().putString(KEY_SESSION, session.key).putString(KEY_USER, session.name).putBoolean(KEY_REAUTH, false).apply()
        _state.value = LastFmAccountState(isConnected = true, userName = session.name)
    }

    fun markExpired() {
        if (sessionKey == null || _state.value.needsReauth) return
        prefs.edit().putBoolean(KEY_REAUTH, true).apply()
        _state.value = _state.value.copy(needsReauth = true)
    }

    fun clear() {
        sessionKey = null
        prefs.edit().clear().apply()
        _state.value = LastFmAccountState()
    }

    private fun createEncrypted(): SharedPreferences {
        val masterKey = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        return EncryptedSharedPreferences.create(
            context, PREFS_NAME, masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    private fun createPrefs(): SharedPreferences = try {
        createEncrypted()
    } catch (e: Exception) {
        Timber.e(e, "LastFm: encrypted prefs unreadable, recreating")
        context.deleteSharedPreferences(PREFS_NAME)
        try {
            createEncrypted()
        } catch (e2: Exception) {
            Timber.e(e2, "LastFm: encrypted prefs unavailable, using plain")
            context.getSharedPreferences("${PREFS_NAME}_plain", Context.MODE_PRIVATE)
        }
    }

    private companion object {
        const val PREFS_NAME = "neon_lastfm_prefs"
        const val KEY_SESSION = "session_key"
        const val KEY_USER = "user_name"
        const val KEY_REAUTH = "needs_reauth"
    }
}
