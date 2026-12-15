/*
 * Copyright (C) Metrolist Project and contributors
 * Ported from Metrolist (GPL-3.0): shared/src/jvmSharedMain/kotlin/com/metrolist/shared/api/artwork/DirectCanvasProvider.kt
 * Unchanged: the Spotify search persisted query (hash and variables), the track matching rules, the public canvas
 * indexes (spicylyrics, auramusic) and the scdn.co trust check. Replaced: ktor with OkHttp ([CanvasHttp]) and the
 * signed-in Spotify import session, which NeonPlayer does not have (anonymous session only).
 */
package com.lostf1sh.pixelplayeross.data.canvas.spotify

import com.lostf1sh.pixelplayeross.data.canvas.CanvasHttp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import timber.log.Timber
import java.text.Normalizer
import java.util.Locale

class SpotifyCanvasProvider internal constructor(
    private val http: CanvasHttp,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val client = SpotifyAnonymousClient(http, now)
    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()
    private val cache = LinkedHashMap<List<Any?>, Pair<String?, Long>>(32, 0.75f, true)

    suspend fun getSpotifyCanvas(
        title: String,
        artist: String,
        duration: Long?,
        album: String? = null,
        primaryArtist: String? = null,
    ): String? {
        if (title.isBlank() || artist.isBlank()) return null
        val key = listOf(title, artist, primaryArtist, duration, album)
        // Metrolist: one lock serializes cold lookups.
        return mutex.withLock {
            cache[key]?.takeIf { it.second > now() }?.let { return@withLock it.first }
            val result = attempt { spotifyCanvas(client, title, artist, primaryArtist, album, duration) }
            cache[key] = result to (now() + if (result == null) 60_000 else 300_000)
            while (cache.size > 32) cache.remove(cache.keys.first())
            result
        }
    }

    private suspend fun attempt(block: suspend () -> String?): String? =
        try {
            withTimeoutOrNull(8_000) { block() }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Timber.w("Artwork lookup failed (${error::class.simpleName})")
            null
        }

    private suspend fun spotifyCanvas(
        client: SpotifyAnonymousClient,
        title: String,
        artist: String,
        primaryArtist: String?,
        album: String?,
        duration: Long?,
    ): String? {
        val variables =
            buildJsonObject {
                put("query", "$title $artist")
                put("limit", 10)
                put("offset", 0)
                put("numberOfTopResults", 10)
                put("includeArtistHasConcertsField", false)
                put("includeAudiobooks", true)
                put("includeAuthors", false)
                put("includePreReleases", true)
                put("includeAlbumPreReleases", false)
                put("includeEpisodeContentRatingsV2", true)
                put(
                    "sectionFilters",
                    buildJsonArray {
                        add("GENERIC")
                        add("VIDEO_CONTENT")
                    },
                )
            }
        val search = client.canvasQuery("searchTopResultsList", SPOTIFY_SEARCH_HASH, variables)
        val items =
            search
                .obj("data")
                ?.obj("searchV2")
                ?.obj("topResultsV2")
                ?.array("itemsV2")
                .orEmpty()
        val attemptedTrackIds = mutableSetOf<String>()
        for (candidateAlbum in listOf(album, null).distinct()) {
            for (item in items.take(10)) {
                val track = (item as? JsonObject)?.obj("item")?.obj("data") ?: continue
                if (track.text("__typename") != "Track") continue
                val id = track.text("id") ?: continue
                val artistNames =
                    track
                        .obj("artists")
                        ?.array("items")
                        .orEmpty()
                        .mapNotNull {
                            (it as? JsonObject)?.obj("profile")?.text("name")
                        }
                val artists = artistNames.joinToString(", ")
                if (!matches(
                        title,
                        artist,
                        candidateAlbum,
                        duration,
                        track.text("name"),
                        artists,
                        track.obj("albumOfTrack")?.text("name"),
                        track.obj("duration")?.text("totalMilliseconds")?.toLongOrNull(),
                        primaryArtist,
                        artistNames.firstOrNull(),
                    )
                ) {
                    continue
                }
                if (!attemptedTrackIds.add(id)) continue
                // Spotify returns no canvas to anonymous sessions (Metrolist's note), so go straight to the public indexes.
                val canvas = attempt { publicCanvas(id) }
                if (trustedMedia(canvas)) {
                    Timber.d("Resolved Spotify Canvas")
                    return canvas
                }
            }
        }
        return null
    }

    private suspend fun publicCanvas(trackId: String): String? {
        if (!trackId.matches(Regex("[A-Za-z0-9]{22}"))) return null
        val spicy =
            http.get("https://regional.canvasstore.slnode.spicylyrics.org/provider/canvaslist/$trackId", maxBytes = 64 * 1024)
        if (spicy.isSuccess) {
            val url =
                spicy.body
                    ?.let { json.parseToJsonElement(it) as? JsonObject }
                    ?.obj("data")
                    ?.obj(trackId)
                    ?.text("url")
            if (trustedMedia(url)) return url
        }
        val aura =
            http.get("https://canvas.auramusic.site/api/canvas", query = listOf("trackId" to trackId), maxBytes = 256 * 1024)
        if (!aura.isSuccess) return null
        return aura.body
            ?.let { json.parseToJsonElement(it) as? JsonObject }
            ?.text("canvasUrl")
            ?.takeIf { trustedMedia(it) }
    }

    companion object {
        private const val SPOTIFY_SEARCH_HASH = "12d940b3f7381506a82ff5382eb59b0ed65118656e6bcdfbe4cebc528f75d29d"

        internal fun trustedMedia(url: String?): Boolean = url != null && trustedHost(url, setOf("scdn.co"))

        private fun trustedHost(
            url: String,
            domains: Set<String>,
        ): Boolean {
            val parsed = runCatching { java.net.URI(url) }.getOrNull() ?: return false
            val host = parsed.host ?: return false
            return parsed.scheme == "https" && parsed.userInfo == null && (parsed.port == -1 || parsed.port == 443) &&
                domains.any { host == it || host.endsWith(".$it") }
        }

        internal fun matches(
            title: String,
            artist: String,
            album: String?,
            duration: Long?,
            foundTitle: String?,
            foundArtist: String?,
            foundAlbum: String?,
            foundDuration: Long?,
            primaryArtist: String? = null,
            foundPrimaryArtist: String? = null,
        ): Boolean {
            fun words(value: String?): Set<String> =
                Normalizer
                    .normalize(value.orEmpty(), Normalizer.Form.NFKD)
                    .replace(Regex("\\p{M}+"), "")
                    .lowercase(Locale.ROOT)
                    .split(Regex("[^\\p{L}\\p{N}]+"))
                    .filter { it.isNotBlank() && it !in setOf("feat", "ft", "featuring", "official", "video", "audio") }
                    .toSet()

            fun similarity(
                left: String?,
                right: String?,
            ): Double {
                val a = words(left)
                val b = words(right)
                return if (a.isEmpty() || b.isEmpty()) 0.0 else a.intersect(b).size.toDouble() / maxOf(a.size, b.size)
            }
            val requestedArtist = words(artist)
            val actualArtist = words(foundArtist)
            val requestedPrimary = words(primaryArtist)
            val actualPrimary = words(foundPrimaryArtist)
            val completeMatch = requestedArtist == actualArtist
            val primaryMatch = requestedPrimary.isNotEmpty() && requestedPrimary == actualPrimary
            if (requestedArtist.isEmpty() || !(completeMatch || primaryMatch)) return false
            return similarity(title, foundTitle) >= 0.75 &&
                (duration == null || duration <= 0 || foundDuration == null || kotlin.math.abs(duration - foundDuration) <= 10_000) &&
                (album.isNullOrBlank() || foundAlbum.isNullOrBlank() || similarity(album, foundAlbum) >= 0.5)
        }
    }
}

private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

private fun JsonObject.array(key: String): JsonArray? = this[key] as? JsonArray

private fun JsonObject.text(key: String): String? = this[key]?.jsonPrimitive?.content
