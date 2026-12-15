/*
 * Copyright (C) Metrolist Project and contributors
 * Ported from Metrolist (GPL-3.0): shared/src/commonMain/kotlin/com/metrolist/shared/api/YouTubeAiLabel.kt
 * and YouTubeExplicitBadge.kt (badge detection). Adapted to compile without Metrolist's ktor client and
 * YouTubeResponseParser helpers; the request fields mask and the badge rules are unchanged.
 */
package com.lostf1sh.pixelplayeross.data.youtube.filter

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** What YouTube Music says about one video id. `null` fields mean "unknown" (request failed or wrong id). */
data class YouTubeContentFlags(
    val explicit: Boolean,
    val aiGenerated: Boolean
)

internal object YouTubeContentFlagsParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /**
     * `/youtubei/v1/next` fields mask. Metrolist's AI label mask asks only for the disclosure link;
     * we keep the whole `subtitleBadges` array (a few hundred bytes) because the same array also
     * carries the `MUSIC_EXPLICIT_BADGE`, which saves a second request per song.
     */
    const val FIELDS =
        "currentVideoEndpoint/watchEndpoint/videoId,playerOverlays/playerOverlayRenderer/subtitleBadges"

    private const val AI_DISCLOSURE_URL = "//support.google.com/youtube/answer/15447836"

    fun parse(body: String, videoId: String): YouTubeContentFlags? {
        val root = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return null
        return parse(root, videoId)
    }

    fun parse(root: JsonObject, videoId: String): YouTubeContentFlags? {
        val currentId = root.obj("currentVideoEndpoint")?.obj("watchEndpoint")?.text("videoId")
        if (currentId != videoId) return null
        val overlay = root.obj("playerOverlays")?.obj("playerOverlayRenderer") ?: return null
        val badges = overlay["subtitleBadges"] as? JsonArray
        return YouTubeContentFlags(
            explicit = badges?.any(::isExplicitBadge) == true,
            aiGenerated = badges?.any(::isAiBadge) == true
        )
    }

    private fun isExplicitBadge(badge: JsonElement): Boolean =
        ((badge as? JsonObject)?.obj("musicInlineBadgeRenderer")?.obj("icon")?.text("iconType")) == "MUSIC_EXPLICIT_BADGE"

    /** Metrolist's `aiMusicLabel`: a badge whose tap target is the AI disclosure support page. */
    private fun isAiBadge(badge: JsonElement): Boolean {
        val renderer = (badge as? JsonObject)?.obj("musicInlineBadgeRenderer") ?: return false
        return renderer["onTap"].findAllObjects("urlEndpoint").any { endpoint ->
            endpoint.text("url")?.substringBefore('?')?.removePrefix("https:") == AI_DISCLOSURE_URL
        }
    }

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
    private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.content

    private fun JsonElement?.findAllObjects(key: String): List<JsonObject> {
        val out = mutableListOf<JsonObject>()
        fun walk(e: JsonElement?) {
            when (e) {
                is JsonObject -> e.forEach { (k, v) ->
                    if (k == key && v is JsonObject) out += v
                    walk(v)
                }
                is JsonArray -> e.forEach(::walk)
                else -> Unit
            }
        }
        walk(this)
        return out
    }
}
