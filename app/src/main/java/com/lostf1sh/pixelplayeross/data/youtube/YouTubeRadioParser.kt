/*
 * Ported from Metrolist (GPL-3.0): https://github.com/MetrolistGroup/Metrolist
 * Original files: shared/.../api/YouTubeRadioParser.kt, YouTubeItemParser.kt (extractMetadata),
 * YouTubeMetadataParsing.kt, YouTubeExplicitBadge.kt, ContinuationPager.kt (findContinuationToken),
 * Copyright (C) Metrolist contributors.
 * Adapted: SongItem became RadioTrack; the podcast-only parts of the metadata reader were dropped.
 */
package com.lostf1sh.pixelplayeross.data.youtube

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Reads the answer of InnerTube `/next` (the "up next" queue of a radio) into a [RadioQueuePage]. */
internal object YouTubeRadioParser {
    fun parseRadioQueueResponse(response: JsonObject): RadioQueuePage {
        val tabs =
            response["contents"]
                ?.jsonObject
                ?.get("singleColumnMusicWatchNextResultsRenderer")
                ?.jsonObject
                ?.get("tabbedRenderer")
                ?.jsonObject
                ?.get("watchNextTabbedResultsRenderer")
                ?.jsonObject
                ?.get("tabs")
                ?.jsonArray

        val queueRenderer =
            tabs
                ?.getOrNull(0)
                ?.jsonObject
                ?.get("tabRenderer")
                ?.jsonObject
                ?.get("content")
                ?.jsonObject
                ?.get("musicQueueRenderer")
                ?.jsonObject

        val panelRenderer =
            queueRenderer
                ?.get("content")
                ?.jsonObject
                ?.get("playlistPanelRenderer")
                ?.jsonObject

        val queuePanel =
            panelRenderer
                ?: response["continuationContents"]
                    ?.jsonObject
                    ?.get("playlistPanelContinuation")
                    ?.jsonObject
        val queueContents = queuePanel?.get("contents")?.jsonArray

        val songs =
            queueContents
                ?.mapNotNull { item -> runCatching { parsePlaylistPanelItem(item.jsonObject) }.getOrNull() }
                .orEmpty()
        val continuations = queuePanel?.get("continuations")
        val continuation =
            continuations
                ?.jsonArray
                ?.firstNotNullOfOrNull {
                    it.jsonObject["nextRadioContinuationData"]
                        ?.jsonObject
                        ?.get("continuation")
                        ?.jsonPrimitive
                        ?.contentOrNull
                        ?.takeIf(String::isNotBlank)
                }
                ?: continuations.findContinuationToken()
                ?: queueContents.findContinuationToken()
        val chips =
            queueRenderer
                ?.get("subHeaderChipCloud")
                ?.jsonObject
                ?.get("chipCloudRenderer")
                ?.jsonObject
                ?.get("chips")
                ?.jsonArray
                ?.mapNotNull(::parseRadioQueueChip)
                .orEmpty()
        return RadioQueuePage(songs = songs, chips = chips, continuation = continuation)
    }

    private fun parseRadioQueueChip(element: JsonElement): RadioQueueChip? {
        val renderer = element.jsonObject["chipCloudChipRenderer"]?.jsonObject ?: return null
        val title =
            renderer["text"]
                ?.jsonObject
                ?.get("runs")
                ?.jsonArray
                ?.firstOrNull()
                ?.jsonObject
                ?.get("text")
                ?.jsonPrimitive
                ?.contentOrNull ?: return null
        val watchEndpoint =
            renderer["navigationEndpoint"]
                ?.jsonObject
                ?.get("queueUpdateCommand")
                ?.jsonObject
                ?.get("fetchContentsCommand")
                ?.jsonObject
                ?.get("watchEndpoint")
                ?.jsonObject ?: return null
        val playlistId = watchEndpoint["playlistId"]?.jsonPrimitive?.contentOrNull ?: return null
        val params = watchEndpoint["params"]?.jsonPrimitive?.contentOrNull
        val id = renderer["uniqueId"]?.jsonPrimitive?.contentOrNull ?: "$playlistId:${params.orEmpty()}"
        return RadioQueueChip(
            id = id,
            title = title,
            playlistId = playlistId,
            params = params,
            isSelected = renderer["isSelected"]?.jsonPrimitive?.booleanOrNull == true,
        )
    }

    fun parsePlaylistPanelItem(item: JsonObject): RadioTrack? {
        val renderer =
            item["playlistPanelVideoRenderer"]?.jsonObject
                ?: item["playlistPanelVideoWrapperRenderer"]
                    ?.jsonObject
                    ?.get("primaryRenderer")
                    ?.jsonObject
                    ?.get("playlistPanelVideoRenderer")
                    ?.jsonObject
                ?: return null
        val videoId = renderer["videoId"]?.jsonPrimitive?.contentOrNull ?: return null
        val title =
            renderer["title"]
                ?.jsonObject
                ?.get("runs")
                ?.jsonArray
                ?.getOrNull(0)
                ?.jsonObject
                ?.get("text")
                ?.jsonPrimitive
                ?.contentOrNull ?: return null
        val thumbnail =
            renderer["thumbnail"]
                ?.jsonObject
                ?.get("thumbnails")
                ?.jsonArray
                ?.lastOrNull()
                ?.jsonObject
                ?.get("url")
                ?.jsonPrimitive
                ?.contentOrNull
        val longBylineRuns =
            renderer["longBylineText"]
                ?.jsonObject
                ?.get("runs")
                ?.jsonArray
        val metadata = extractMetadata(longBylineRuns)
        val artists = metadata.artists.toMutableList()
        var album = metadata.album
        if (artists.isEmpty()) {
            val shortMetadata =
                renderer["shortBylineText"]
                    ?.jsonObject
                    ?.get("runs")
                    ?.jsonArray
                    ?.let { extractMetadata(it) }
            if (shortMetadata != null) {
                artists.addAll(shortMetadata.artists)
                if (album == null) album = shortMetadata.album
            }
        }
        val durationText =
            renderer["lengthText"]
                ?.jsonObject
                ?.get("runs")
                ?.jsonArray
                ?.getOrNull(0)
                ?.jsonObject
                ?.get("text")
                ?.jsonPrimitive
                ?.contentOrNull
        return RadioTrack(
            id = videoId,
            title = title,
            thumbnail = thumbnail,
            artists = artists,
            album = album?.name,
            durationSec = parseDurationSeconds(durationText),
            isExplicit = renderer.hasExplicitBadge(),
            musicVideoType = renderer.musicVideoType() ?: item.musicVideoType(),
        )
    }

    // ---- Metadata runs (YouTubeItemParser.extractMetadata) ----

    private val yearRegex = Regex("\\d{4}")
    private val localizedCountRegex = Regex("""^\p{N}+[.,]\p{N}+\s+.+""")

    internal data class AlbumTiny(val id: String?, val name: String)

    private class MetadataCollector {
        val artists = mutableListOf<RadioArtist>()
        val ambiguousLinks = mutableListOf<Pair<String, String>>()
        val unlinked = mutableListOf<String>()
        var album: AlbumTiny? = null
        var duration: Long? = null
        var playCountText: String? = null
        var type: String? = null

        fun classify(text: String, endpoint: JsonObject?) {
            if (text.isBlank()) return
            val browseId = endpoint.browseId()
            if (browseId != null && (endpoint.browsePageType().isAlbumPageType() || browseId.isAlbumBrowseId())) {
                album = AlbumTiny(browseId, text)
                return
            }
            if (browseId != null && (endpoint.browsePageType().isArtistPageType() || browseId.startsWith("UC"))) {
                artists += RadioArtist(browseId, text)
                return
            }
            if (browseId != null) {
                ambiguousLinks += browseId to text
                return
            }
            val lower = text.lowercase()
            when {
                lower in setOf("song", "video", "album", "single", "ep", "playlist") -> type = text

                lower.contains("views") ||
                    lower.contains("plays") ||
                    lower.contains("listeners") ||
                    lower.contains("audience") -> playCountText = text

                parseDurationSeconds(text) != null -> duration = parseDurationSeconds(text)

                text.firstOrNull()?.isDigit() == true &&
                    (
                        artists.isNotEmpty() || ambiguousLinks.isNotEmpty() || unlinked.isNotEmpty() ||
                            localizedCountRegex.matches(text)
                    ) -> playCountText = text

                else -> unlinked += text
            }
        }
    }

    internal data class Metadata(
        val artists: List<RadioArtist>,
        val album: AlbumTiny?,
        val duration: Long?,
        val playCountText: String? = null,
        val type: String? = null,
    )

    internal fun extractMetadata(runs: JsonArray?): Metadata {
        val collector = MetadataCollector()
        runs?.forEach { element ->
            val run = element.jsonObject
            val text = run.string("text")?.trim().orEmpty()
            if (text.isBlank() || text in setOf("•", "&", ",")) return@forEach
            val endpoint = run["navigationEndpoint"]?.jsonObject
            if (endpoint?.browseId() == null && " • " in text) {
                text.split(" • ").forEach { collector.classify(it.trim(), null) }
            } else {
                collector.classify(text, endpoint)
            }
        }
        val artists = collector.artists
        val ambiguousLinks = collector.ambiguousLinks
        val unlinked = collector.unlinked
        var album = collector.album
        val names = unlinked.filterNot { it.matches(yearRegex) }

        if (artists.isEmpty()) {
            if (ambiguousLinks.isNotEmpty() && names.isEmpty()) {
                val candidate =
                    ambiguousLinks.firstOrNull { (id, _) -> id.startsWith("UC") || id.startsWith("FEmusic_library_privately_owned_artist") }
                        ?: ambiguousLinks[0]
                val artistId = candidate.first.takeUnless { it.isAlbumBrowseId() }
                artists += RadioArtist(artistId, candidate.second)
            } else if (names.isNotEmpty()) {
                artists += RadioArtist(null, names[0])
            }
        }

        if (album == null) {
            val usedAmbiguousForArtist = artists.any { it.name == ambiguousLinks.firstOrNull()?.second }
            val albumCandidate =
                if (usedAmbiguousForArtist) ambiguousLinks.getOrNull(1) else ambiguousLinks.firstOrNull()
            if (albumCandidate != null) {
                album = AlbumTiny(albumCandidate.first, albumCandidate.second)
            } else {
                // Digit-prefixed unlinked album candidates are often localized play counts, unlike linked artists such as 2Pac.
                names
                    .filterNot { name -> name.firstOrNull()?.isDigit() == true || artists.any { it.name == name } }
                    .firstOrNull()
                    ?.let { album = AlbumTiny(null, it) }
            }
        }
        return Metadata(artists, album, collector.duration, collector.playCountText, collector.type)
    }

    private fun JsonObject?.browseId(): String? =
        this?.get("browseEndpoint")?.jsonObject?.string("browseId")

    private fun JsonObject?.browsePageType(): String? =
        this?.get("browseEndpoint")
            ?.jsonObject
            ?.get("browseEndpointContextSupportedConfigs")
            ?.jsonObject
            ?.get("browseEndpointContextMusicConfig")
            ?.jsonObject
            ?.string("pageType")

    private fun JsonObject?.string(key: String): String? = (this?.get(key) as? JsonPrimitive)?.contentOrNull

    private fun String?.isAlbumPageType(): Boolean = this?.contains("ALBUM") == true

    private fun String?.isArtistPageType(): Boolean = this?.contains("ARTIST") == true || this?.contains("USER_CHANNEL") == true

    private fun String.isAlbumBrowseId(): Boolean =
        startsWith("MPREb") || contains("release_detail") || startsWith("FEmusic_release_detail")

    // ---- YouTubeMetadataParsing.parseDurationSeconds ----

    internal fun parseDurationSeconds(text: String?): Long? {
        // Some locales (e.g. Indonesian) format durations as 3.42 instead of 3:42.
        val parts = text?.trim()?.split(':', '.') ?: return null
        if (parts.size !in 2..3 || parts.drop(1).any { it.length != 2 }) return null
        val values = parts.map { it.toLongOrNull() ?: return null }
        if (values.any { it < 0L } || values.drop(1).any { it > 59L }) return null
        return values.fold(0L) { total, value -> total * 60L + value }
    }

    // ---- YouTubeExplicitBadge ----

    private fun JsonObject.hasExplicitBadge(): Boolean =
        hasExplicitBadgeArray(this["badges"] as? JsonArray) ||
            hasExplicitBadgeArray(this["subtitleBadges"] as? JsonArray)

    private fun JsonObject.musicVideoType(): String? = findStringValue("musicVideoType")

    private fun JsonElement.findStringValue(key: String): String? =
        when (this) {
            is JsonObject -> (this[key] as? JsonPrimitive)?.content ?: values.firstNotNullOfOrNull { it.findStringValue(key) }
            is JsonArray -> firstNotNullOfOrNull { it.findStringValue(key) }
            else -> null
        }

    private fun hasExplicitBadgeArray(array: JsonArray?): Boolean =
        array?.any { badge ->
            badge.jsonObject["musicInlineBadgeRenderer"]
                ?.jsonObject
                ?.get("icon")
                ?.jsonObject
                ?.get("iconType")
                ?.jsonPrimitive
                ?.content == "MUSIC_EXPLICIT_BADGE"
        } == true

    // ---- ContinuationPager.findContinuationToken ----

    private fun JsonElement?.findContinuationToken(): String? {
        val tokens = mutableSetOf<String>()
        collectContinuationTokens(tokens, limit = 2)
        return tokens.singleOrNull()
    }

    private fun JsonElement?.collectContinuationTokens(tokens: MutableSet<String>, limit: Int) {
        if (tokens.size >= limit) return
        when (this) {
            null, is JsonNull, is JsonPrimitive -> return
            is JsonArray -> forEach { if (tokens.size >= limit) return else it.collectContinuationTokens(tokens, limit) }
            is JsonObject -> {
                (this["nextContinuationData"] as? JsonObject)?.string("continuation")
                    ?.takeIf(String::isNotBlank)?.let(tokens::add)
                ((this["continuationCommand"] as? JsonObject)?.string("token"))
                    ?.takeIf(String::isNotBlank)?.let(tokens::add)
                values.forEach { if (tokens.size >= limit) return else it.collectContinuationTokens(tokens, limit) }
            }
        }
    }
}
