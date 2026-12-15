/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * Ported from Metrolist (GPL-3.0): KuGouLyricsProvider.kt
 */
package com.lostf1sh.pixelplayeross.data.network.lyrics

import com.google.gson.JsonParser
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.util.Base64
import kotlin.math.abs

class KuGouLyricsProvider(private val client: OkHttpClient) : ExternalLyricsProvider {
    override val id = "kugou"
    override val displayName = "KuGou"

    override suspend fun getLyrics(request: ExternalLyricsRequest): String? {
        val duration = (request.durationMs / 1000).toInt()
        val keyword = generateKeyword(request.title, request.artist, request.album)
        val searchResult = searchSongs(keyword, duration)
            ?: keyword.album
                ?.takeIf { it.isNotBlank() }
                ?.let { searchSongs(keyword.copy(album = null), duration) }
            ?: return null
        return downloadLyrics(searchResult.first, searchResult.second)?.let { normalize(it) }
    }

    private suspend fun searchSongs(keyword: Keyword, duration: Int): Pair<Long, String>? {
        val query = buildQuery(keyword)
        if (query.isEmpty()) return null
        val url = "https://lyrics.kugou.com/search".toHttpUrl().newBuilder()
            .addQueryParameter("ver", "1")
            .addQueryParameter("man", "yes")
            .addQueryParameter("client", "pc")
            .addQueryParameter("keyword", query)
            .apply { if (duration > 0) addQueryParameter("duration", (duration * 1_000L).toString()) }
            .build()
        val response = LyricsHttp.getText(client, url.toString()) ?: return null
        return pickCandidate(response, duration)
    }

    private suspend fun downloadLyrics(id: Long, accessKey: String): String? {
        val url = "https://lyrics.kugou.com/download".toHttpUrl().newBuilder()
            .addQueryParameter("fmt", "lrc")
            .addQueryParameter("charset", "utf8")
            .addQueryParameter("client", "pc")
            .addQueryParameter("ver", "1")
            .addQueryParameter("id", id.toString())
            .addQueryParameter("accesskey", accessKey)
            .build()
        val response = LyricsHttp.getText(client, url.toString()) ?: return null
        return decodeDownload(response)
    }

    data class Keyword(val title: String, val artist: String, val album: String? = null)

    companion object {
        private const val DURATION_TOLERANCE = 8

        internal fun buildQuery(keyword: Keyword): String = buildString {
            append(keyword.title)
            if (keyword.artist.isNotBlank()) {
                append(" - ")
                append(keyword.artist)
            }
            if (!keyword.album.isNullOrBlank()) {
                append(' ')
                append(keyword.album)
            }
        }.trim()

        /** The best candidate of a `/search` response: (id, accesskey), or null when none is close enough. */
        internal fun pickCandidate(response: String, duration: Int): Pair<Long, String>? {
            val root = JsonParser.parseString(response).asJsonObject
            val candidates = checkNotNull(root["candidates"]?.asJsonArray) { "Missing lyrics candidates" }
            val parsed = candidates.mapNotNull { el ->
                val obj = el.asJsonObject
                Triple(
                    obj["id"]?.asString?.toLongOrNull() ?: return@mapNotNull null,
                    obj["accesskey"]?.asString ?: return@mapNotNull null,
                    obj["duration"]?.asString?.toLongOrNull() ?: return@mapNotNull null
                )
            }
            if (duration <= 0) return parsed.firstOrNull()?.let { it.first to it.second }
            val best = parsed.minByOrNull { (_, _, d) -> durationDiffSeconds(d, duration) } ?: return null
            if (durationDiffSeconds(best.third, duration) > DURATION_TOLERANCE) return null
            return best.first to best.second
        }

        // KuGou reports milliseconds in some responses and seconds in others.
        internal fun durationDiffSeconds(candidateDuration: Long, targetSeconds: Int): Double {
            val secDiff = abs(candidateDuration - targetSeconds).toDouble()
            val msDiff = abs(candidateDuration - targetSeconds * 1_000L) / 1_000.0
            return minOf(secDiff, msDiff)
        }

        internal fun decodeDownload(response: String): String {
            val root = JsonParser.parseString(response).asJsonObject
            val content = checkNotNull(root["content"]?.asString) { "Missing lyrics content" }
            return String(Base64.getMimeDecoder().decode(content), Charsets.UTF_8)
        }

        internal fun generateKeyword(title: String, artist: String, album: String?) =
            Keyword(normalizeTitle(title), normalizeArtist(artist), album)

        internal fun normalizeTitle(title: String) =
            title
                .replace(Regex("\\(.*\\)"), "")
                .replace(Regex("（.*）"), "")
                .replace(Regex("「.*」"), "")
                .replace(Regex("『.*』"), "")
                .replace(Regex("<.*>"), "")
                .replace(Regex("《.*》"), "")
                .replace(Regex("〈.*〉"), "")
                .replace(Regex("＜.*＞"), "")
                .trim()

        internal fun normalizeArtist(artist: String) =
            artist
                .replace(", ", "、")
                .replace(" & ", "、")
                .replace(".", "")
                .replace("和", "、")
                .replace(Regex("\\(.*\\)"), "")
                .replace(Regex("（.*）"), "")
                .trim()

        private val TIMESTAMP = Regex("""\[(\d{1,3}):(\d{2})(?:\.(\d{1,3}))?\]""")
        private val CREDITS = Regex(
            "^(?:作词|作曲|词|曲|编曲|制作人|词曲|填词|混音|录音|监制|Lyrics|Composer|Composed by|Written by|Arranger|Producer|Lyrics\\s*by|Composed\\s*by|Written\\s*by)\\s*[:：]",
            RegexOption.IGNORE_CASE
        )

        /**
         * Keeps timed lines only and drops credit lines such as "作词 : ...".
         * NeonPlayer additions, from a captured response: KuGou writes credits as "Lyricsby：" and
         * "Composedby：" (no space), and HTML-escapes its text ("I&apos;ve").
         */
        internal fun normalize(lrc: String): String =
            lrc.lineSequence()
                .filter { it.contains(TIMESTAMP) }
                .filterNot { CREDITS.containsMatchIn(it.replace(TIMESTAMP, "").trim()) }
                .joinToString("\n")
                .let { unescapeHtml(it) }

        internal fun unescapeHtml(text: String): String =
            text.replace("&apos;", "'").replace("&#39;", "'").replace("&quot;", "\"")
                .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
    }
}
