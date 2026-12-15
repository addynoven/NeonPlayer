package com.lostf1sh.pixelplayeross.data.canvas

import com.lostf1sh.pixelplayeross.data.canvas.spotify.SpotifyCanvasProvider
import com.lostf1sh.pixelplayeross.data.model.Song
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/** One looping clip for the player background. [hls] clips need the media3 HLS module (Apple Music). */
data class CanvasMedia(
    val url: String,
    val source: CanvasSource,
    val hls: Boolean,
)

enum class CanvasSource { SPOTIFY_CANVAS, APPLE_MUSIC }

/**
 * Finds a Canvas clip for a song, trying the sources in Metrolist's order of preference for plain files:
 * Spotify Canvas (a small mp4), then Apple Music animated artwork (HLS).
 *
 * Sources and matching are Metrolist's ([SpotifyCanvasProvider], [AppleAnimatedCoverClient]); this class only
 * sequences them and keeps a small in-memory cache so replaying a song does not search again.
 */
@Singleton
class CanvasRepository @Inject constructor(
    okHttpClient: OkHttpClient,
) {
    private class Entry(val media: CanvasMedia?, val expiresAt: Long)

    private val spotify = SpotifyCanvasProvider(CanvasHttp(okHttpClient, followRedirects = false))
    private val apple = AppleAnimatedCoverClient(CanvasHttp(okHttpClient))
    private val mutex = Mutex()
    private val cache = object : LinkedHashMap<String, Entry>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>?) = size > MAX_CACHE
    }

    suspend fun canvasFor(song: Song): CanvasMedia? {
        val title = song.title.trim()
        val artist = song.displayArtist.trim()
        if (title.isBlank() || artist.isBlank()) return null
        val key = "${title.lowercase()}|${artist.lowercase()}|${song.album.lowercase()}"
        mutex.withLock { cache[key]?.takeIf { it.expiresAt > System.currentTimeMillis() }?.let { return it.media } }

        val media = lookup(song, title, artist)
        mutex.withLock {
            cache[key] = Entry(media, System.currentTimeMillis() + if (media == null) MISS_TTL_MS else HIT_TTL_MS)
        }
        return media
    }

    private suspend fun lookup(song: Song, title: String, artist: String): CanvasMedia? {
        val album = song.album.takeIf { it.isNotBlank() && !it.equals("unknown album", ignoreCase = true) }
        try {
            spotify.getSpotifyCanvas(
                title = title,
                artist = artist,
                duration = song.duration.takeIf { it > 0 },
                album = album,
                primaryArtist = song.primaryArtist.name.takeIf { it.isNotBlank() },
            )?.let { return CanvasMedia(it, CanvasSource.SPOTIFY_CANVAS, hls = false) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w("Spotify canvas lookup failed (%s)", e::class.simpleName)
        }
        try {
            val cover = apple.fetchAnimatedCover(title = title, artist = song.primaryArtist.name.ifBlank { artist }, album = album)
            // A full-screen background wants the portrait clip when Apple has one.
            (cover?.tallUrl ?: cover?.url)?.let {
                return CanvasMedia(it, CanvasSource.APPLE_MUSIC, hls = it.contains(".m3u8"))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w("Apple Music animated cover lookup failed (%s)", e::class.simpleName)
        }
        return null
    }

    private companion object {
        const val MAX_CACHE = 64
        const val HIT_TTL_MS = 30L * 60 * 1000
        const val MISS_TTL_MS = 60L * 1000
    }
}
