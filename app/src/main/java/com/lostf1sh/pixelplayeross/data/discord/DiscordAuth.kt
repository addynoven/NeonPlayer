/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * Ported from Metrolist (GPL-3.0): shared/src/commonMain/kotlin/com/metrolist/shared/discord/DiscordAuth.kt
 * (OAuth2 + PKCE against the Discord application the owner registers; see docs/LASTFM_DISCORD_SETUP.md)
 */
package com.lostf1sh.pixelplayeross.data.discord

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom

data class DiscordAuthResult(val accessToken: String, val refreshToken: String, val expiresInSec: Long, val scope: String)

data class PkcePair(val verifier: String, val challenge: String)

data class DiscordAuthSession(val authorizeUrl: String, val redirectUri: String, val pkceVerifier: String, val state: String)

sealed class DiscordAuthException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class NetworkFailure(cause: Throwable) : DiscordAuthException("Network failure: ${cause.message}", cause)
    class InvalidGrant(message: String = "Invalid or expired grant") : DiscordAuthException(message)
    class StateMismatch : DiscordAuthException("OAuth state mismatch")
}

class DiscordAuth(private val client: OkHttpClient, private val appId: String) {
    fun createSession(): DiscordAuthSession {
        val pkce = generatePkcePair()
        val state = generateState()
        val url = DISCORD_OAUTH_AUTHORIZE + "?" + listOf(
            "client_id" to appId,
            "response_type" to "code",
            "redirect_uri" to DISCORD_REDIRECT_URI,
            "scope" to DISCORD_SCOPES,
            "state" to state,
            "code_challenge_method" to "S256",
            "code_challenge" to pkce.challenge,
        ).joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }
        return DiscordAuthSession(url, DISCORD_REDIRECT_URI, pkce.verifier, state)
    }

    suspend fun exchangeCode(code: String, verifier: String, state: String, expectedState: String): DiscordAuthResult {
        if (state != expectedState) throw DiscordAuthException.StateMismatch()
        return performTokenExchange(
            "authorization_code",
            mapOf("code" to code, "redirect_uri" to DISCORD_REDIRECT_URI, "code_verifier" to verifier),
        )
    }

    suspend fun refresh(refreshToken: String): DiscordAuthResult =
        performTokenExchange("refresh_token", mapOf("refresh_token" to refreshToken))

    private suspend fun performTokenExchange(grantType: String, extraParams: Map<String, String>): DiscordAuthResult {
        try {
            val form = FormBody.Builder().add("client_id", appId).add("grant_type", grantType)
                .apply { extraParams.forEach { (k, v) -> add(k, v) } }.build()
            val request = Request.Builder().url(DISCORD_OAUTH_TOKEN).post(form).build()
            return withContext(Dispatchers.IO) {
                client.newCall(request).execute().use { response ->
                    val body = response.body.string()
                    if (response.isSuccessful) {
                        val json = Json.parseToJsonElement(body).jsonObject
                        return@use DiscordAuthResult(
                            accessToken = json["access_token"]?.jsonPrimitive?.content ?: "",
                            refreshToken = json["refresh_token"]?.jsonPrimitive?.content ?: "",
                            expiresInSec = json["expires_in"]?.jsonPrimitive?.long ?: 0L,
                            scope = json["scope"]?.jsonPrimitive?.content ?: DISCORD_SCOPES,
                        )
                    }
                    val errorCode = runCatching {
                        Json.parseToJsonElement(body).jsonObject["error"]?.jsonPrimitive?.content
                    }.getOrNull()
                    if (response.code == 400 && errorCode == "invalid_grant") throw DiscordAuthException.InvalidGrant()
                    throw DiscordAuthException.NetworkFailure(Exception("HTTP ${response.code}: $body"))
                }
            }
        } catch (e: DiscordAuthException) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            throw DiscordAuthException.NetworkFailure(e)
        }
    }

    companion object {
        const val DISCORD_OAUTH_AUTHORIZE = "https://discord.com/oauth2/authorize"
        const val DISCORD_OAUTH_TOKEN = "https://discord.com/api/v10/oauth2/token"
        const val DISCORD_REDIRECT_URI = "neonplayer-auth://discord/callback"
        const val DISCORD_SCOPES = "openid sdk.social_layer_presence"

        fun generatePkcePair(): PkcePair {
            val verifier = base64UrlEncode(randomBytes(64))
            val challenge = base64UrlEncode(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
            return PkcePair(verifier, challenge)
        }

        fun generateState(): String = base64UrlEncode(randomBytes(16))

        private fun randomBytes(n: Int) = ByteArray(n).also { SecureRandom().nextBytes(it) }

        private fun base64UrlEncode(data: ByteArray): String =
            java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(data)
    }
}
