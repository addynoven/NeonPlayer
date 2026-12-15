package com.lostf1sh.pixelplayeross.data.soundcloud

import com.lostf1sh.pixelplayeross.data.youtube.YouTubeDownloaderImpl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.NewPipe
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
    private val source: SoundCloudSource
) {
    @Inject
    constructor(downloader: YouTubeDownloaderImpl) : this(NewPipeSoundCloudSource()) {
        try {
            NewPipe.init(downloader)
        } catch (e: Exception) {
            Timber.e(e, "Failed to initialize NewPipeExtractor for SoundCloud")
        }
    }

    /** Tracks matching [query] (the extractor's tracks-only filter). */
    suspend fun searchTracks(query: String): Result<List<SoundCloudTrack>> {
        if (query.isBlank()) return Result.success(emptyList())
        return call { source.search(query.trim()) }
    }

    /** A playlist ("set") by its `soundcloud.com/user/sets/name` URL. */
    suspend fun fetchPlaylist(url: String, maxItems: Int = MAX_PLAYLIST_ITEMS): Result<SoundCloudPlaylist> {
        if (!SoundCloudIds.isPlaylistLink(url)) return Result.failure(SoundCloudError.InvalidLink(url))
        return call { source.playlist(normalizeLink(url), maxItems) }
    }

    /**
     * The audio stream to play for a track: a `soundcloud://artist/track` URI, a track link or a
     * bare `artist/track` ref. See [chooseSoundCloudStream] for which stream wins and why.
     */
    suspend fun resolveStream(trackRefOrUri: String): Result<SoundCloudStream> {
        val ref = SoundCloudIds.trackRefOf(trackRefOrUri)
            ?: return Result.failure(SoundCloudError.InvalidLink(trackRefOrUri))
        return call {
            chooseSoundCloudStream(source.audioStreams(SoundCloudIds.permalinkOf(ref)))
                ?: throw SoundCloudError.NoStream()
        }
    }

    private suspend fun <T> call(block: () -> T): Result<T> = withContext(Dispatchers.IO) {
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
    }
}
