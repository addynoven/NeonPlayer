/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * Ported from Metrolist (GPL-3.0): BetterLyricsProvider.kt
 * The request logic (album fallback, query names) and the `lyricOffset` handling are Metrolist's.
 * The TTML itself is read by NeonPlayer's existing `TtmlLyricsParser` instead of Metrolist's MLX parser.
 */
package com.lostf1sh.pixelplayeross.data.network.lyrics

import com.google.gson.JsonParser
import com.lostf1sh.pixelplayeross.utils.LyricsUtils
import com.lostf1sh.pixelplayeross.utils.TtmlLyricsParser
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

class BetterLyricsProvider(private val client: OkHttpClient) : ExternalLyricsProvider {
    override val id = "betterlyrics"
    override val displayName = "BetterLyrics"

    override suspend fun getLyrics(request: ExternalLyricsRequest): String? {
        val album = request.album?.trim()?.takeIf { it.isNotEmpty() }
        fetchTtml(request, album)?.let { return convert(it) }
        if (album != null) {
            fetchTtml(request, album = null)?.let { return convert(it) }
        }
        return null
    }

    private suspend fun fetchTtml(request: ExternalLyricsRequest, album: String?): String? {
        val url = "https://lyrics-api.boidu.dev/getLyrics".toHttpUrl().newBuilder()
            .addQueryParameter("s", request.title)
            .addQueryParameter("a", request.artist)
            .apply {
                if (request.durationMs > 0) addQueryParameter("d", (request.durationMs / 1000).toString())
                if (album != null) addQueryParameter("al", album)
            }
            .build()
        val body = LyricsHttp.getText(client, url.toString(), mapOf("Accept" to "application/json")) ?: return null
        return parseResponse(body)
    }

    companion object {
        /** The `ttml` field of a `/getLyrics` response, or null when it is empty. */
        internal fun parseResponse(body: String): String? =
            JsonParser.parseString(body).asJsonObject["ttml"]
                ?.takeIf { it.isJsonPrimitive }
                ?.asString
                ?.takeIf { it.isNotBlank() }

        private val LYRIC_OFFSET = Regex("""lyricOffset\s*=\s*"([^"]*)"""")

        /** The `<audio lyricOffset="…">` value of a TTML document in seconds, 0 when absent. */
        internal fun lyricOffsetSeconds(ttml: String): Double =
            LYRIC_OFFSET.find(ttml)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0

        /**
         * Reads the TTML into enhanced LRC and shifts every timestamp by the document's global
         * `lyricOffset`, as Metrolist's parser does for each begin and end time.
         */
        internal fun convert(ttml: String): String {
            val lrc = TtmlLyricsParser.parseToEnhancedLrc(ttml)
            check(!lrc.isNullOrBlank()) { "Invalid TTML lyrics" }
            return shiftTimestamps(lrc, Math.round(lyricOffsetSeconds(ttml) * 1000.0))
        }

        private val TIMESTAMP = Regex("""([\[<])(\d{1,3}):(\d{2})\.(\d{2,3})([\]>])""")

        internal fun shiftTimestamps(lrc: String, offsetMs: Long): String {
            if (offsetMs == 0L) return lrc
            return TIMESTAMP.replace(lrc) { m ->
                val fraction = m.groupValues[4]
                val millis = if (fraction.length == 2) fraction.toLong() * 10 else fraction.toLong()
                val total = (m.groupValues[2].toLong() * 60_000L + m.groupValues[3].toLong() * 1_000L + millis + offsetMs)
                    .coerceAtLeast(0L)
                m.groupValues[1] + LyricsUtils.formatLrcTimestamp(total.toInt()) + m.groupValues[5]
            }
        }
    }
}
