/*
 * Copyright (C) Metrolist contributors (MetrolistGroup/innertubex, GPL-3.0).
 * Ported from Metrolist (GPL-3.0): InnerTube.kt (browse, next, ytClient headers, fetchHomepageVisitorData),
 * models/YouTubeClient.kt (WEB_REMIX, toContext), models/Context.kt, pages/InnerTubePages.kt (page entry points
 * and the visitor carry-over in `parse`).
 * Adapted for NeonPlayer: Ktor replaced by the app's OkHttp client, anonymous requests only (no login,
 * no cookies, no PoToken).
 */
package com.lostf1sh.pixelplayeross.data.youtube.innertube

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** WEB_REMIX values copied from Metrolist's `YouTubeClient.WEB_REMIX`. */
internal object YtWebRemix {
    const val CLIENT_NAME = "WEB_REMIX"
    const val CLIENT_VERSION = "1.20260707.12.00"
    const val CLIENT_ID = "67"
    const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"
    const val ORIGIN = "https://music.youtube.com"
    const val API_BASE = "$ORIGIN/youtubei/v1"
}

/** A page's own request context, kept so a continuation can reuse the visitor that served the page. */
internal fun parseVisitorData(html: String): String? =
    Regex(""""(?:VISITOR_DATA|visitorData)"\s*:\s*"([^"]+)"""").find(html)?.groupValues?.get(1)

/**
 * Builds the InnerTube request context exactly like `YouTubeClient.toContext` in Metrolist.
 * A blank locale part is sent as null because InnerTube answers 400 for an empty gl or hl.
 */
internal fun buildYtContext(hl: String, gl: String, visitorData: String?): JsonObject =
    buildJsonObject {
        put(
            "client",
            buildJsonObject {
                put("clientName", YtWebRemix.CLIENT_NAME)
                put("clientVersion", YtWebRemix.CLIENT_VERSION)
                put("gl", gl.ifBlank { null })
                put("hl", hl.ifBlank { null })
                put("visitorData", visitorData)
            },
        )
        put("request", buildJsonObject { put("useSsl", true) })
        put("user", buildJsonObject { put("lockedSafetyMode", false) })
    }

internal fun acceptLanguageHeader(hl: String, gl: String): String {
    val languageTag = hl.replace('_', '-')
    val regionalTag = if ('-' in languageTag || gl.isEmpty()) languageTag else "$languageTag-$gl"
    val fallback = languageTag.substringBefore('-')
    return if (regionalTag == fallback) regionalTag else "$regionalTag,$fallback;q=0.9"
}

/**
 * Anonymous YouTube Music InnerTube client for the browse pages Metrolist's Home, artist and album
 * screens use. Responses are decoded with the ported [PageParser].
 */
@Singleton
class YtMusicClient @Inject constructor(
    okHttpClient: OkHttpClient,
) {
    private val http: OkHttpClient = okHttpClient.newBuilder()
        .callTimeout(25, TimeUnit.SECONDS)
        .build()

    @Volatile private var visitorData: String? = null

    private val hl: String get() = Locale.getDefault().language.ifBlank { "en" }
    private val gl: String get() = Locale.getDefault().country.ifBlank { "US" }

    /** Page entry points, mirroring `InnerTubePages.kt`. */
    suspend fun home(params: String? = null): BrowsePage = browsePage("FEmusic_home", params)

    suspend fun explore(): BrowsePage = browsePage("FEmusic_explore")

    suspend fun charts(params: String? = null): BrowsePage = browsePage("FEmusic_charts", params)

    suspend fun moodsAndGenres(): BrowsePage = browsePage("FEmusic_moods_and_genres")

    suspend fun browsePage(browseId: String, params: String? = null): BrowsePage =
        parse(PageParser::browsePage) { browse(browseId = browseId, params = params) }

    suspend fun moreSections(continuation: PageContinuation): BrowsePage =
        parse(PageParser::browsePage, continuation) {
            browse(continuation = continuation.token, requestVisitorData = continuation.visitorData)
        }

    suspend fun artistPage(browseId: String): ArtistPage? =
        parse({ PageParser.artistPage(it, browseId) }) { browse(browseId = browseId) }

    suspend fun albumPage(browseId: String): AlbumPage? =
        parse({ PageParser.albumPage(it, browseId) }) { browse(browseId = browseId) }

    suspend fun playlistPage(playlistId: String): PlaylistPage? {
        val browseId = if (playlistId.startsWith("VL")) playlistId else "VL$playlistId"
        return parse({ PageParser.playlistPage(it, browseId) }) { browse(browseId = browseId) }
    }

    suspend fun moreItems(continuation: PageContinuation): ItemsPage<YTItem> =
        parse(PageParser::itemsPage, continuation) {
            browse(continuation = continuation.token, requestVisitorData = continuation.visitorData)
        }

    suspend fun watchQueue(videoId: String? = null, playlistId: String? = null, params: String? = null): WatchQueue {
        require(videoId != null || playlistId != null) { "A video or playlist ID is required" }
        return parse(PageParser::watchQueue) { next(videoId = videoId, playlistId = playlistId, params = params) }
    }

    suspend fun searchPage(query: String, filter: SearchFilter? = null): SearchPage =
        parse(PageParser::searchPage) { search(query, filter?.params) }

    // ---- transport -----------------------------------------------------------------------------------

    private suspend fun browse(
        browseId: String? = null,
        params: String? = null,
        continuation: String? = null,
        requestVisitorData: String? = null,
    ): String = post("browse", requestVisitorData) {
        browseId?.let { put("browseId", it) }
        params?.let { put("params", it) }
        continuation?.let { put("continuation", it) }
    }

    private suspend fun next(
        videoId: String? = null,
        playlistId: String? = null,
        params: String? = null,
    ): String = post("next") {
        videoId?.let { put("videoId", it) }
        playlistId?.let { put("playlistId", it) }
        params?.let { put("params", it) }
        put("contentCheckOk", true)
        put("racyCheckOk", true)
    }

    private suspend fun search(query: String, params: String?): String = post("search") {
        put("query", query)
        params?.let { put("params", it) }
    }

    private suspend fun post(
        endpoint: String,
        requestVisitorData: String? = null,
        body: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit,
    ): String = withContext(Dispatchers.IO) {
        val visitor = requestVisitorData ?: ensureVisitorData()
        val json = buildJsonObject {
            put("context", buildYtContext(hl, gl, visitor))
            body()
        }
        val request = Request.Builder()
            .url("${YtWebRemix.API_BASE}/$endpoint?prettyPrint=false")
            .post(json.toString().toRequestBody("application/json".toMediaType()))
            .header("X-Goog-Api-Format-Version", "1")
            .header("X-YouTube-Client-Name", YtWebRemix.CLIENT_ID)
            .header("X-YouTube-Client-Version", YtWebRemix.CLIENT_VERSION)
            .header("Origin", YtWebRemix.ORIGIN)
            .header("X-Origin", YtWebRemix.ORIGIN)
            .header("Referer", "${YtWebRemix.ORIGIN}/")
            .header("Accept-Language", acceptLanguageHeader(hl, gl))
            .header("User-Agent", YtWebRemix.USER_AGENT)
            .apply { visitor?.let { header("X-Goog-Visitor-Id", it) } }
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("InnerTube $endpoint failed with HTTP ${response.code}")
            val source = response.body?.source() ?: throw IOException("InnerTube $endpoint returned no body")
            // A bounded read, like Metrolist's bodyAsJsonObjectLimited.
            source.request(MAX_PAGE_BYTES + 1L)
            if (source.buffer.size > MAX_PAGE_BYTES) throw IOException("InnerTube $endpoint response too large")
            source.readUtf8()
        }
    }

    /** Port of `fetchHomepageVisitorData`: the visitor id comes from the music.youtube.com landing page. */
    private suspend fun ensureVisitorData(): String? {
        visitorData?.let { return it }
        val fetched = withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder()
                    .url(YtWebRemix.ORIGIN)
                    .header("User-Agent", YtWebRemix.USER_AGENT)
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .header("Accept-Language", acceptLanguageHeader(hl, gl))
                    .build()
                http.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    val source = response.body?.source() ?: return@use null
                    source.request(MAX_VISITOR_BYTES)
                    val prefix = source.buffer.snapshot().utf8()
                    parseVisitorData(prefix)
                }
            }.getOrNull()
        }
        if (!fetched.isNullOrBlank()) visitorData = fetched
        return fetched
    }

    // Keep a continuation response on its original visitor when YouTube omits responseContext (port of `parse`).
    private suspend fun <T> parse(
        block: (JsonObject) -> T,
        continuation: PageContinuation? = null,
        request: suspend () -> String,
    ): T {
        if (continuation == null) ensureVisitorData()
        val raw = request()
        return withContext(Dispatchers.Default) {
            val root = Json.parseToJsonElement(raw) as? JsonObject ?: throw IOException("InnerTube response is not an object")
            val context = root["responseContext"] as? JsonObject
            val visitor =
                (context?.get("visitorData") as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.takeIf(String::isNotBlank)
                    ?: continuation?.visitorData
                    ?: visitorData
            val contextWithVisitor = context.orEmpty() + listOfNotNull(visitor?.let { "visitorData" to JsonPrimitive(it) })
            block(JsonObject(root + ("responseContext" to JsonObject(contextWithVisitor))))
        }
    }

    private companion object {
        const val MAX_PAGE_BYTES = 4L * 1024 * 1024
        const val MAX_VISITOR_BYTES = 512L * 1024
    }
}

/** YouTube Music search filters, passed as the search `params` (copied from Metrolist's `SearchFilter`). */
enum class SearchFilter(val params: String) {
    SONGS("EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D"),
    VIDEOS("EgWKAQIQAWoKEAkQChAFEAMQBA%3D%3D"),
    ALBUMS("EgWKAQIYAWoKEAkQChAFEAMQBA%3D%3D"),
    ARTISTS("EgWKAQIgAWoKEAkQChAFEAMQBA%3D%3D"),
    FEATURED_PLAYLISTS("EgeKAQQoADgBagwQDhAKEAMQBRAJEAQ%3D"),
    COMMUNITY_PLAYLISTS("EgeKAQQoAEABagoQAxAEEAoQCRAF"),
}
