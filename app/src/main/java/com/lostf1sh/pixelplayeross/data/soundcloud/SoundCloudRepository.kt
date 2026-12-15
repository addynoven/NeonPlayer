package com.lostf1sh.pixelplayeross.data.soundcloud

import com.lostf1sh.pixelplayeross.data.youtube.YouTubeDownloaderImpl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.NewPipe
import com.lostf1sh.pixelplayeross.data.soundcloud.SoundCloudUserAgent.withSoundCloudUserAgent
import okhttp3.OkHttpClient
import okhttp3.Request
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException

/**
 * SoundCloud through NewPipeExtractor, next to `YouTubeMusicRepository`. Search, playlist by URL
 * and stream URL for a track. Every failure is a [SoundCloudError] inside `Result.failure`.
 *
 * Only free tracks play: policy ALLOW and MONETIZE stream in full, SNIP (Go+) throws
 * [SoundCloudError.GoPlusOnly], BLOCK throws [SoundCloudError.GeoBlocked].
 *
 * NewPipe's downloader is process-global; we initialise it with the same [YouTubeDownloaderImpl]
 * the YouTube repository uses (the extractor is not YouTube-specific, the class name is historic).
 * Calling `NewPipe.init` twice is harmless.
 */
@Singleton
class SoundCloudRepository internal constructor(
    private val source: SoundCloudSource,
    private val unavailable: SoundCloudUnavailableTracker = SoundCloudUnavailableTracker.shared,
    /** Follows an `on.soundcloud.com` share link to the real URL; null when it cannot. */
    private val expandShortLink: (String) -> String? = { null },
    private val dispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO
) {
    @Inject
    constructor(downloader: YouTubeDownloaderImpl, okHttpClient: OkHttpClient) : this(
        source = NewPipeSoundCloudSource(),
        expandShortLink = { url -> expandWith(okHttpClient.withSoundCloudUserAgent(), url) }
    ) {
        try {
            NewPipe.init(downloader)
        } catch (e: Exception) {
            Timber.e(e, "Failed to initialize NewPipeExtractor for SoundCloud")
        }
        SoundCloudPlaylistBridge.repository = this
    }

    /** Tracks matching [query] (the extractor's tracks-only filter). */
    suspend fun searchTracks(query: String): Result<List<SoundCloudTrack>> {
        if (query.isBlank()) return Result.success(emptyList())
        return call { source.search(query.trim()) }
    }

    /** Playlists matching [query] (the extractor's playlists-only filter). */
    suspend fun searchPlaylists(query: String): Result<List<SoundCloudPlaylistSummary>> {
        if (query.isBlank()) return Result.success(emptyList())
        return call { source.searchPlaylists(query.trim()) }
    }

    /** A playlist ("set") by its `soundcloud.com/user/sets/name` URL. */
    suspend fun fetchPlaylist(url: String, maxItems: Int = MAX_PLAYLIST_ITEMS): Result<SoundCloudPlaylist> {
        return call {
            val link = if (SoundCloudIds.isShortLink(url)) {
                expandShortLink(normalizeLink(url)) ?: throw SoundCloudError.NotFound()
            } else {
                url
            }
            if (!SoundCloudIds.isPlaylistLink(link)) throw SoundCloudError.InvalidLink(url)
            source.playlist(normalizeLink(link), maxItems)
        }
    }

    /**
     * The audio stream to play for a track: a `soundcloud://artist/track` URI, a track link or a
     * bare `artist/track` ref. See [chooseSoundCloudStream] for which stream wins and why.
     */
    suspend fun resolveStream(trackRefOrUri: String): Result<SoundCloudStream> {
        val ref = SoundCloudIds.trackRefOf(trackRefOrUri)
            ?: return Result.failure(SoundCloudError.InvalidLink(trackRefOrUri))
        // A track already known to be Go+/blocked this run is not asked for again.
        unavailable.reasonFor(ref)?.let { return Result.failure(it.toError()) }
        return call {
            chooseSoundCloudStream(source.audioStreams(SoundCloudIds.permalinkOf(ref)))
                ?: throw SoundCloudError.NoStream()
        }.onFailure { error ->
            (error as? SoundCloudError)?.let { unavailable.record(ref, it) }
        }
    }

    private fun SoundCloudUnavailableReason.toError(): SoundCloudError = when (this) {
        SoundCloudUnavailableReason.GO_PLUS -> SoundCloudError.GoPlusOnly()
        SoundCloudUnavailableReason.GEO_BLOCKED -> SoundCloudError.GeoBlocked()
        SoundCloudUnavailableReason.NOT_FOUND -> SoundCloudError.NotFound()
        SoundCloudUnavailableReason.NO_STREAM -> SoundCloudError.NoStream()
    }

    private suspend fun <T> call(block: () -> T): Result<T> = withContext(dispatcher) {
        try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            val error = SoundCloudError.from(e)
            Timber.w(e, "SoundCloud call failed: %s", error.javaClass.simpleName)
            Result.failure(error)
        }
    }

    private fun normalizeLink(url: String): String {
        val trimmed = url.trim()
        return if ("://" in trimmed) trimmed else "https://$trimmed"
    }

    private companion object {
        const val MAX_PLAYLIST_ITEMS = 500

        /** HEAD the share link and read where redirects ended, minus tracking query. Blocking. */
        fun expandWith(client: OkHttpClient, url: String): String? = try {
            client.newCall(Request.Builder().url(url).head().build()).execute().use { response ->
                response.request.url.newBuilder().query(null).fragment(null).build().toString()
            }
        } catch (e: Exception) {
            Timber.w(e, "Could not expand SoundCloud short link")
            null
        }
    }
}
