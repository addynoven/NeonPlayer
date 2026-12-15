/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * Ported from Metrolist (GPL-3.0): shared/src/commonMain/kotlin/com/metrolist/shared/discord/DiscordTokenStore.kt,
 * DiscordAuthSessionStore.kt (tokens and the pending PKCE session, kept in EncryptedSharedPreferences)
 */
package com.lostf1sh.pixelplayeross.data.discord

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import timber.log.Timber
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DiscordTokenStore @Inject constructor(@ApplicationContext private val context: Context) {
    private val prefs: SharedPreferences = createPrefs()

    private val _loggedIn = MutableStateFlow(!prefs.getString(KEY_ACCESS, null).isNullOrEmpty())
    val loggedIn: StateFlow<Boolean> = _loggedIn.asStateFlow()

    fun storeFull(accessToken: String, refreshToken: String, expiresInSec: Long) {
        prefs.edit()
            .putString(KEY_ACCESS, accessToken)
            .putString(KEY_REFRESH, refreshToken)
            .putLong(KEY_EXPIRES_AT, if (expiresInSec > 0) System.currentTimeMillis() / 1000L + expiresInSec else 0L)
            .apply()
        _loggedIn.value = accessToken.isNotEmpty()
    }

    fun accessToken(): String? = prefs.getString(KEY_ACCESS, null)?.takeIf { it.isNotEmpty() }
    fun refreshToken(): String? = prefs.getString(KEY_REFRESH, null)?.takeIf { it.isNotEmpty() }
    fun expiresAt(): Long = prefs.getLong(KEY_EXPIRES_AT, 0L)

    fun deviceVendorId(): String = synchronized(this) {
        prefs.getString(KEY_VENDOR, null) ?: UUID.randomUUID().toString().also { prefs.edit().putString(KEY_VENDOR, it).apply() }
    }

    fun clientUuid(): String = synchronized(this) {
        prefs.getString(KEY_CLIENT_UUID, null) ?: UUID.randomUUID().toString().also { prefs.edit().putString(KEY_CLIENT_UUID, it).apply() }
    }

    /** Pending OAuth session, so the redirect still matches after the process was killed in the browser. */
    fun savePendingSession(session: DiscordAuthSession) {
        prefs.edit().putString(KEY_PENDING_VERIFIER, session.pkceVerifier).putString(KEY_PENDING_STATE, session.state).apply()
    }

    fun takePendingSession(): Pair<String, String>? {
        val verifier = prefs.getString(KEY_PENDING_VERIFIER, null)
        val state = prefs.getString(KEY_PENDING_STATE, null)
        prefs.edit().remove(KEY_PENDING_VERIFIER).remove(KEY_PENDING_STATE).apply()
        return if (verifier != null && state != null) verifier to state else null
    }

    fun clear() {
        prefs.edit().remove(KEY_ACCESS).remove(KEY_REFRESH).remove(KEY_EXPIRES_AT)
            .remove(KEY_PENDING_VERIFIER).remove(KEY_PENDING_STATE).apply()
        _loggedIn.value = false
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
        Timber.e(e, "Discord: encrypted prefs unreadable, recreating")
        context.deleteSharedPreferences(PREFS_NAME)
        try {
            createEncrypted()
        } catch (e2: Exception) {
            Timber.e(e2, "Discord: encrypted prefs unavailable, using plain")
            context.getSharedPreferences("${PREFS_NAME}_plain", Context.MODE_PRIVATE)
        }
    }

    private companion object {
        const val PREFS_NAME = "neon_discord_prefs"
        const val KEY_ACCESS = "access_token"
        const val KEY_REFRESH = "refresh_token"
        const val KEY_EXPIRES_AT = "expires_at"
        const val KEY_VENDOR = "device_vendor_id"
        const val KEY_CLIENT_UUID = "client_uuid"
        const val KEY_PENDING_VERIFIER = "pending_pkce_verifier"
        const val KEY_PENDING_STATE = "pending_state"
    }
}
