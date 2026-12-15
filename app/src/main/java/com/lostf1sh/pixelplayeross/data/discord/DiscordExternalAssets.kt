/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * Ported from Metrolist (GPL-3.0): shared/src/commonMain/kotlin/com/metrolist/shared/discord/DiscordExternalAssets.kt
 */
package com.lostf1sh.pixelplayeross.data.discord

import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.add
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import timber.log.Timber

/**
 * Turns an https image URL into the `mp:external/...` asset path Discord accepts in presence
 * assets. Failed lookups back off per URL, as in Metrolist.
 */
class DiscordExternalAssets(
    private val nowMs: () -> Long = { SystemClock.elapsedRealtime() },
) {
    private data class Entry(val asset: String?, val attempts: Int = 0, val retryAtMs: Long = 0L)

    @Volatile private var cache: Map<String, Entry> = emptyMap()
    private val requests = Mutex()

    fun peekCache(imageUrl: String): String? {
        if (imageUrl.isBlank() || imageUrl.startsWith("mp:")) return imageUrl
        return cache[imageUrl]?.asset
    }

    suspend fun resolveAll(
        imageUrls: List<String>,
        appId: String,
        token: String,
        client: OkHttpClient,
        superProperties: String,
    ): Map<String, String> = requests.withLock {
        val resolved = mutableMapOf<String, String>()
        val missing = mutableListOf<String>()
        imageUrls.asSequence().filter { it.isNotBlank() }.distinct().forEach { url ->
            val cached = cache[url]
            when {
                url.startsWith("mp:") -> resolved[url] = url
                cached?.asset != null -> resolved[url] = cached.asset
                cached != null && nowMs() < cached.retryAtMs -> Unit
                else -> missing.add(url)
            }
        }
        if (missing.isEmpty()) return@withLock resolved

        var retryAfterMs = 0L
        try {
            val body = buildJsonObject { putJsonArray("urls") { missing.forEach { add(it) } } }.toString()
            val request = Request.Builder()
                .url("https://discord.com/api/v9/applications/$appId/external-assets")
                .header("Authorization", token)
                .header("User-Agent", DiscordSuperProperties.USER_AGENT)
                .header("X-Super-Properties", superProperties)
                .post(body.toRequestBody("application/json".toMediaType()))
                .build()
            withContext(Dispatchers.IO) {
                client.newCall(request).execute().use { response ->
                    val text = response.body.string()
                    if (response.isSuccessful && text.isNotBlank()) {
                        parseResponse(text, missing).forEach { (url, asset) ->
                            cache = cache + (url to Entry(asset))
                            resolved[url] = asset
                        }
                    } else {
                        retryAfterMs = when (response.code) {
                            429 -> (response.header("Retry-After")?.toDoubleOrNull()
                                ?: runCatching { JSON.parseToJsonElement(text).jsonObject["retry_after"]?.jsonPrimitive?.doubleOrNull }.getOrNull())
                                ?.takeIf { it.isFinite() && it > 0 }?.let { (it * 1_000).toLong() } ?: 0L
                            in 400..499 -> 30 * 60_000L
                            else -> 0L
                        }
                        Timber.w("Discord external-assets: HTTP %d for %d urls", response.code, missing.size)
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Timber.w(e, "Discord external-assets failed for %d urls", missing.size)
        }
        missing.filter { it !in resolved }.forEach { url ->
            val attempts = ((cache[url]?.attempts ?: 0) + 1).coerceAtMost(7)
            val backoffMs = (30_000L * (1L shl (attempts - 1))).coerceAtMost(30 * 60_000L)
            cache = cache + (url to Entry(null, attempts, nowMs() + maxOf(backoffMs, retryAfterMs)))
        }
        if (cache.size > CACHE_MAX_SIZE) cache = cache - cache.keys.take(cache.size - CACHE_MAX_SIZE).toSet()
        resolved
    }

    fun clearCache() {
        cache = emptyMap()
    }

    companion object {
        private const val CACHE_MAX_SIZE = 128
        private val JSON = Json { ignoreUnknownKeys = true }

        /** Maps request urls to `mp:` asset paths from the API reply (an array of `{url, external_asset_path}`). */
        internal fun parseResponse(text: String, requested: List<String>): Map<String, String> {
            val array = (JSON.parseToJsonElement(text) as? JsonArray) ?: return emptyMap()
            val out = linkedMapOf<String, String>()
            array.forEachIndexed { index, element ->
                val item = element as? JsonObject ?: return@forEachIndexed
                val path = item["external_asset_path"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@forEachIndexed
                val original = item["url"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: requested.getOrNull(index)
                if (original != null && original in requested) out[original] = "mp:$path"
            }
            return out
        }
    }
}
