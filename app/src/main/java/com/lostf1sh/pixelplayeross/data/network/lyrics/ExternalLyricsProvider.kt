/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * Ported from Metrolist (GPL-3.0): shared/src/commonMain/kotlin/com/metrolist/shared/api/lyrics/
 * (LyricsClient.kt, LyricsResponse.kt). The provider interface and the HTTP helper are NeonPlayer's
 * adaptation of Metrolist's Ktor based provider classes onto OkHttp.
 */
package com.lostf1sh.pixelplayeross.data.network.lyrics

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/** What a provider needs to look a song up. [videoId] is only known for YouTube songs. */
data class ExternalLyricsRequest(
    val title: String,
    val artist: String,
    val durationMs: Long,
    val album: String? = null,
    val videoId: String? = null
)

/**
 * One online lyrics source. [getLyrics] returns raw lyrics text (LRC or enhanced LRC) that
 * `LyricsUtils.parseLyrics` reads, or null when the source has nothing for the song.
 * Network and parse failures throw; the caller treats them as "this source has nothing".
 */
interface ExternalLyricsProvider {
    /** Stable id stored in settings. */
    val id: String
    val displayName: String

    /** True when the source is keyed by YouTube video id, so it is skipped for local songs. */
    val needsVideoId: Boolean get() = false

    suspend fun getLyrics(request: ExternalLyricsRequest): String?
}

/** Thrown for a non-success status other than "not found". */
class LyricsHttpStatusException(val status: Int) : IOException("Lyrics request failed ($status)")

/** Port of Metrolist's `readLyricsText`: a missing lyric (404) is null, other failures throw. */
internal object LyricsHttp {
    const val MAX_RESPONSE_BYTES = 1024L * 1024L

    suspend fun getText(
        client: OkHttpClient,
        url: String,
        headers: Map<String, String> = emptyMap(),
        maxBytes: Long = MAX_RESPONSE_BYTES
    ): String? = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url).apply { headers.forEach { (k, v) -> header(k, v) } }.build()
        client.newCall(request).execute().use { response ->
            if (response.code == 404) return@use null
            if (!response.isSuccessful) throw LyricsHttpStatusException(response.code)
            val body = response.body ?: return@use null
            val declared = body.contentLength()
            if (declared > maxBytes) throw IOException("Lyrics response too large")
            val bytes = body.source().let { source ->
                source.request(maxBytes + 1)
                if (source.buffer.size > maxBytes) throw IOException("Lyrics response too large")
                source.buffer.readByteArray()
            }
            String(bytes, Charsets.UTF_8)
        }
    }
}
