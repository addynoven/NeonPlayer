/*
 * Copyright (C) Metrolist Project and contributors
 * Ported from Metrolist (GPL-3.0): shared/src/commonMain/kotlin/com/metrolist/shared/settings/AiSlopBlocklist.kt
 * The list format, URL, size limits and matching rules are Metrolist's. The list itself is the community
 * "AISList" (https://github.com/Override92/AiSList, CC BY-NC 4.0) and is downloaded at run time, never bundled.
 */
package com.lostf1sh.pixelplayeross.data.youtube.filter

/** Community list of YouTube channels that publish AI-generated music. Entries are channel ids or `@handles`. */
object AiSlopBlocklist {
    const val SOURCE_URL = "https://raw.githubusercontent.com/Override92/AiSList/main/AiSList/aislist_blocklist.txt"

    // The upstream list passed 1 MB in November 2026. The limit leaves room for growth and still bounds memory.
    const val MAX_RESPONSE_CHARACTERS = 8 * 1024 * 1024
    const val REFRESH_INTERVAL_MS = 24L * 60L * 60L * 1_000L

    private val channelIdPattern = Regex("UC[A-Za-z0-9_-]{20,24}")

    fun checkDeclaredSize(declaredSize: Long?) {
        check(declaredSize == null || declaredSize <= MAX_RESPONSE_CHARACTERS) {
            "AI blocklist declared size $declaredSize exceeds $MAX_RESPONSE_CHARACTERS"
        }
    }

    fun parseDownloaded(body: String): Set<String> {
        check(body.length <= MAX_RESPONSE_CHARACTERS) {
            "AI blocklist size ${body.length} exceeds $MAX_RESPONSE_CHARACTERS"
        }
        return parse(body).also { check(it.isNotEmpty()) { "AI blocklist contains no entries" } }
    }

    fun parse(text: String): Set<String> =
        text
            .lineSequence()
            .map(String::trim)
            .filter { it.startsWith("@") || it.matches(channelIdPattern) }
            .map(String::lowercase)
            .toSet()

    /** Metrolist's `matches(channelId, name)`: the name is compared as an `@handle`. */
    fun matches(entries: Set<String>, channelId: String?, name: String?): Boolean =
        entries.isNotEmpty() &&
            (channelId?.lowercase() in entries || name?.trim()?.lowercase()?.let { "@$it" } in entries)
}
