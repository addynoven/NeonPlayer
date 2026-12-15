package com.lostf1sh.pixelplayeross.data.spotify

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject
import timber.log.Timber
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Reads public Spotify playlists without an account. Metadata only; audio is never fetched
 * from here.
 *
 * Two routes, tried in order:
 *  1. The embed page (`/embed/playlist/{id}`): its `__NEXT_DATA__` carries the playlist and up
 *     to 100 tracks, no token needed.
 *  2. The Web API with the anonymous web-player token. Spotify now refuses that token endpoint
 *     (HTTP 403) from most networks, so it is only a quiet fallback and its failure is not logged
 *     as an error.
 *
 * Failures are thrown as [SpotifyImportException] with a reason, so the UI can say whether
 * Spotify refused us or its page format changed instead of a vague "could not reach Spotify".
 */
@Singleton
class SpotifyPlaylistRepository @Inject constructor(
    private val okHttpClient: OkHttpClient
) {
    /** Throws [SpotifyImportException]. Cancellation is never swallowed. */
    suspend fun fetchPlaylist(linkOrId: String): SpotifyPlaylist = withContext(Dispatchers.IO) {
        val playlistId = SpotifyPlaylistParser.extractPlaylistId(linkOrId)
            ?: throw SpotifyImportException(SpotifyFetchError.INVALID_LINK, "Not a Spotify playlist link")

        val embedFailure = try {
            return@withContext guarded { fetchViaEmbedPage(playlistId) }
        } catch (e: SpotifyImportException) {
            e
        }
        Timber.w(embedFailure, "Spotify embed route failed for %s", playlistId)
        // A playlist that does not exist will not exist on the Web API either.
        if (embedFailure.reason == SpotifyFetchError.NOT_FOUND) throw embedFailure
        try {
            guarded { fetchViaWebApi(playlistId) }
        } catch (e: SpotifyImportException) {
            Timber.d("Spotify Web API fallback also failed: %s", e.message)
            // The embed failure is the more telling one.
            throw embedFailure
        }
    }

    private fun fetchViaWebApi(playlistId: String): SpotifyPlaylist {
        val token = fetchAnonymousAccessToken()
        return fetchAllApiPages(playlistId, token)
    }

    /**
     * Asks open.spotify.com for the anonymous token its own web player uses. Each endpoint is
     * tried once. Any HTTP refusal or a response without a token is [SpotifyFetchError.REFUSED].
     */
    private fun fetchAnonymousAccessToken(): String {
        var lastError: SpotifyImportException = refused("Spotify did not issue an anonymous token")
        for (endpoint in TOKEN_ENDPOINTS) {
            val request = Request.Builder()
                .url(endpoint)
                .header("User-Agent", BROWSER_USER_AGENT)
                .header("Accept", "application/json")
                .header("Referer", "https://open.spotify.com/")
                .build()
            try {
                okHttpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        lastError = refused("Spotify token endpoint answered HTTP ${response.code}")
                        return@use
                    }
                    val token = JSONObject(response.body.string()).optString("accessToken", "")
                    if (token.isNotBlank()) return token
                    lastError = refused("Spotify token response had no accessToken")
                }
            } catch (e: IOException) {
                lastError = SpotifyImportException(SpotifyFetchError.UNAVAILABLE, e.message ?: "Network error")
            } catch (e: JSONException) {
                lastError = refused("Spotify token response was not JSON")
            }
        }
        throw lastError
    }

    private fun fetchAllApiPages(playlistId: String, token: String): SpotifyPlaylist {
        var name = playlistId
        var owner: String? = null
        var cover: String? = null
        val tracks = mutableListOf<SpotifyPlaylistTrack>()

        // The first page carries the playlist header; track pages follow `tracks.next`.
        var pageUrl: String? = "$API_PLAYLIST_URL/$playlistId?fields=name,owner.display_name,images," +
            "tracks(next,items(track(name,artists(name),album(name,images),duration_ms)))&limit=100"
        var pageCount = 0
        while (pageUrl != null && pageCount < MAX_API_PAGES) {
            val request = Request.Builder()
                .url(pageUrl)
                .header("Authorization", "Bearer $token")
                .header("User-Agent", BROWSER_USER_AGENT)
                .header("Accept", "application/json")
                .build()
            val page = okHttpClient.newCall(request).execute().use { response ->
                when {
                    response.isSuccessful -> SpotifyPlaylistParser.parseApiPage(response.body.string())
                    response.code == 404 -> throw SpotifyImportException(
                        SpotifyFetchError.NOT_FOUND, "Spotify playlist not found"
                    )
                    response.code == 401 || response.code == 403 || response.code == 429 ->
                        throw refused("Spotify Web API refused the request (HTTP ${response.code})")
                    else -> throw SpotifyImportException(
                        SpotifyFetchError.UNAVAILABLE, "Spotify Web API HTTP ${response.code}"
                    )
                }
            }
            if (pageCount == 0) {
                page.name?.let { name = it }
                owner = page.ownerName
                cover = page.coverUrl
            }
            tracks.addAll(page.tracks)
            pageUrl = page.nextUrl
            pageCount++
        }
        if (tracks.isEmpty()) {
            throw SpotifyImportException(SpotifyFetchError.EMPTY, "Spotify playlist has no tracks")
        }
        return SpotifyPlaylist(
            id = playlistId,
            name = name,
            ownerName = owner,
            coverUrl = cover,
            tracks = tracks
        )
    }

    private fun fetchViaEmbedPage(playlistId: String): SpotifyPlaylist {
        val request = Request.Builder()
            .url("https://open.spotify.com/embed/playlist/$playlistId")
            .header("User-Agent", BROWSER_USER_AGENT)
            .header("Accept", "text/html,application/xhtml+xml")
            .build()
        val html = okHttpClient.newCall(request).execute().use { response ->
            when {
                response.isSuccessful -> response.body.string()
                response.code == 404 -> throw SpotifyImportException(
                    SpotifyFetchError.NOT_FOUND, "Spotify playlist not found"
                )
                response.code == 401 || response.code == 403 || response.code == 429 ->
                    throw refused("Spotify embed page refused the request (HTTP ${response.code})")
                else -> throw SpotifyImportException(
                    SpotifyFetchError.UNAVAILABLE, "Spotify embed page HTTP ${response.code}"
                )
            }
        }
        return SpotifyPlaylistParser.parseEmbedPage(html, playlistId)
    }

    /** Turns transport and JSON errors into [SpotifyFetchError.UNAVAILABLE]; typed errors pass. */
    private inline fun <T> guarded(block: () -> T): T = try {
        block()
    } catch (e: IOException) {
        throw SpotifyImportException(SpotifyFetchError.UNAVAILABLE, e.message ?: "Network error")
    } catch (e: JSONException) {
        throw SpotifyImportException(SpotifyFetchError.UNAVAILABLE, "Spotify sent an unreadable response")
    }

    private fun refused(message: String) = SpotifyImportException(SpotifyFetchError.REFUSED, message)

    companion object {
        private const val API_PLAYLIST_URL = "https://api.spotify.com/v1/playlists"
        private const val MAX_API_PAGES = 10
        private val TOKEN_ENDPOINTS = listOf(
            "https://open.spotify.com/get_access_token?reason=transport&productType=web_player",
            "https://open.spotify.com/get_access_token?reason=transport=product"
        )
        private const val BROWSER_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/121.0.0.0 Mobile Safari/537.36"
    }
}
