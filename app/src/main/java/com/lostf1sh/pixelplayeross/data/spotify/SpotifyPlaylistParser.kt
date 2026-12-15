package com.lostf1sh.pixelplayeross.data.spotify

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * One track of a Spotify playlist as its metadata states it. Spotify only hands out catalog
 * metadata, never audio, so each track is later matched against YouTube where the stream
 * actually comes from.
 */
data class SpotifyPlaylistTrack(
    val title: String,
    val artists: List<String>,
    val album: String?,
    val durationMs: Long,
    val albumArtUrl: String? = null
)

data class SpotifyPlaylist(
    val id: String,
    val name: String,
    val ownerName: String?,
    val coverUrl: String?,
    val tracks: List<SpotifyPlaylistTrack>,
    /** True when Spotify's embed page capped the list, so the playlist may hold more tracks. */
    val possiblyTruncated: Boolean = false
)

/** One page of the Web API playlist response. Header fields only matter on the first page. */
data class SpotifyApiPage(
    val name: String?,
    val ownerName: String?,
    val coverUrl: String?,
    val tracks: List<SpotifyPlaylistTrack>,
    val nextUrl: String?
)

/** Why a Spotify read failed, so the UI can say something specific. */
enum class SpotifyFetchError {
    INVALID_LINK,
    /** Spotify refused the anonymous token or the request itself (401/403/429 or no token). */
    REFUSED,
    /** Spotify answered 200 but the page no longer has the shape we read. */
    FORMAT_CHANGED,
    NOT_FOUND,
    UNAVAILABLE,
    EMPTY
}

class SpotifyImportException(
    val reason: SpotifyFetchError,
    message: String = reason.name
) : Exception(message)

/**
 * Pure parsing for Spotify playlists: links, Web API JSON pages and the embed page HTML.
 * No network and no Android types, so it can run under plain JVM unit tests.
 */
object SpotifyPlaylistParser {

    /** Spotify's embed page lists at most this many tracks. */
    const val EMBED_TRACK_LIMIT = 100

    private val PLAYLIST_ID = Regex("^[A-Za-z0-9]{22}$")

    /**
     * Pulls a playlist id out of anything a user is likely to paste: `open.spotify.com/playlist/…`
     * (including `intl-xx` paths and `?si=` query strings), the `spotify:playlist:…` URI, or the
     * bare 22-character base62 id. Anything else (a track link, a plain name) returns null.
     */
    fun extractPlaylistId(input: String): String? {
        val text = input.trim()
        if (text.isEmpty()) return null
        val candidate = when {
            text.contains("open.spotify.com") ->
                text.substringAfter("/playlist/", "").substringBefore('?').substringBefore('#')
            text.contains("spotify:playlist:") ->
                text.substringAfter("spotify:playlist:")
            else -> text
        }.trim()
        return candidate.takeIf { it.matches(PLAYLIST_ID) }
    }

    /** Parses one page of `GET /v1/playlists/{id}` (or of a `tracks.next` page). */
    fun parseApiPage(body: String): SpotifyApiPage {
        val json = JSONObject(body)
        val tracksObject = json.optJSONObject("tracks")
        val items = tracksObject?.optJSONArray("items")
        return SpotifyApiPage(
            name = json.optStringOrNull("name"),
            ownerName = json.optJSONObject("owner")?.optStringOrNull("display_name"),
            coverUrl = json.optJSONArray("images")?.firstUrl(),
            tracks = if (items == null) emptyList() else apiItemsToTracks(items),
            nextUrl = tracksObject?.optStringOrNull("next")
        )
    }

    /**
     * Parses the embed page (`open.spotify.com/embed/playlist/{id}`): its `__NEXT_DATA__` JSON
     * holds the playlist entity (name, owner, cover) and a `trackList` of at most
     * [EMBED_TRACK_LIMIT] entries.
     */
    fun parseEmbedPage(html: String, playlistId: String): SpotifyPlaylist {
        val nextData = Regex("<script id=\"__NEXT_DATA__\"[^>]*>(.*?)</script>", RegexOption.DOT_MATCHES_ALL)
            .find(html)?.groupValues?.get(1)
            ?: throw SpotifyImportException(SpotifyFetchError.FORMAT_CHANGED, "Embed page has no __NEXT_DATA__")
        val entity = try {
            JSONObject(nextData).getJSONObject("props").getJSONObject("pageProps")
                .getJSONObject("state").getJSONObject("data").getJSONObject("entity")
        } catch (e: JSONException) {
            throw SpotifyImportException(SpotifyFetchError.FORMAT_CHANGED, "Embed page JSON has no playlist entity")
        }
        val trackArray = entity.optJSONArray("trackList")
            ?: throw SpotifyImportException(SpotifyFetchError.FORMAT_CHANGED, "Embed page carried no trackList")
        val tracks = parseTrackList(trackArray.toString())
        if (tracks.isEmpty()) {
            throw SpotifyImportException(SpotifyFetchError.EMPTY, "Embed page trackList is empty")
        }
        return SpotifyPlaylist(
            id = playlistId,
            name = entity.optStringOrNull("name") ?: entity.optStringOrNull("title") ?: playlistId,
            ownerName = entity.optStringOrNull("subtitle"),
            coverUrl = entity.optJSONObject("coverArt")?.optJSONArray("sources")?.firstUrl(),
            tracks = tracks,
            // The entity carries no total count, so a full page is the only sign of a cut-off.
            possiblyTruncated = trackArray.length() >= EMBED_TRACK_LIMIT
        )
    }

    /** Parses a `trackList` JSON array. Entries without a title are dropped. */
    fun parseTrackList(json: String): List<SpotifyPlaylistTrack> {
        val entries = JSONArray(json)
        return (0 until entries.length()).mapNotNull { index ->
            val entry = entries.optJSONObject(index) ?: return@mapNotNull null
            val title = entry.optString("title").ifBlank { entry.optString("name") }.trim()
            if (title.isEmpty()) return@mapNotNull null
            SpotifyPlaylistTrack(
                title = title,
                artists = shareArtists(entry),
                album = entry.optStringOrNull("album"),
                durationMs = entry.optLong("duration", entry.optLong("duration_ms", 0L)),
                albumArtUrl = entry.optStringOrNull("albumImageUrl")
            )
        }
    }

    /**
     * Walks out the balanced `[...]` block that follows [marker]. Quoted strings with escapes
     * are skipped, so brackets inside titles do not end the block early.
     */
    fun extractJsonArrayAfter(html: String, marker: String): String? {
        val markerAt = html.indexOf(marker)
        if (markerAt < 0) return null
        val start = markerAt + marker.length
        if (html.getOrNull(start) != '[') return null
        var depth = 0
        var inString = false
        var escaped = false
        for (index in start until html.length) {
            val char = html[index]
            when {
                escaped -> escaped = false
                inString -> when (char) {
                    '\\' -> escaped = true
                    '"' -> inString = false
                }
                char == '"' -> inString = true
                char == '[' -> depth++
                char == ']' -> {
                    depth--
                    if (depth == 0) return html.substring(start, index + 1)
                }
            }
        }
        return null
    }

    /** Embed entries give artists as one `subtitle` string ("A, B"); an `artists` array is also accepted. */
    private fun shareArtists(entry: JSONObject): List<String> {
        val artists = mutableListOf<String>()
        when (val raw = entry.opt("artists")) {
            is JSONArray -> collectArtistNames(raw, artists)
            is String -> runCatching { JSONArray(raw) }.getOrNull()?.let { collectArtistNames(it, artists) }
        }
        if (artists.isEmpty()) {
            entry.optStringOrNull("subtitle")
                ?.split(Regex(",\\s*"))
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?.let(artists::addAll)
        }
        return artists
    }

    private fun apiItemsToTracks(items: JSONArray): List<SpotifyPlaylistTrack> =
        (0 until items.length()).mapNotNull { index ->
            items.optJSONObject(index)?.optJSONObject("track")?.let(::apiTrack)
        }

    private fun apiTrack(track: JSONObject): SpotifyPlaylistTrack? {
        val title = track.optString("name").trim()
        if (title.isEmpty()) return null
        val album = track.optJSONObject("album")
        return SpotifyPlaylistTrack(
            title = title,
            artists = mutableListOf<String>().also { into ->
                track.optJSONArray("artists")?.let { collectArtistNames(it, into) }
            },
            album = album?.optStringOrNull("name"),
            durationMs = track.optLong("duration_ms", 0L),
            albumArtUrl = album?.optJSONArray("images")?.firstUrl()
        )
    }

    private fun collectArtistNames(array: JSONArray, into: MutableList<String>) {
        for (index in 0 until array.length()) {
            val name = array.optJSONObject(index)?.optStringOrNull("name") ?: continue
            into.add(name)
        }
    }

    /** `optString` turns a JSON null into the text "null"; this returns null instead. */
    private fun JSONObject.optStringOrNull(key: String): String? =
        if (isNull(key)) null else optString(key).trim().ifEmpty { null }

    private fun JSONArray.firstUrl(): String? =
        (0 until length()).firstNotNullOfOrNull { index ->
            optJSONObject(index)?.optStringOrNull("url")
        }
}
