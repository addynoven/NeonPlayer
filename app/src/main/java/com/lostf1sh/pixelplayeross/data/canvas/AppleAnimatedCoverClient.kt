/*
 * Copyright (C) Metrolist Project and contributors
 * Ported from Metrolist (GPL-3.0): shared/src/commonMain/kotlin/com/metrolist/shared/api/artwork/AnimatedArtworkService.kt
 * Ported unchanged: the iTunes search / artist lookup strategy, `resolveCollectionIds`, the Apple Music dev-token
 * scrape, the AMP `editorialVideo` request and parsing, and the HLS variant choice. Replaced: the ktor client
 * (OkHttp via [CanvasHttp]), Metrolist's Settings (country comes from the device locale, resolution is capped at
 * 720), the disk cache (memory only) and the artist-artwork half of the service (not used for Canvas).
 */
package com.lostf1sh.pixelplayeross.data.canvas

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import timber.log.Timber
import java.util.Locale
import kotlin.io.encoding.Base64
import kotlin.time.Duration.Companion.milliseconds

data class AnimatedCoverResult(
    val url: String,
    val tallUrl: String? = null,
    val previewImageUrl: String? = null,
    val tallPreviewImageUrl: String? = null,
    val squareIsTallFallback: Boolean = false,
)

internal class MotionVideos(
    val url: String,
    val tallUrl: String?,
    val previewImageUrl: String?,
    val tallPreviewImageUrl: String?,
    val squareIsTallFallback: Boolean,
)

internal class AppleAnimatedCoverClient(
    private val http: CanvasHttp,
    private val country: () -> String = { Locale.getDefault().country.ifBlank { "US" } },
    private val language: () -> String = { Locale.getDefault().toLanguageTag() },
) {
    private class TokenCache(val token: String, val expiresAt: Long)

    private var tokenCache: TokenCache? = null
    private val tokenMutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** Metrolist's `fetchAnimatedCover` without the disk cache; [maxDimension] is 720 for a background. */
    suspend fun fetchAnimatedCover(
        title: String,
        artist: String,
        album: String? = null,
        explicit: Boolean? = null,
        includeTallVariant: Boolean = true,
        maxDimension: Int = 720,
    ): AnimatedCoverResult? {
        if (title.length > MAX_METADATA_CHARS || artist.length > MAX_METADATA_CHARS || (album?.length ?: 0) > MAX_METADATA_CHARS) {
            return null
        }
        val artworkExplicitness = resolveArtworkExplicitness(album, explicit)
        try {
            Timber.d("Fetching animated artwork")
            val collectionIds = resolveCollectionIds(title, artist, album, artworkExplicitness)
            if (collectionIds.isEmpty()) {
                Timber.d("[FAIL] No animated artwork collection ID")
                return null
            }
            val country = country()
            val token = getDevToken(country)
            if (token == null) {
                Timber.w("[FAIL] Cannot get Apple Music dev token")
                return null
            }
            for (collectionId in collectionIds) {
                val motionVideo = fetchMotionVideo(collectionId, token, country) ?: continue
                val mp4Url =
                    try {
                        resolveBestVariant(motionVideo.url, maxDimension)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        currentCoroutineContext().ensureActive()
                        Timber.w("Animated artwork candidate failed (${e::class.simpleName})")
                        continue
                    }
                if (mp4Url != null && isTrustedAnimatedArtworkUrl(mp4Url)) {
                    Timber.d("[OK] Resolved animated artwork")
                    val tall =
                        when {
                            !includeTallVariant -> Result.success(null)
                            motionVideo.tallUrl == motionVideo.url -> Result.success(mp4Url)
                            else -> resolveTallVariant(motionVideo.tallUrl, maxDimension)
                        }
                    return AnimatedCoverResult(
                        url = mp4Url,
                        tallUrl = tall.getOrNull(),
                        previewImageUrl = motionVideo.previewImageUrl,
                        tallPreviewImageUrl = motionVideo.tallPreviewImageUrl,
                        squareIsTallFallback = motionVideo.squareIsTallFallback,
                    )
                }
            }
            Timber.d("[FAIL] No suitable variant found in m3u8")
            return null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            Timber.w("Animated artwork fetch failed (${e::class.simpleName})")
            return null
        }
    }

    internal suspend fun resolveCollectionIds(
        title: String,
        artist: String,
        album: String?,
        explicit: Boolean?,
    ): List<Long> {
        val cleanTitle = cleanTitleText(title)
        val cleanArtist = normalizeArtist(artist)
        val cleanAlbum = normalizeAlbumOrNull(album)
        val isVariantTitle = isVariantTitle(title, cleanTitle)

        val seen = mutableSetOf<Long>()
        val allResults = mutableListOf<Pair<AniTunesSearchResult, String>>()

        fun matchingAlbums(): List<Long> {
            if (cleanAlbum != null) {
                val albumMatches =
                    allResults
                        .filter { (r, _) ->
                            matchesArtist(r, cleanArtist) && (explicit == null || matchesExplicit(r, explicit, true))
                        }.filter { (r, _) ->
                            !isVariantTitle || matchesTitle(r, cleanTitle, title)
                        }.filter { (r, _) ->
                            val collectionName = r.collectionName
                            collectionName != null &&
                                (
                                    stripReleaseSuffixes(normalizeAlbum(collectionName)) != cleanTitle ||
                                        stripReleaseSuffixes(cleanAlbum) == cleanTitle
                                ) &&
                                albumNamesMatch(collectionName, cleanAlbum)
                        }
                if (albumMatches.isNotEmpty()) {
                    val exactAlbumMatches =
                        albumMatches.filter {
                            it.first.collectionName
                                ?.let(::normalizeAlbum)
                                ?.let(::stripArtworkEditionSuffix) == cleanAlbum
                        }
                    val candidates = exactAlbumMatches.ifEmpty { albumMatches }
                    Timber.d("Resolved animated artwork via album match (${candidates.size} candidates)")
                    return candidates.mapNotNull { it.first.collectionId }.distinct().take(MAX_COLLECTION_CANDIDATES)
                }
            }

            return emptyList()
        }

        if (cleanAlbum != null) {
            val albumQuery = "$artist $cleanAlbum"
            Timber.d("Searching iTunes by album")
            fetchSearchResults(albumQuery, seen).forEach { r ->
                allResults.add(r to "album")
            }
        }

        matchingAlbums().takeIf { it.isNotEmpty() }?.let { return it }

        val titleQuery = "$artist $cleanTitle"
        Timber.d("Searching iTunes for animated artwork")
        fetchSearchResults(titleQuery, seen).forEach { r ->
            allResults.add(r to "title")
        }

        val hasGoodMatch =
            allResults.any { (r, _) ->
                matchesArtist(r, cleanArtist) && matchesTitle(r, cleanTitle, title) &&
                    (cleanAlbum == null || r.collectionName?.let { albumNamesMatch(it, cleanAlbum) } == true) &&
                    (explicit == null || matchesExplicit(r, explicit, cleanAlbum != null))
            }
        if (!hasGoodMatch || allResults.size < 5) {
            val artistId = resolveArtistId(cleanArtist)
            if (artistId != null) {
                Timber.d("Looking up additional artist results")
                fetchArtistResults(artistId, seen).forEach { r ->
                    if (matchesArtist(r, cleanArtist)) {
                        allResults.add(r to "artist_lookup")
                    }
                }
            }
        }

        if (allResults.isEmpty()) {
            Timber.d("No iTunes animated artwork results")
            return emptyList()
        }

        val artistMatches =
            allResults.filter { (r, _) ->
                matchesArtist(r, cleanArtist) && (explicit == null || matchesExplicit(r, explicit, cleanAlbum != null))
            }
        Timber.d("Total results: ${allResults.size}, artist matches: ${artistMatches.size}")

        matchingAlbums().takeIf { it.isNotEmpty() }?.let { return it }

        val titleMatches =
            artistMatches.filter { (r, _) ->
                matchesTitle(r, cleanTitle, title)
            }
        val selfTitledTitle =
            if (isVariantTitle) {
                normalizeTitleText(title)
            } else {
                cleanTitle
            }
        val selfTitledMatches = titleMatches.filter { (r, _) -> isSelfTitledRelease(r, selfTitledTitle) }
        if (selfTitledMatches.isNotEmpty() && cleanAlbum == null) {
            Timber.d("Resolved animated artwork via title match (${selfTitledMatches.size} candidates)")
            return selfTitledMatches.mapNotNull { it.first.collectionId }.distinct().take(MAX_COLLECTION_CANDIDATES)
        }

        Timber.d("No animated artwork match (${artistMatches.size} candidate matches)")
        return emptyList()
    }

    private suspend fun fetchSearchResults(
        query: String,
        seen: MutableSet<Long>,
    ): List<AniTunesSearchResult> {
        try {
            val response =
                withTimeout(8_000.milliseconds) {
                    http.get(
                        "https://itunes.apple.com/search",
                        query = listOf("term" to query, "entity" to "song", "limit" to "50", "country" to country()),
                        maxBytes = MAX_JSON_RESPONSE_BYTES,
                    )
                }
            val body = response.body
            if (!response.isSuccess || body.isNullOrBlank()) {
                Timber.w("iTunes search skipped: status=${response.code}, emptyBody=${body.isNullOrBlank()}")
                return emptyList()
            }
            val parsed = json.decodeFromString<AniTunesSearchResponse>(body)
            return parsed.results.filter { it.kind == "song" && it.trackId !in seen }.also {
                it.forEach { r -> seen.add(r.trackId) }
            }
        } catch (_: TimeoutCancellationException) {
            Timber.w("iTunes search timed out")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            Timber.w("iTunes search failed (${e::class.simpleName})")
        }
        return emptyList()
    }

    private suspend fun fetchArtistResults(
        artistId: Long,
        seen: MutableSet<Long>,
    ): List<AniTunesSearchResult> {
        try {
            val response =
                withTimeout(10_000.milliseconds) {
                    http.get(
                        "https://itunes.apple.com/lookup",
                        query = listOf("id" to artistId.toString(), "entity" to "song", "limit" to "200", "country" to country()),
                        maxBytes = MAX_JSON_RESPONSE_BYTES,
                    )
                }
            val body = response.body
            if (!response.isSuccess || body.isNullOrBlank()) {
                Timber.w("Artist lookup skipped: status=${response.code}, emptyBody=${body.isNullOrBlank()}")
                return emptyList()
            }
            val parsed = json.decodeFromString<AniTunesSearchResponse>(body)
            return parsed.results.filter { it.kind == "song" && it.trackId !in seen }.also {
                it.forEach { r -> seen.add(r.trackId) }
            }
        } catch (_: TimeoutCancellationException) {
            Timber.w("Artist lookup timed out")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            Timber.w("Artist lookup failed (${e::class.simpleName})")
        }
        return emptyList()
    }

    private suspend fun resolveArtistId(
        artistName: String,
        preserveFullName: Boolean = false,
        country: String = country(),
    ): Long? {
        try {
            val response =
                withTimeout(8_000.milliseconds) {
                    http.get(
                        "https://itunes.apple.com/search",
                        query = listOf(
                            "term" to artistName,
                            "entity" to "musicArtist",
                            "attribute" to "artistTerm",
                            "limit" to "200",
                            "country" to country,
                        ),
                        maxBytes = MAX_JSON_RESPONSE_BYTES,
                    )
                }
            val body = response.body
            if (!response.isSuccess || body.isNullOrBlank()) {
                Timber.w("Artist ID lookup skipped: status=${response.code}, emptyBody=${body.isNullOrBlank()}")
                return null
            }
            val parsed = json.decodeFromString<AniTunesArtistSearchResponse>(body)
            val targetName = if (preserveFullName) normalizeArtistProfileName(artistName) else artistName
            val matches =
                parsed.results
                    .filter { result ->
                        val resultName =
                            if (preserveFullName) normalizeArtistProfileName(result.artistName) else normalizeArtist(result.artistName)
                        resultName == targetName && result.artistId > 0L
                    }.distinctBy { it.artistId }
            if (matches.size > 1) {
                Timber.w("Artist ID lookup is ambiguous (${matches.size} exact matches)")
                return null
            }
            return matches.firstOrNull()?.artistId
        } catch (_: TimeoutCancellationException) {
            Timber.w("Artist ID lookup timed out")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            Timber.w("Artist ID lookup failed (${e::class.simpleName})")
        }
        return null
    }

    private suspend fun getDevToken(country: String): String? {
        val storefront = country.lowercase().takeIf(String::isNotBlank) ?: return null
        val now = System.currentTimeMillis() / 1000
        tokenMutex.withLock {
            tokenCache?.let { if (it.expiresAt - now > 300) return it.token }
        }
        try {
            Timber.d("Fetching Apple Music browse page for dev token...")
            val browseHtml =
                withTimeout(15_000.milliseconds) {
                    val response =
                        http.get(
                            "https://music.apple.com/$storefront/browse",
                            headers = mapOf("User-Agent" to UA, "Accept" to "text/html"),
                            maxBytes = MAX_HTML_RESPONSE_BYTES,
                        )
                    response.body.takeIf { response.isSuccess }
                } ?: return null
            val bundlePath = Regex("""/assets/index[^"'\s]*\.js""").find(browseHtml)?.value
            if (bundlePath == null) {
                Timber.w("Cannot find JS bundle path in browse HTML")
                return null
            }
            val js =
                withTimeout(15_000.milliseconds) {
                    val response =
                        http.get(
                            "https://music.apple.com$bundlePath",
                            headers = mapOf("User-Agent" to UA),
                            maxBytes = MAX_SCRIPT_RESPONSE_BYTES,
                        )
                    response.body.takeIf { response.isSuccess }
                } ?: return null
            val token = extractDevToken(js, now)
            if (token == null) {
                Timber.w("Cannot find a valid Apple Music dev token in JS bundle")
                return null
            }
            tokenMutex.withLock { tokenCache = TokenCache(token.first, token.second) }
            return token.first
        } catch (_: TimeoutCancellationException) {
            Timber.w("Dev token fetch timed out")
            return null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w("Failed to get dev token (${e::class.simpleName})")
            return null
        }
    }

    /** Metrolist's JWT scan: the AMPWebPlay token with the latest expiry, as (token, exp seconds). */
    internal fun extractDevToken(js: String, nowSeconds: Long): Pair<String, Long>? {
        val jwtRegex = Regex("""eyJ[A-Za-z0-9_-]{20,}\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+""")
        return jwtRegex
            .findAll(js)
            .mapNotNull { match ->
                val payloadSegment = match.value.split('.')[1]
                val payloadText = decodeBase64Url(payloadSegment) ?: return@mapNotNull null
                val payload = runCatching { json.decodeFromString<TokenPayload>(payloadText) }.getOrNull() ?: return@mapNotNull null
                val expiry = payload.exp?.takeIf { it > nowSeconds + 300 } ?: return@mapNotNull null
                if (payload.iss == "AMPWebPlay") match.value to expiry else null
            }.maxByOrNull { it.second }
    }

    private fun decodeBase64Url(input: String): String? =
        runCatching {
            Base64.UrlSafe
                .withPadding(Base64.PaddingOption.ABSENT_OPTIONAL)
                .decode(input)
                .decodeToString()
        }.getOrNull()

    private suspend fun fetchMotionVideo(
        collectionId: Long,
        token: String,
        country: String,
    ): MotionVideos? {
        try {
            val query = buildList {
                add("art[url]" to "f")
                add("extend" to "editorialArtwork,editorialVideo,extendedAssetUrls,offers,seoDescription,seoTitle")
                add("fields[artists]" to "name,url")
                add("fields[curators]" to "name")
                add("fields[record-labels]" to "name,url")
                add("format[resources]" to "map")
                add("include" to "record-labels,artists")
                add("include[music-videos]" to "artists")
                add("include[playlists]" to "curator")
                add("include[songs]" to "artists,composers,albums")
                language().lowercase().takeIf(String::isNotBlank)?.let { add("l" to it) }
                add("meta[albums:tracks]" to "popularity")
                add("platform" to "web")
                add("views" to "appears-on,audio-extras,more-by-artist,other-versions,related-videos,video-extras,you-might-also-like")
            }
            val response =
                withTimeout(15_000.milliseconds) {
                    http.get(
                        "https://amp-api.music.apple.com/v1/catalog/${country.lowercase()}/albums/$collectionId",
                        query = query,
                        headers = mapOf("Authorization" to "Bearer $token", "Origin" to "https://music.apple.com", "Accept" to "application/json"),
                        maxBytes = MAX_JSON_RESPONSE_BYTES,
                    )
                }
            if (response.code == 401) {
                tokenMutex.withLock { tokenCache = null }
                Timber.w("AMP API 401 - token rejected")
            }
            if (!response.isSuccess) {
                Timber.w("AMP API returned ${response.code} (body omitted)")
                return null
            }
            val body = response.body ?: return null
            return parseMotionVideos(json.parseToJsonElement(body), collectionId)
        } catch (_: TimeoutCancellationException) {
            Timber.w("AMP API request timed out")
            return null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w("AMP API error (${e::class.simpleName})")
            return null
        }
    }

    private suspend fun resolveTallVariant(masterUrl: String?, maxDimension: Int): Result<String?> {
        masterUrl ?: return Result.success(null)
        return try {
            Result.success(resolveBestVariant(masterUrl, maxDimension)?.takeIf { isTrustedAnimatedArtworkUrl(it) })
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Result.failure(e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            Result.failure(e)
        }
    }

    private suspend fun resolveBestVariant(
        masterUrl: String,
        maxDimension: Int,
    ): String? {
        if (!isTrustedAnimatedArtworkUrl(masterUrl)) {
            Timber.w("Refusing to resolve untrusted animated artwork master URL")
            return null
        }
        val masterPath = java.net.URI(masterUrl).rawPath.orEmpty()
        if (masterPath.endsWith(".mp4")) return masterUrl
        if (!masterPath.endsWith(".m3u8")) return null
        try {
            val playlist =
                withTimeout(10_000.milliseconds) {
                    val response = http.get(masterUrl, maxBytes = MAX_PLAYLIST_RESPONSE_BYTES)
                    if (!response.isSuccess) throw IllegalStateException("HLS HTTP ${response.code}")
                    response.body
                } ?: throw IllegalStateException("HLS body unavailable")
            return selectBestHlsVariant(masterUrl, playlist, maxDimension)
        } catch (e: TimeoutCancellationException) {
            Timber.w("M3U8 request timed out")
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w("M3U8 parse error (${e::class.simpleName})")
            throw e
        }
    }

    companion object {
        private const val UA = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36"
        private const val MAX_COLLECTION_CANDIDATES = 8
        private const val MAX_JSON_RESPONSE_BYTES = 4 * 1024 * 1024
        private const val MAX_HTML_RESPONSE_BYTES = 4 * 1024 * 1024
        private const val MAX_SCRIPT_RESPONSE_BYTES = 16 * 1024 * 1024
        private const val MAX_PLAYLIST_RESPONSE_BYTES = 1024 * 1024
        private const val MAX_METADATA_CHARS = 4_096

        /** Metrolist's AMP `editorialVideo` parse (square / tall entries and preview frames). */
        internal fun parseMotionVideos(parsed: kotlinx.serialization.json.JsonElement, collectionId: Long): MotionVideos? {
            val attributes =
                parsed.jsonObject["resources"]
                    ?.jsonObject
                    ?.get("albums")
                    ?.jsonObject
                    ?.get(collectionId.toString())
                    ?.jsonObject
                    ?.get("attributes")
                    ?.jsonObject
                    ?: parsed.jsonObject["data"]
                        ?.jsonArray
                        ?.firstOrNull()
                        ?.jsonObject
                        ?.get("attributes")
                        ?.jsonObject
            val ev = attributes?.get("editorialVideo")?.jsonObject
            if (ev == null) {
                Timber.d("No editorialVideo in AMP response")
                return null
            }
            fun videoEntry(key: String): JsonObject? =
                (ev[key] as? JsonObject)?.takeIf {
                    (it["video"] as? JsonPrimitive)?.content?.isNotBlank() == true
                }

            fun videoUrl(entry: JsonObject?): String? = (entry?.get("video") as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }

            fun previewUrl(
                entry: JsonObject?,
                targetWidth: Int,
                targetHeight: Int,
            ): String? {
                val preview = entry?.get("previewFrame") as? JsonObject ?: return null
                val template = (preview["url"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() } ?: return null
                val sourceWidth = (preview["width"] as? JsonPrimitive)?.content?.toIntOrNull()?.takeIf { it > 0 }
                val sourceHeight = (preview["height"] as? JsonPrimitive)?.content?.toIntOrNull()?.takeIf { it > 0 }
                val scale =
                    if (sourceWidth != null && sourceHeight != null) {
                        minOf(sourceWidth.toDouble() / targetWidth, sourceHeight.toDouble() / targetHeight).coerceAtMost(1.0)
                    } else {
                        1.0
                    }
                val resolvedWidth = (targetWidth * scale).toInt().coerceAtLeast(1)
                val resolvedHeight = (targetHeight * scale).toInt().coerceAtLeast(1)
                val resolved =
                    template
                        .replace("{w}", resolvedWidth.toString())
                        .replace("{h}", resolvedHeight.toString())
                        .replace("{c}", "bb")
                        .replace("{f}", "jpg")
                return resolved.takeIf(::isTrustedAnimatedArtworkUrl)
            }

            val tallEntry = listOf("motionTallVideo3x4", "motionDetailTall").firstNotNullOfOrNull(::videoEntry)
            val directSquareEntry = listOf("motionSquareVideo1x1", "motionDetailSquare").firstNotNullOfOrNull(::videoEntry)
            val squareEntry =
                directSquareEntry
                    ?: tallEntry
                    ?: ev.keys.firstNotNullOfOrNull(::videoEntry)
            val square = videoUrl(squareEntry)
            val tall = videoUrl(tallEntry)
            if (square != null) {
                val squareIsTallFallback = directSquareEntry == null && tallEntry != null && squareEntry === tallEntry
                val squarePreview = if (squareIsTallFallback) null else previewUrl(squareEntry, 768, 768)
                val tallPreview = previewUrl(tallEntry, 768, 1024)
                Timber.d("Found motion video (tall variant: ${tall != null})")
                return MotionVideos(square, tall, squarePreview, tallPreview, squareIsTallFallback)
            }
            Timber.d("No video URLs in editorialVideo")
            return null
        }

        /** Metrolist's master-playlist scan: biggest variant within [maxDimension], else the smallest one. */
        internal fun selectBestHlsVariant(masterUrl: String, playlist: String, maxDimension: Int): String? {
            var currentInfo: String? = null
            var bestVariant: String? = null
            var bestPixels = 0L
            var bestBandwidth = 0L
            var fallbackVariant: String? = null
            var fallbackPixels = Long.MAX_VALUE
            for (line in playlist.lines()) {
                val trimmed = line.trim()
                if (trimmed.startsWith("#EXT-X-STREAM-INF:")) {
                    currentInfo = trimmed
                } else if (!trimmed.startsWith("#") && trimmed.isNotBlank() && currentInfo != null) {
                    val variantUrl = resolveAnimatedArtworkPlaylistUrl(masterUrl, trimmed)
                    if (variantUrl == null || !isTrustedAnimatedArtworkUrl(variantUrl) || !variantUrl.contains(".m3u8")) {
                        currentInfo = null
                        continue
                    }
                    val resMatch = Regex("""RESOLUTION=(\d+)x(\d+)""").find(currentInfo)
                    if (resMatch != null) {
                        val width = resMatch.groupValues[1].toInt()
                        val height = resMatch.groupValues[2].toInt()
                        val pixels = width * height.toLong()
                        if (pixels < fallbackPixels) {
                            fallbackPixels = pixels
                            fallbackVariant = variantUrl
                        }
                        val bandwidth =
                            Regex("""(?:#EXT-X-STREAM-INF:|,)BANDWIDTH=(\d+)""")
                                .find(currentInfo)
                                ?.groupValues
                                ?.get(1)
                                ?.toLongOrNull()
                                ?: 0L
                        if (
                            minOf(width, height) <= maxDimension &&
                            (pixels > bestPixels || (pixels == bestPixels && bandwidth > bestBandwidth))
                        ) {
                            bestVariant = variantUrl
                            bestPixels = pixels
                            bestBandwidth = bandwidth
                        }
                    }
                    currentInfo = null
                }
            }
            return bestVariant ?: fallbackVariant
        }
    }
}
