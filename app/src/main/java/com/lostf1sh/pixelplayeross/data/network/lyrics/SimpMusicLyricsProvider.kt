/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * Ported from Metrolist (GPL-3.0): SimpMusicLyricsProvider.kt
 */
package com.lostf1sh.pixelplayeross.data.network.lyrics

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import okhttp3.OkHttpClient
import kotlin.math.abs

class SimpMusicLyricsProvider(private val client: OkHttpClient) : ExternalLyricsProvider {
    override val id = "simpmusic"
    override val displayName = "SimpMusic"
    override val needsVideoId = true

    private val baseUrl = "https://api-lyrics.simpmusic.org/v1"

    override suspend fun getLyrics(request: ExternalLyricsRequest): String? {
        val videoId = request.videoId ?: return null
        val responseText = LyricsHttp.getText(
            client,
            "$baseUrl/$videoId",
            mapOf("User-Agent" to "SimpMusicLyrics/1.0", "Accept" to "application/json")
        ) ?: return null
        return parse(responseText, request.durationMs)
    }

    companion object {
        /** Metrolist's `getLyrics` body after the HTTP call: pick the closest track and read its lyrics. */
        internal fun parse(responseText: String, duration: Long?): String? {
            check(responseText.isNotBlank()) { "Empty lyrics response" }
            val root = JsonParser.parseString(responseText).asJsonObject
            check(root["type"]?.asString == "success") { "Lyrics lookup failed" }

            val data = checkNotNull(root["data"]?.asJsonArray) { "Missing lyrics data" }
            if (data.size() == 0) return null
            val objects = data.map { it.asJsonObject }

            fun JsonObject.durationSeconds(): Int =
                this["durationSeconds"]?.takeIf { it.isJsonPrimitive }?.asInt ?: 0

            val tracks = if (duration != null && duration > 0) {
                val dSec = (duration / 1000).toInt()
                objects.filter { abs(it.durationSeconds() - dSec) <= 10 }.ifEmpty { objects }
            } else {
                objects
            }

            val best = if (duration != null) {
                val dSec = (duration / 1000).toInt()
                tracks.minByOrNull { abs(it.durationSeconds() - dSec) }
            } else {
                tracks.firstOrNull()
            } ?: return null

            fun JsonObject.text(key: String): String? =
                this[key]?.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it.isNotBlank() }

            val rawLyrics = best.text("richSyncLyrics") ?: best.text("syncedLyrics") ?: return null
            return rawLyrics.removeNoobSyncCredit()
        }

        private val TIMESTAMP_PREFIX = Regex("""^(?:\[\d{1,2}:\d{2}\.\d{2,3}])+""")

        internal fun String.removeNoobSyncCredit(): String =
            lines()
                .filterNot { line ->
                    line.trim().replace(TIMESTAMP_PREFIX, "").trim().equals("Synced by Noob.exe", ignoreCase = true)
                }
                .joinToString("\n")
                .trim()
    }
}
