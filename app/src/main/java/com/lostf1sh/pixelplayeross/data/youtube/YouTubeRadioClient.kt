/*
 * Ported from Metrolist (GPL-3.0): https://github.com/MetrolistGroup/Metrolist
 * Original files: shared/.../api/YouTubeRepository.kt (startRadio, startRadioQueue,
 * continueRadioQueue, nextResponse) and innertubex InnerTube.next / NextBody,
 * Copyright (C) Metrolist contributors.
 * Adapted: OkHttp instead of Ktor, anonymous session (no cookies, no login), no response de-duplication.
 */
package com.lostf1sh.pixelplayeross.data.youtube

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/**
 * InnerTube `/next` for YouTube Music radio: the `RDAMVM<videoId>` mix playlist of a song, and its
 * continuation pages. Same WEB_REMIX context as the player client in [YouTubeMusicRepository].
 */
class YouTubeRadioClient(private val okHttpClient: OkHttpClient) {

    /** [classic] keeps Metrolist's 13.x behaviour: the plain related-queue first, the mix only as a fallback. */
    suspend fun startRadioQueue(videoId: String, classic: Boolean = false): RadioQueuePage {
        val mixPlaylistId = mixPlaylistId(videoId)
        if (!classic) return startRadioQueue(videoId, playlistId = mixPlaylistId)

        val firstPage = YouTubeRadioParser.parseRadioQueueResponse(nextResponse(videoId))
        if (firstPage.continuation == null && firstPage.songs.isNotEmpty() && firstPage.songs.all { it.id == videoId }) {
            currentCoroutineContext().ensureActive()
            try {
                val fallback = YouTubeRadioParser.parseRadioQueueResponse(nextResponse(videoId, playlistId = mixPlaylistId))
                return when {
                    fallback.continuation == null && fallback.songs.none { it.id != videoId } -> firstPage
                    fallback.songs.any { it.id == videoId } -> fallback
                    // Playback from a pasted link can fall back to the seed metadata.
                    else -> fallback.copy(songs = listOf(firstPage.songs.first()) + fallback.songs)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                return firstPage
            }
        }
        return firstPage
    }

    suspend fun startRadioQueue(videoId: String, playlistId: String?, params: String? = null): RadioQueuePage =
        YouTubeRadioParser.parseRadioQueueResponse(nextResponse(videoId, playlistId, params))

    suspend fun continueRadioQueue(continuation: String): RadioQueuePage =
        YouTubeRadioParser.parseRadioQueueResponse(nextResponse(continuation = continuation))

    private suspend fun nextResponse(
        videoId: String? = null,
        playlistId: String? = null,
        params: String? = null,
        continuation: String? = null,
    ): JsonObject = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("$ENDPOINT?prettyPrint=false")
            .post(nextBody(videoId, playlistId, params, continuation).toRequestBody(JSON))
            .header("User-Agent", USER_AGENT)
            .header("Accept-Language", "en-US,en;q=0.9")
            .header("X-YouTube-Client-Name", CLIENT_ID)
            .header("X-YouTube-Client-Version", CLIENT_VERSION)
            .header("Origin", "https://music.youtube.com")
            .header("Referer", "https://music.youtube.com/")
            .build()
        okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Next request failed with HTTP ${response.code}")
            Json.parseToJsonElement(response.body.string()) as JsonObject
        }
    }

    companion object {
        private const val ENDPOINT = "https://music.youtube.com/youtubei/v1/next"
        private const val CLIENT_ID = "67"
        private const val CLIENT_VERSION = "1.20260114.03.00"
        private const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
        private val JSON = "application/json".toMediaType()

        /** The auto-generated "radio" playlist YouTube Music keeps for every song. */
        fun mixPlaylistId(videoId: String): String = "RDAMVM$videoId"

        /** Metrolist's `NextBody`: same field names, `null` fields are left out. */
        internal fun nextBody(
            videoId: String?,
            playlistId: String?,
            params: String?,
            continuation: String?,
        ): String = buildJsonObject {
            put("context", buildJsonObject {
                put("client", buildJsonObject {
                    put("clientName", "WEB_REMIX")
                    put("clientVersion", CLIENT_VERSION)
                    put("hl", "en")
                    put("gl", "US")
                })
            })
            videoId?.let { put("videoId", it) }
            playlistId?.let { put("playlistId", it) }
            params?.let { put("params", it) }
            continuation?.let { put("continuation", it) }
            put("contentCheckOk", true)
            put("racyCheckOk", true)
        }.toString()
    }
}
