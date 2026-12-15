package com.lostf1sh.pixelplayeross.data.youtube.filter

import android.content.Context
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.neon.NeonContentSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import timber.log.Timber
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** Pure decision, kept apart from the network so it is unit-testable. Mirrors Metrolist's `SongBlockSnapshot.isBlocked`. */
object ContentFilterRules {
    /**
     * [flags] null means the lookup failed: the song stays (fail open) because hiding a song on a
     * network error would make search look empty for no reason.
     */
    fun isBlocked(
        flags: YouTubeContentFlags?,
        explicitOnly: Boolean,
        hideExplicit: Boolean,
        hideAi: Boolean,
        onAiBlocklist: Boolean
    ): Boolean {
        if (hideAi && onAiBlocklist) return true
        if (flags == null) return false
        return (!explicitOnly && hideExplicit && flags.explicit) ||
            (explicitOnly && !flags.explicit) ||
            (hideAi && flags.aiGenerated)
    }
}

/**
 * Applies the explicit-only / SFW / hide-AI switches to YouTube search results.
 *
 * Flags come from one InnerTube `/next` call per video (ANDROID_MUSIC, the same call Metrolist uses
 * for its AI label), cached in memory. NewPipeExtractor search results carry neither flag, so there
 * is no way to filter without that lookup.
 */
class YouTubeContentFilter(
    private val okHttpClient: OkHttpClient,
    private val context: Context
) {
    private data class Cached(val flags: YouTubeContentFlags?, val expiresAt: Long)

    private val cache = ConcurrentHashMap<String, Cached>()
    private val requests = Semaphore(MAX_PARALLEL)
    private val client by lazy {
        okHttpClient.newBuilder().callTimeout(REQUEST_TIMEOUT_MS, java.util.concurrent.TimeUnit.MILLISECONDS).build()
    }

    @Volatile private var blocklist: Set<String> = emptySet()
    @Volatile private var blocklistLoadedAt = 0L

    /** Songs that pass the active filters, in their original order. Returns [songs] untouched when no filter is on. */
    suspend fun filter(songs: List<Song>, videoIdOf: (Song) -> String?): List<Song> {
        NeonContentSettings.init(context)
        if (!NeonContentSettings.anyFilterActive() || songs.isEmpty()) return songs
        val explicitOnly = NeonContentSettings.explicitOnly.value
        val hideExplicit = NeonContentSettings.hideExplicit.value
        val hideAi = NeonContentSettings.hideAiMusic.value
        if (hideAi) ensureBlocklist()
        val needsLookup = explicitOnly || hideExplicit || hideAi

        // One shared budget for the whole page so a slow network never stalls a search for long.
        val flagsById: Map<String, YouTubeContentFlags?> = if (needsLookup) {
            withTimeoutOrNull(TOTAL_BUDGET_MS) {
                coroutineScope {
                    songs.mapNotNull(videoIdOf).distinct()
                        .map { id -> async { id to flagsFor(id) } }
                        .awaitAll().toMap()
                }
            } ?: emptyMap()
        } else {
            emptyMap()
        }
        val list = blocklist
        return songs.filterNot { song ->
            val id = videoIdOf(song)
            val onList = hideAi && song.displayNames().any { AiSlopBlocklist.matches(list, null, it) }
            ContentFilterRules.isBlocked(id?.let { flagsById[it] }, explicitOnly, hideExplicit, hideAi, onList)
        }
    }

    private fun Song.displayNames(): List<String> = (artists.map { it.name } + artist).filter { it.isNotBlank() }

    private suspend fun flagsFor(videoId: String): YouTubeContentFlags? {
        val now = System.currentTimeMillis()
        cache[videoId]?.takeIf { it.expiresAt > now }?.let { return it.flags }
        val flags = requests.withPermit { fetchFlags(videoId) }
        cache[videoId] = Cached(flags, now + if (flags == null) FAILED_TTL_MS else OK_TTL_MS)
        if (cache.size > MAX_CACHE) cache.keys.take(cache.size - MAX_CACHE).forEach(cache::remove)
        return flags
    }

    private suspend fun fetchFlags(videoId: String): YouTubeContentFlags? = withContext(Dispatchers.IO) {
        try {
            val body = JSONObject()
                .put("videoId", videoId)
                .put(
                    "context",
                    JSONObject().put(
                        "client",
                        JSONObject()
                            .put("clientName", "ANDROID_MUSIC")
                            .put("clientVersion", "9.49.51")
                            .put("hl", "en")
                            .put("gl", "US")
                    )
                )
            val request = Request.Builder()
                .url("https://music.youtube.com/youtubei/v1/next?prettyPrint=false&fields=${YouTubeContentFlagsParser.FIELDS}")
                .header("Origin", "https://music.youtube.com")
                .post(body.toString().toRequestBody("application/json".toMediaType()))
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val text = response.body?.source()?.let { src ->
                    src.request(MAX_BODY_BYTES + 1)
                    if (src.buffer.size > MAX_BODY_BYTES) null else src.buffer.readUtf8()
                } ?: return@use null
                YouTubeContentFlagsParser.parse(text, videoId)
            }
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.d(e, "Content flag lookup failed for %s", videoId)
            null
        }
    }

    private suspend fun ensureBlocklist() {
        val now = System.currentTimeMillis()
        if (blocklist.isNotEmpty() && now - blocklistLoadedAt < AiSlopBlocklist.REFRESH_INTERVAL_MS) return
        withContext(Dispatchers.IO) {
            val file = File(context.cacheDir, "aislop_blocklist.txt")
            if (blocklist.isEmpty() && file.exists()) {
                runCatching { blocklist = AiSlopBlocklist.parse(file.readText()) }
                blocklistLoadedAt = file.lastModified()
            }
            if (blocklist.isNotEmpty() && now - blocklistLoadedAt < AiSlopBlocklist.REFRESH_INTERVAL_MS) return@withContext
            try {
                client.newBuilder().callTimeout(30_000, java.util.concurrent.TimeUnit.MILLISECONDS).build()
                    .newCall(Request.Builder().url(AiSlopBlocklist.SOURCE_URL).build()).execute().use { response ->
                        check(response.isSuccessful) { "AI blocklist request failed (${response.code})" }
                        AiSlopBlocklist.checkDeclaredSize(response.body?.contentLength()?.takeIf { it >= 0 })
                        val text = response.body?.string().orEmpty()
                        blocklist = AiSlopBlocklist.parseDownloaded(text)
                        blocklistLoadedAt = now
                        file.writeText(text)
                    }
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "AI blocklist refresh failed; keeping %d cached entries", blocklist.size)
            }
        }
    }

    private companion object {
        const val MAX_PARALLEL = 3
        const val REQUEST_TIMEOUT_MS = 5_000L
        const val TOTAL_BUDGET_MS = 6_000L
        const val OK_TTL_MS = 6L * 60 * 60 * 1000
        const val FAILED_TTL_MS = 60_000L
        const val MAX_CACHE = 4096
        const val MAX_BODY_BYTES = 16L * 1024
    }
}
