/*
 * Copyright (C) Metrolist Project and contributors (spotlib by meow.nyx)
 * Ported from Metrolist (GPL-3.0): shared/src/jvmSharedMain/kotlin/meow/nyx/spotlib/{SpotifyClient,Auth,Config}.kt
 * The anonymous web-player token exchange (TOTP, /api/token, client token) and the persisted-query POST to
 * api-partner.spotify.com/pathfinder are Metrolist's. Dropped: sign-in with an sp_dc cookie, library/playlist
 * calls and the cookie jar; the anonymous session lives in memory only. ktor became OkHttp via [CanvasHttp].
 */
package com.lostf1sh.pixelplayeross.data.canvas.spotify

import com.lostf1sh.pixelplayeross.data.canvas.CanvasHttp
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.UUID

internal const val SPOTIFY_USER_AGENT = "Mozilla/5.0 (X11; Linux x86_64; rv:153.0) Gecko/20100101 Firefox/153.0"
internal const val SPOTIFY_APP_VERSION = "1.2.96.390.gd46a85db"
internal const val SPOTIFY_WEB_CLIENT_ID = "d8a5ed958d274c2e8ee717e6a4b0971d"
private const val TOKEN_URL = "https://open.spotify.com/api/token"
private const val CLIENT_TOKEN_URL = "https://clienttoken.spotify.com/v1/clienttoken"
private const val PATHFINDER_URL = "https://api-partner.spotify.com/pathfinder/v2/query"
private const val CLIENT_TOKEN_MAX_AGE_MS = 12L * 60 * 60 * 1000

open class SpotifyException(message: String) : Exception(message)
class SpotifyAuthException(message: String) : SpotifyException(message)
class SpotifySessionExpiredException(message: String) : SpotifyException(message)

@Serializable
internal data class TokenResponse(
    val accessToken: String? = null,
    val accessTokenExpirationTimestampMs: Long? = null,
    val isAnonymous: Boolean = true,
)

@Serializable
internal data class ClientTokenResponse(
    val response_type: String? = null,
    val granted_token: GrantedToken? = null,
)

@Serializable
internal data class GrantedToken(
    val token: String? = null,
)

/** Anonymous web-player session: enough to search tracks, which is all Canvas needs from Spotify. */
internal class SpotifyAnonymousClient(
    private val http: CanvasHttp,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val authMutex = Mutex()
    private var accessToken: String? = null
    private var accessTokenExpiresAtMs = 0L
    private var clientToken: String? = null
    private var clientTokenFetchedAtMs = 0L
    private val deviceId = UUID.randomUUID().toString()

    private val accessTokenValid: Boolean
        get() = accessToken != null && accessTokenExpiresAtMs - now() > 60_000L
    private val clientTokenValid: Boolean
        get() = clientToken != null && now() - clientTokenFetchedAtMs < CLIENT_TOKEN_MAX_AGE_MS

    private fun baseHeaders() = mapOf("User-Agent" to SPOTIFY_USER_AGENT)

    private suspend fun ensureAuth() {
        authMutex.withLock {
            if (!accessTokenValid) {
                val token = fetchAccessToken()
                accessToken = token.accessToken
                accessTokenExpiresAtMs = token.accessTokenExpirationTimestampMs ?: 0L
            }
            if (!clientTokenValid) {
                clientToken = fetchClientToken()
                clientTokenFetchedAtMs = now()
            }
        }
    }

    private suspend fun fetchAccessToken(): TokenResponse {
        val code = SpotifyTotp.code(now())
        val url = "$TOKEN_URL?reason=init&productType=web-player&totp=$code&totpServer=$code&totpVer=${SpotifyTotp.version()}"
        val response = http.get(url, headers = baseHeaders() + mapOf("Accept" to "*/*", "Referer" to "https://open.spotify.com/"))
        if (!response.isSuccess) {
            val message = "/api/token failed: HTTP ${response.code}"
            if (response.code == 401 || response.code == 403) throw SpotifySessionExpiredException(message)
            throw SpotifyAuthException(message)
        }
        val body = json.parseToJsonElement(response.body ?: throw SpotifyAuthException("token response too large")).jsonObject
        val token = json.decodeFromJsonElement(TokenResponse.serializer(), body)
        if (token.accessToken == null) throw SpotifyAuthException("/api/token returned no access token")
        return token
    }

    private suspend fun fetchClientToken(): String {
        val payload =
            buildJsonObject {
                put(
                    "client_data",
                    buildJsonObject {
                        put("client_version", SPOTIFY_APP_VERSION)
                        put("client_id", SPOTIFY_WEB_CLIENT_ID)
                        put(
                            "js_sdk_data",
                            buildJsonObject {
                                put("device_brand", "unknown")
                                put("device_model", "unknown")
                                put("os", "android")
                                put("os_version", "unknown")
                                put("device_id", deviceId)
                                put("device_type", "computer")
                            },
                        )
                    },
                )
            }
        val response =
            http.post(
                CLIENT_TOKEN_URL,
                payload.toString().toRequestBody("application/json".toMediaType()),
                headers = baseHeaders() + mapOf(
                    "Accept" to "application/json",
                    "Origin" to "https://open.spotify.com",
                    "Referer" to "https://open.spotify.com/",
                ),
            )
        if (!response.isSuccess) throw SpotifyAuthException("clienttoken failed: HTTP ${response.code}")
        val body = json.parseToJsonElement(response.body ?: throw SpotifyAuthException("token response too large")).jsonObject
        return json.decodeFromJsonElement(ClientTokenResponse.serializer(), body).granted_token?.token
            ?: throw SpotifyAuthException("clienttoken returned no token")
    }

    /** Metrolist's `canvasQuery`: one retry with fresh tokens when the session has expired. */
    suspend fun canvasQuery(operation: String, hash: String, variables: JsonObject): JsonObject =
        try {
            query(operation, hash, variables, 256 * 1024, rateLimitRetries = 0)
        } catch (error: SpotifySessionExpiredException) {
            accessToken = null
            clientToken = null
            query(operation, hash, variables, 256 * 1024, rateLimitRetries = 0)
        }

    suspend fun query(
        operation: String,
        hash: String,
        variables: JsonObject,
        maxResponseBytes: Int = 2 * 1024 * 1024,
        rateLimitRetries: Int = 2,
    ): JsonObject {
        val body =
            buildJsonObject {
                put("variables", variables)
                put("operationName", operation)
                put(
                    "extensions",
                    buildJsonObject {
                        put(
                            "persistedQuery",
                            buildJsonObject {
                                put("version", 1)
                                put("sha256Hash", hash)
                            },
                        )
                    },
                )
            }

        suspend fun postQuery() = run {
            ensureAuth()
            val access = accessToken ?: throw SpotifyAuthException("not logged in (no access token)")
            val client = clientToken ?: throw SpotifyAuthException("not logged in (no client token)")
            http.post(
                PATHFINDER_URL,
                json.encodeToString(JsonObject.serializer(), body).toRequestBody("application/json;charset=UTF-8".toMediaType()),
                headers = baseHeaders() + mapOf(
                    "Accept" to "application/json",
                    "Origin" to "https://open.spotify.com",
                    "Referer" to "https://open.spotify.com/",
                    "app-platform" to "WebPlayer",
                    "spotify-app-version" to SPOTIFY_APP_VERSION,
                    "Authorization" to "Bearer $access",
                    "client-token" to client,
                ),
                maxBytes = maxResponseBytes,
            )
        }
        var retries = 0
        var response = postQuery()
        while (response.code == 429 && retries++ < rateLimitRetries) {
            val retryAfterSeconds = response.header("Retry-After")?.toLongOrNull()?.takeIf { it >= 0 } ?: 2L
            delay(retryAfterSeconds * 1000)
            response = postQuery()
        }
        if (response.code == 429) throw SpotifyException("$operation: Spotify rate limited")
        if (response.code == 401) throw SpotifySessionExpiredException("$operation: Spotify session expired")
        if (response.code >= 400) throw SpotifyException("$operation: HTTP ${response.code}")
        val data = json.parseToJsonElement(response.body ?: throw SpotifyException("$operation: response too large")).jsonObject
        if (data["errors"] != null) throw SpotifyException("$operation: Spotify returned GraphQL errors")
        return data
    }
}
