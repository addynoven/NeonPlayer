package com.lostf1sh.pixelplayeross.data.spotify

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * One track of a Spotify playlist as the metadata states it. Spotify only ever hands out
 * catalog metadata — no audio — so a track is later matched against YouTube, where the
 * actual stream comes from.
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
    val tracks: List<SpotifyPlaylistTrack>
)

/**
 * Reads public Spotify playlists without an account.
 *
 * Two routes, tried in order:
 *  1. The Web API with an anonymous token that open.spotify.com mints for itself
 *     (`get_access_token?reason=transport=product` — the token a logged-out browser uses).
 *  2. The playlist's own share page, whose embedded `trackList` JSON survives even when the
 *     token endpoint refuses an IP. Parsing that page is the fallback, not the primary,
 *     because the embedded shape has no paging and Spotify reshuffles it occasionally.
 *
 * Audio never comes from here: the importer resolves every track against YouTube instead.
 */
@Singleton
class SpotifyPlaylistRepository @Inject constructor(
    private val okHttpClient: OkHttpClient
) {
    suspend fun fetchPlaylist(linkOrId: String): Result<SpotifyPlaylist> = withContext(Dispatchers.IO) {
        val playlistId = extractSpotifyPlaylistId(linkOrId)
            ?: return@withContext Result.failure(
                IllegalArgumentException("Not a Spotify playlist link: $linkOrId")
            )

        val viaApi = runCatching { fetchViaWebApi(playlistId) }
        if (viaApi.isSuccess) return@withContext viaApi
        val apiError = viaApi.exceptionOrNull()
        Timber.d(apiError, "Spotify Web API route failed for %s, trying the share page", playlistId)
        return@withContext runCatching { fetchViaSharePage(playlistId) }
    }

    private fun fetchViaWebApi(playlistId: String): SpotifyPlaylist {
        val token = fetchAnonymousAccessToken()
            ?: throw IllegalStateException("Spotify anonymous token unavailable")
        return fetchPlaylistViaApi(playlistId, token)
    }

    private fun fetchAnonymousAccessToken(): String? {
        val endpoints = listOf(
            "https://open.spotify.com/get_access_token?reason=transport=product",
            "https://open.spotify.com/get_access_token?reason=transport=product&buildId=0"
        )
        for (endpoint in endpoints) {
            try {
                val response = okHttpClient.newCall(anonymousTokenRequest(endpoint)).execute()
                response.use {
                    if (!it.isSuccessful) return@use
                    val body = it.body.string()
                    val token = JSONObject(body).optString("accessToken", "").ifBlank { null }
                    if (!token.isNullOrBlank()) {
                        Timber.d("Spotify anonymous token acquired via %s", endpoint)
                        return token
                    }
                }
            } catch (e: Exception) {
                Timber.w(e, "Spotify token endpoint %s failed", endpoint)
            }
        }
        return null
    }

    private fun anonymousTokenRequest(endpoint: String): Request = Request.Builder()
        .url(endpoint)
        .header("User-Agent", BROWSER_USER_AGENT)
        .header("Accept", "application/json")
        .header("Referer", "https://open.spotify.com/")
        .build()

    private fun fetchPlaylistViaApi(playlistId: String, token: String): SpotifyPlaylist {
        var name = playlistId
        var owner: String? = null
        var cover: String? = null
        val tracks = mutableListOf<SpotifyPlaylistTrack>()

        // First page carries the playlist header; track pages follow the `next` link.
        var pageUrl: String? =
            "https://api.spotify.com/v1/playlists/$playlistId?fields=name,owner.display_name,images,tracks(next,limit,items(track(name,artists(name),album(name,images),duration_ms)))&limit=100"
        var page = 0
        while (pageUrl != null && page < MAX_API_PAGES) {
            val request = Request.Builder()
                .url(pageUrl)
                .header("Authorization", "Bearer $token")
                .header("User-Agent", BROWSER_USER_AGENT)
                .header("Accept", "application/json")
                .build()
            val response = okHttpClient.newCall(request).execute()
            if (!response.isSuccessful) {
                throw IllegalStateException("Spotify Web API HTTP ${response.code}")
            }
            val json = JSONObject(response.body.string())
            if (page == 0) {
                json.optString("name").ifBlank { null }?.let { name = it }
                owner = json.optJSONObject("owner")?.optString("display_name")
                cover = json.optJSONArray("images")?.firstUrl()
            }
            val tracksObject = json.optJSONObject("tracks") ?: break
            tracksObject.optJSONArray("items")?.let { items ->
                tracks.addAll(items.mapIndexedToTracks(::trackFromApiItem))
            }
            pageUrl = tracksObject.optString("next", "").ifBlank { null }
            page++
        }
        if (tracks.isEmpty()) throw IllegalStateException("Spotify playlist has no tracks")

        return SpotifyPlaylist(
            id = playlistId,
            name = name,
            ownerName = owner,
            coverUrl = cover,
            tracks = tracks
        )
    }

    /** Parses the `trackList` array embedded in the public share page HTML. */
    private fun fetchViaSharePage(playlistId: String): SpotifyPlaylist {
        val request = Request.Builder()
            .url("https://open.spotify.com/playlist/$playlistId")
            .header("User-Agent", BROWSER_USER_AGENT)
            .header("Accept", "text/html,application/xhtml+xml")
            .build()
        val response = okHttpClient.newCall(request).execute()
        if (!response.isSuccessful) {
            throw IllegalStateException("Spotify share page HTTP ${response.code}")
        }
        val html = response.body.string()
        val trackListJson = extractJsonArrayAfter(html, "\"trackList\":")
            ?: throw IllegalStateException("Share page carried no trackList")

        val tracks = mutableListOf<SpotifyPlaylistTrack>()
        val entries = JSONArray(trackListJson)
        for (i in 0 until entries.length()) {
            val entry = entries.optJSONObject(i) ?: continue
            val title = entry.optString("title").ifBlank { entry.optString("name") }
            if (title.isBlank()) continue
            tracks.add(
                SpotifyPlaylistTrack(
                    title = title,
                    artists = artistsFromEntry(entry),
                    album = entry.optString("album").ifBlank { null },
                    durationMs = entry.optLong("duration", entry.optLong("duration_ms", 0L)),
                    albumArtUrl = entry.optString("albumImageUrl").ifBlank { null }
                )
            )
        }
        if (tracks.isEmpty()) throw IllegalStateException("Share page trackList is empty")

        return SpotifyPlaylist(
            id = playlistId,
            name = extractSharePageName(html) ?: playlistId,
            ownerName = null,
            coverUrl = extractSharePageCover(html),
            tracks = tracks
        )
    }

    /** og:title holds the playlist name, optionally suffixed with the site name. */
    private fun extractSharePageName(html: String): String? =
        Regex("og:title\" content=\"([^\"]+)\"").find(html)?.groupValues?.get(1)
            ?.replace(Regex("\\s*[-|]\\s*Spotify\\s*$"), "")
            ?.trim()
            ?.takeIf { it.isNotBlank() }

    private fun extractSharePageCover(html: String): String? =
        Regex("\"image\":\\s*\"(https://[^\"]+)\"").find(html)?.groupValues?.get(1)
            ?: Regex("og:image\" content=\"(https://[^\"]+)\"").find(html)?.groupValues?.get(1)

    /**
     * Walks out a balanced `[...]` block starting after [marker], tolerating quoted strings
     * with escapes — a plain indexOf(']') breaks on the first nested array.
     */
    private fun extractJsonArrayAfter(html: String, marker: String): String? {
        val start = html.indexOf(marker) + marker.length
        if (start < marker.length || html.getOrNull(start) != '[') return null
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

    /** `artists` on the share page is a JSON *string* containing an array; accept both shapes. */
    private fun artistsFromEntry(entry: JSONObject): List<String> {
        val artists = mutableListOf<String>()
        when (val raw = entry.opt("artists")) {
            is JSONArray -> collectArtistNames(raw, artists)
            is String -> runCatching { JSONArray(raw) }.getOrNull()?.let { collectArtistNames(it, artists) }
        }
        if (artists.isEmpty()) {
            entry.optString("subtitle")
                ?.split(',')
                ?.map { it.trim() }
                ?.filter { it.isNotBlank() }
                ?.let(artists::addAll)
        }
        return artists.ifEmpty { listOf("Unknown Artist") }
    }

    private fun collectArtistNames(array: JSONArray, into: MutableList<String>) {
        for (i in 0 until array.length()) {
            val artist = array.optJSONObject(i)?.optString("name")
            if (!artist.isNullOrBlank()) into.add(artist)
        }
    }

    private fun trackFromApiItem(item: JSONObject): SpotifyPlaylistTrack? {
        val track = item.optJSONObject("track") ?: return null
        val title = track.optString("name")
        if (title.isBlank()) return null
        val artists = mutableListOf<String>()
        track.optJSONArray("artists")?.let { collectArtistNames(it, artists) }
        val album = track.optJSONObject("album")
        return SpotifyPlaylistTrack(
            title = title,
            artists = artists.ifEmpty { listOf("Unknown Artist") },
            album = album?.optString("name")?.ifBlank { null },
            durationMs = track.optLong("duration_ms", 0L),
            albumArtUrl = album?.optJSONArray("images")?.firstUrl()
        )
    }

    private fun JSONArray.mapIndexedToTracks(transform: (JSONObject) -> SpotifyPlaylistTrack?): List<SpotifyPlaylistTrack> =
        (0 until length())
            .mapNotNull { index -> transform(optJSONObject(index) ?: return@mapNotNull null) }
            .filter { it.title.isNotBlank() }

    private fun JSONArray.firstUrl(): String? =
        (0 until length()).firstNotNullOfOrNull { optJSONObject(it)?.optString("url")?.ifBlank { null } }

    companion object {
        private const val BROWSER_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/121.0.0.0 Safari/537.36"
        private const val MAX_API_PAGES = 10

        /**
         * Pull a Spotify playlist id out of anything a user is likely to paste:
         * `open.spotify.com/playlist/…` (with or without query parameters), the
         * `spotify:playlist:…` URI, or the bare 22-character base62 id.
         */
        fun extractSpotifyPlaylistId(input: String): String? {
            val text = input.trim()
            if (text.isEmpty()) return null
            val candidate = when {
                text.contains("open.spotify.com") ->
                    text.substringAfter("/playlist/", "").substringBefore('?').substringBefore('#')
                text.contains("spotify:playlist:") ->
                    text.substringAfter("spotify:playlist:")
                else -> text
            }.trim()
            return candidate.takeIf { it.matches(SPOTIFY_PLAYLIST_ID) }
        }

        private val SPOTIFY_PLAYLIST_ID = Regex("^[A-Za-z0-9]{22}$")
    }
}
