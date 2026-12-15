/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * Ported from Metrolist (GPL-3.0): LimusicLyricsProvider.kt
 * The response model and validation are Metrolist's. The result is written as enhanced LRC
 * (NeonPlayer's own format) instead of Metrolist's MLX document.
 */
package com.lostf1sh.pixelplayeross.data.network.lyrics

import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.lostf1sh.pixelplayeross.data.model.BackgroundVocals
import com.lostf1sh.pixelplayeross.data.model.SyncedLine
import com.lostf1sh.pixelplayeross.data.model.SyncedWord
import com.lostf1sh.pixelplayeross.utils.LyricsUtils
import okhttp3.OkHttpClient

class LimusicLyricsProvider(private val client: OkHttpClient) : ExternalLyricsProvider {
    override val id = "limusic"
    override val displayName = "Limusic"
    override val needsVideoId = true

    override suspend fun getLyrics(request: ExternalLyricsRequest): String? {
        val videoId = request.videoId ?: return null
        if (!videoIdPattern.matches(videoId)) return null
        val body = LyricsHttp.getText(
            client,
            "https://lyrics.limusic.app/v1/lyrics/$videoId",
            mapOf("User-Agent" to "NeonPlayer (https://github.com/addynoven/NeonPlayer)")
        ) ?: return null
        return toEnhancedLrc(body, videoId)
    }

    companion object {
        private val videoIdPattern = Regex("[A-Za-z0-9_-]{11}")
        private val gson = Gson()

        internal fun toEnhancedLrc(body: String, videoId: String): String? {
            val result = gson.fromJson(body, LimusicLyrics::class.java) ?: return null
            if (result.videoId != videoId || result.instrumental || result.lines.isNullOrEmpty()) return null
            val synced = mutableListOf<SyncedLine>()
            val unsynced = mutableListOf<String>()
            for (line in result.lines) {
                val text = line.text.orEmpty()
                val words = line.words.orEmpty()
                val start = line.start ?: words.minOfOrNull { it.start }
                if (start == null && text.isBlank()) continue
                check(start == null || start >= 0) { "Invalid Limusic line timing" }
                check(words.all { it.start >= 0 && it.end >= it.start }) { "Invalid Limusic word timing" }
                if (start == null) {
                    unsynced += text
                    continue
                }
                val (backing, lead) = words.partition { it.bg }
                val leadWords = lead.ifEmpty { backing }.map { it.toSyncedWord() }
                val background = backing.takeIf { lead.isNotEmpty() && it.isNotEmpty() }?.let { bg ->
                    BackgroundVocals(text = bg.joinToString("") { it.text }.trim(), words = bg.map { it.toSyncedWord() })
                }
                synced += SyncedLine(
                    time = start.toInt(),
                    line = if (lead.isEmpty() && backing.isNotEmpty()) "" else text,
                    words = leadWords.takeIf { it.isNotEmpty() },
                    voice = line.agent?.removePrefix("v")?.toIntOrNull(),
                    background = background
                )
            }
            if (synced.isEmpty()) return unsynced.takeIf { it.isNotEmpty() }?.joinToString("\n")
            return LyricsUtils.toEnhancedLrc(synced)
        }

        private fun LimusicWord.toSyncedWord() = SyncedWord(
            time = start.toInt(),
            word = text,
            startsNewWord = false,
            endTime = end.toInt()
        )
    }
}

internal data class LimusicLyrics(
    @SerializedName("video_id") val videoId: String? = null,
    val authors: List<String>? = null,
    val singers: Map<String, String>? = null,
    val instrumental: Boolean = false,
    val lines: List<LimusicLine>? = null
)

internal data class LimusicLine(
    val text: String? = null,
    @SerializedName("time_ms") val start: Long? = null,
    @SerializedName("end_time_ms") val end: Long? = null,
    val words: List<LimusicWord>? = null,
    val agent: String? = null,
    val romanized: String? = null
)

internal data class LimusicWord(
    val text: String = "",
    @SerializedName("start_ms") val start: Long = 0,
    @SerializedName("end_ms") val end: Long = 0,
    val bg: Boolean = false
)
