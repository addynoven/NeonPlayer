/*
 * Copyright (C) Metrolist Project and contributors
 * Ported from Metrolist (GPL-3.0): shared/src/commonMain/kotlin/com/metrolist/shared/api/artwork/AnimatedArtworkService.kt
 * Title, artist and album matching, iTunes result models and the Apple Music artwork URL trust rules are copied
 * unchanged; only visibility (private to internal) and the ktor URL helpers (java.net.URI) differ, so they can be
 * unit-tested and shared by [AppleAnimatedCoverClient].
 */
package com.lostf1sh.pixelplayeross.data.canvas

import kotlinx.serialization.Serializable
import java.net.URI

internal fun artworkAlbumSuffix(
    album: String,
    endIndex: Int,
): Pair<Int, String>? {
    var end = endIndex
    while (end > 0 && album[end - 1].isWhitespace()) end--
    if (end == 0) return null
    val closing = album[end - 1]
    var start: Int
    val label: String
    if (closing == ')' || closing == ']') {
        val opening = if (closing == ')') '(' else '['
        var depth = 1
        start = end - 2
        while (start >= 0) {
            when (album[start]) {
                closing -> depth++
                opening -> depth--
            }
            if (depth == 0) break
            start--
        }
        if (start < 0) return null
        var contentStart = start + 1
        while (contentStart < end - 1 && album[contentStart].isWhitespace()) contentStart++
        label =
            if (contentStart < end - 1 && album[contentStart] == '+') {
                "+"
            } else {
                album.substring(contentStart, end - 1).trimEnd().lowercase()
            }
    } else {
        var wordStart = end
        while (wordStart > 0 && album[wordStart - 1].isLetter()) wordStart--
        if (wordStart == end) return null
        label = album.substring(wordStart, end).lowercase()
        start = wordStart
        while (start > 0 && album[start - 1].isWhitespace()) start--
        if (start == 0 || album[start - 1] !in "-–—") return null
        start--
    }
    when (label) {
        "+", "explicit", "clean", "cleaned", "single", "ep" -> Unit
        else -> return null
    }
    while (start > 0 && album[start - 1].isWhitespace()) start--
    return start to label
}

internal fun stripReleaseSuffixes(name: String): String {
    var end = name.length
    while (true) {
        val (start, label) = artworkAlbumSuffix(name, end) ?: break
        if (label != "single" && label != "ep") break
        end = start
    }
    return name.substring(0, end).trimEnd()
}

internal fun stripArtworkAlbumNotes(album: String): String {
    var end = album.length
    val retainedSuffixes = mutableListOf<IntRange>()
    while (true) {
        val (start, label) = artworkAlbumSuffix(album, end) ?: break
        if (label != "+") retainedSuffixes.add(start until end)
        end = start
    }
    return buildString(album.length) {
        append(album, 0, end)
        for (suffix in retainedSuffixes.asReversed()) append(album, suffix.first, suffix.last + 1)
    }.trim()
}

internal fun resolveArtworkExplicitness(
    album: String?,
    trackExplicitness: Boolean?,
): Boolean? {
    if (album.isNullOrBlank()) return trackExplicitness
    val name = stripReleaseSuffixes(stripArtworkAlbumNotes(album))
    if (name.isBlank()) return trackExplicitness
    return when (artworkAlbumSuffix(name, name.length)?.second) {
        "explicit" -> true
        "clean", "cleaned" -> false
        else -> null
    }
}

internal fun stripArtworkEditionSuffix(album: String): String {
    val name = album.trim()
    val withoutRelease = stripReleaseSuffixes(name)
    val suffix = artworkAlbumSuffix(withoutRelease, withoutRelease.length)
    val base =
        when (suffix?.second) {
            "explicit", "clean", "cleaned" -> withoutRelease.substring(0, suffix.first)
            else -> withoutRelease
        }
    return (base + name.substring(withoutRelease.length)).trim()
}

internal fun matchesAppleMusicExplicitness(
    trackExplicitness: String?,
    collectionExplicitness: String?,
    explicit: Boolean,
    albumKnown: Boolean,
): Boolean {
    val value =
        (if (albumKnown) collectionExplicitness ?: trackExplicitness else trackExplicitness ?: collectionExplicitness)
            ?.lowercase()
            ?: return false
    return if (explicit) value == "explicit" else value == "notexplicit" || value == "cleaned"
}

internal val titleCleanupPatterns =
    listOf(
        Regex(
            """\s*\([^)]*?(official|video|music|audio|lyrics|lyric|visualizer|hd|hq|4k|remaster|live|acoustic|version|edit|extended|radio|clean|explicit)[^)]*\)""",
            RegexOption.IGNORE_CASE,
        ),
        Regex(
            """\s*\[[^\]]*?(official|video|music|audio|lyrics|lyric|visualizer|hd|hq|4k|remaster|live|acoustic|version|edit|extended|radio|clean|explicit)[^\]]*]""",
            RegexOption.IGNORE_CASE,
        ),
        Regex("""\s*【.*?】"""),
        Regex("""\s*\|\s*.*$"""),
        Regex(
            """\s*-\s*(official|video|music|audio|lyrics|lyric|visualizer|hd|hq|4k|remaster|live|acoustic|version|edit|extended|radio|clean|explicit).*$""",
            RegexOption.IGNORE_CASE,
        ),
        Regex("""\s*\([^)]*\d{4}[^)]*\)""", RegexOption.IGNORE_CASE),
    )

internal val smartQuotePattern = Regex("""[\u2018\u2019\u201C\u201D]""")

internal fun matchesArtist(
    result: AniTunesSearchResult,
    cleanArtist: String,
): Boolean = normalizeArtist(result.artistName) == cleanArtist

internal fun matchesExplicit(
    result: AniTunesSearchResult,
    explicit: Boolean,
    albumKnown: Boolean,
): Boolean =
    matchesAppleMusicExplicitness(
        trackExplicitness = result.trackExplicitness,
        collectionExplicitness = result.collectionExplicitness,
        explicit = explicit,
        albumKnown = albumKnown,
    )

internal fun matchesTitle(
    result: AniTunesSearchResult,
    cleanTitle: String,
    rawTitle: String,
): Boolean {
    if (normalizeTrackTitle(result.trackName) == normalizeTrackTitle(rawTitle)) return true
    return !isVariantTitle(rawTitle, cleanTitle) && cleanTitleText(result.trackName) == cleanTitle
}

internal fun normalizeTitleText(title: String): String =
    title
        .trim()
        .replace(smartQuotePattern, "'")
        .replace(Regex("""\s+"""), " ")
        .lowercase()

internal fun normalizeTrackTitle(title: String): String = normalizeTitleText(title).replace('[', '(').replace(']', ')')

internal fun isVariantTitle(
    rawTitle: String,
    cleanTitle: String,
): Boolean {
    val rawNormalized = normalizeTitleText(rawTitle)
    return rawNormalized != cleanTitle
}

internal fun albumNamesMatch(
    itunesAlbum: String,
    targetAlbum: String,
): Boolean {
    val a = stripArtworkEditionSuffix(normalizeAlbum(itunesAlbum))
    val b = stripArtworkEditionSuffix(normalizeAlbum(targetAlbum))
    return stripReleaseSuffixes(a) == stripReleaseSuffixes(b)
}

internal fun isSelfTitledRelease(
    result: AniTunesSearchResult,
    cleanTitle: String,
): Boolean {
    val collectionName = result.collectionName ?: return false
    val base = stripReleaseSuffixes(stripArtworkEditionSuffix(normalizeAlbum(collectionName)))
    return normalizeTrackTitle(base) == normalizeTrackTitle(cleanTitle)
}

internal fun cleanTitleText(title: String): String {
    var cleaned = normalizeTitleText(title)
    for (pattern in titleCleanupPatterns) {
        cleaned = cleaned.replace(pattern, "")
    }
    return cleaned.trim().lowercase()
}

internal fun normalizeArtistProfileName(artistName: String): String =
    artistName
        .trim()
        .lowercase()
        .replace(smartQuotePattern, "'")
        .replace(Regex("""\s+"""), " ")

internal fun normalizeArtist(artistName: String): String =
    artistName
        .trim()
        .lowercase()
        .replace(" & ", ", ")
        .replace(" and ", ", ")
        .replace(" feat. ", ", ")
        .replace(" ft. ", ", ")
        .replace(" featuring ", ", ")
        .replace(" with ", ", ")
        .replace(" x ", ", ")
        .replace(" X ", ", ")
        .split(",")
        .firstOrNull()
        ?.trim() ?: artistName.trim().lowercase()

internal fun normalizeAlbumOrNull(album: String?): String? =
    album?.let { stripArtworkEditionSuffix(normalizeAlbum(it)) }?.takeIf { stripReleaseSuffixes(it).isNotBlank() }

internal fun normalizeAlbum(name: String): String =
    normalizeTitleText(name)
        .let(::stripArtworkAlbumNotes)
        .replace('[', '(')
        .replace(']', ')')

internal fun isTrustedAnimatedArtworkUrl(url: String): Boolean {
    val parsed =
        try {
            URI(url)
        } catch (_: Exception) {
            return false
        }
    if (parsed.scheme != "https") return false
    if (!parsed.userInfo.isNullOrEmpty()) return false
    if (parsed.port != -1 && parsed.port != 443) return false
    val host = parsed.host?.lowercase() ?: return false
    return host == "itunes.apple.com" ||
        host.endsWith(".apple.com") ||
        host.endsWith(".mzstatic.com") ||
        host.endsWith(".akamaized.net")
}

internal fun resolveAnimatedArtworkPlaylistUrl(
    masterUrl: String,
    variant: String,
): String? {
    if (variant.startsWith("https://")) return variant
    val match = Regex("^(https://[^/]+)(/.*)?$").find(masterUrl) ?: return null
    val origin = match.groupValues[1]
    if (variant.startsWith("/")) return origin + variant
    val path =
        match.groupValues
            .getOrNull(2)
            .orEmpty()
            .substringBeforeLast('/', "")
    return "$origin/$path/$variant".replace(Regex("(?<!:)//+"), "/")
}

@Serializable
internal data class AniTunesSearchResponse(
    val resultCount: Int = 0,
    val results: List<AniTunesSearchResult> = emptyList(),
)

@Serializable
internal data class AniTunesSearchResult(
    val trackName: String = "",
    val artistName: String = "",
    val collectionId: Long? = null,
    val collectionName: String? = null,
    val collectionExplicitness: String? = null,
    val trackExplicitness: String? = null,
    val kind: String = "",
    val trackId: Long = 0,
)

@Serializable
internal data class AniTunesArtistSearchResponse(
    val resultCount: Int = 0,
    val results: List<AniTunesArtistResult> = emptyList(),
)

@Serializable
internal data class AniTunesArtistResult(
    val artistName: String = "",
    val artistId: Long = 0,
)

@Serializable
internal data class TokenPayload(
    val iss: String? = null,
    val exp: Long? = null,
)
