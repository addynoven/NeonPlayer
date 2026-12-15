/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * Ported from Metrolist (GPL-3.0): shared/src/commonMain/kotlin/com/metrolist/shared/api/lastfm/LastFM.kt (getMobileSession, updateNowPlaying, scrobble)
 */
package com.lostf1sh.pixelplayeross.data.lastfm

import com.lostf1sh.pixelplayeross.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class LastFmSession(val name: String = "", val key: String = "", val subscriber: Int = 0)

@Serializable
data class LastFmAuthResponse(val session: LastFmSession? = null, val error: Int? = null, val message: String? = null)

enum class LastFmLoginFailure { INVALID_CREDENTIALS, CONNECTION, SERVICE, NOT_CONFIGURED }

fun Throwable.lastFmLoginFailure(): LastFmLoginFailure = when {
    this is ScrobbleApiException && apiErrorCode == 4 -> LastFmLoginFailure.INVALID_CREDENTIALS
    this is ScrobbleApiException && disposition == ScrobbleFailureDisposition.PERMANENT && apiErrorCode == null &&
        message?.contains("API key", ignoreCase = true) == true -> LastFmLoginFailure.NOT_CONFIGURED
    this is IOException -> LastFmLoginFailure.CONNECTION
    else -> LastFmLoginFailure.SERVICE
}

/** Last.fm API credentials; empty unless the owner supplied them at build time (see docs/LASTFM_DISCORD_SETUP.md). */
data class LastFmCredentials(val apiKey: String, val secret: String) {
    val configured: Boolean get() = apiKey.isNotBlank() && secret.isNotBlank()

    companion object {
        fun fromBuildConfig() = LastFmCredentials(BuildConfig.LASTFM_API_KEY, BuildConfig.LASTFM_SECRET)
    }
}

/**
 * Last.fm 2.0 API client. OkHttp port of Metrolist's ktor-based `LastFM` object: same methods,
 * same parameters, same signature and error handling.
 */
@Singleton
class LastFmApi @Inject constructor(private val client: OkHttpClient) {
    var credentials: LastFmCredentials = LastFmCredentials.fromBuildConfig()
        internal set

    val isConfigured: Boolean get() = credentials.configured

    suspend fun getMobileSession(username: String, password: String): Result<LastFmAuthResponse> = catchingApi {
        val params = mutableMapOf(
            "method" to "auth.getMobileSession",
            "username" to username,
            "password" to password,
            "api_key" to credentials.apiKey,
        )
        val payload = signedPost(params)
        val auth = try {
            LastFmProtocol.json.decodeFromJsonElement<LastFmAuthResponse>(payload)
        } catch (e: Exception) {
            throw Exception("Failed to parse Last.fm success response: ${e.message}")
        }
        check(auth.session != null && auth.session.key.isNotBlank() && auth.session.name.isNotBlank()) {
            "Last.fm returned an invalid session"
        }
        auth
    }

    suspend fun updateNowPlaying(
        session: String,
        artist: String,
        track: String,
        album: String? = null,
        albumArtist: String? = null,
        durationSec: Long? = null,
    ): Result<Unit> = catchingApi {
        val params = mutableMapOf(
            "method" to "track.updateNowPlaying",
            "artist" to artist,
            "track" to track,
            "api_key" to credentials.apiKey,
            "sk" to session,
        )
        album?.let { params["album"] = it }
        albumArtist?.let { params["albumArtist"] = it }
        durationSec?.let { params["duration"] = it.toString() }
        signedPost(params)
        Unit
    }

    suspend fun scrobble(
        session: String,
        artist: String,
        track: String,
        timestampSec: Long,
        album: String? = null,
        albumArtist: String? = null,
        durationSec: Long? = null,
    ): Result<Unit> = catchingApi {
        val params = mutableMapOf(
            "method" to "track.scrobble",
            "artist" to artist,
            "track" to track,
            "timestamp" to timestampSec.toString(),
            "api_key" to credentials.apiKey,
            "sk" to session,
            "chosenByUser" to "1",
        )
        album?.let { params["album"] = it }
        albumArtist?.let { params["albumArtist"] = it }
        durationSec?.let { params["duration"] = it.toString() }
        val accepted = LastFmProtocol.acceptedScrobbles(signedPost(params))
        if (accepted == null || accepted <= 0) {
            throw ScrobbleApiException("Last.fm did not accept the scrobble", retryable = false)
        }
    }

    private suspend fun signedPost(params: Map<String, String>): JsonObject {
        if (!credentials.configured) {
            throw ScrobbleApiException(
                "Last.fm API key or secret is missing. Please configure LASTFM_API_KEY and LASTFM_SECRET in local.properties or gradle.properties.",
                ScrobbleFailureDisposition.PERMANENT,
            )
        }
        val signature = LastFmProtocol.generateSignature(params, credentials.secret)
        val form = FormBody.Builder().apply {
            params.forEach { (k, v) -> add(k, v) }
            add("api_sig", signature)
            add("format", "json")
        }.build()
        val request = Request.Builder().url(API_ROOT).post(form).build()
        return withContext(Dispatchers.IO) {
            client.newCall(request).execute().use { response ->
                val body = response.body.string()
                LastFmProtocol.validateResponse(response.code, body, response.header("Retry-After")).jsonObject
            }
        }
    }

    private suspend inline fun <T> catchingApi(crossinline block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (error: CancellationException) {
        throw error
    } catch (error: Throwable) {
        Result.failure(error)
    }

    companion object {
        const val API_ROOT = "https://ws.audioscrobbler.com/2.0/"
    }
}
