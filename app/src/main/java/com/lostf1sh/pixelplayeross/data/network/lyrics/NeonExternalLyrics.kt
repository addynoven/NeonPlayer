/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * Ported from Metrolist (GPL-3.0): LyricsClient.kt (the AUTO provider loop) and
 * LyricsRepository.kt (`prefersLyrics`, `usableProviderLyrics`, `lyricsTimingKind`).
 */
package com.lostf1sh.pixelplayeross.data.network.lyrics

import com.lostf1sh.pixelplayeross.data.database.LyricsDao
import com.lostf1sh.pixelplayeross.data.database.LyricsEntity
import com.lostf1sh.pixelplayeross.data.model.Lyrics
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.neon.NeonLyricsSettings
import com.lostf1sh.pixelplayeross.utils.LyricsUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import timber.log.Timber

/** How precisely a lyric is timed; higher is better. */
enum class LyricsTimingKind { PLAIN, LINE_SYNCED, WORD_SYNCED }

/**
 * Runs the extra lyrics sources Metrolist ships and hands the best result to
 * `LyricsRepositoryImpl` through two small hooks. In Metrolist's default order BetterLyrics
 * comes before LRCLIB, and KuGou and Limusic after it; SimpMusic is keyed by video id.
 */
object NeonExternalLyrics {
    private const val TAG = "NeonExternalLyrics"
    private const val PROVIDER_TIMEOUT_MS = 12_000L
    private const val YOUTUBE_URI_PREFIX = "youtube://"

    private fun beforeLrcLib(client: OkHttpClient): List<ExternalLyricsProvider> =
        listOf(BetterLyricsProvider(client), SimpMusicLyricsProvider(client))

    private fun afterLrcLib(client: OkHttpClient): List<ExternalLyricsProvider> =
        listOf(KuGouLyricsProvider(client), LimusicLyricsProvider(client))

    /** Every provider NeonPlayer can use, in settings order. */
    fun allProviders(client: OkHttpClient): List<ExternalLyricsProvider> = beforeLrcLib(client) + afterLrcLib(client)

    /** Display names for the settings screen (no network client needed). */
    val providerChoices: List<Pair<String, String>> = listOf(
        "betterlyrics" to "BetterLyrics",
        "simpmusic" to "SimpMusic",
        "kugou" to "KuGou",
        "limusic" to "Limusic"
    )

    /** Hook A: tried before LRCLIB. Returns the parsed lyrics after saving them for the song. */
    suspend fun fetchBeforeLrcLib(song: Song, dao: LyricsDao, client: OkHttpClient): Lyrics? =
        fetchAndStore(song, dao, beforeLrcLib(client))

    /** Hook B: tried after LRCLIB found nothing. */
    suspend fun fetchAfterLrcLib(song: Song, dao: LyricsDao, client: OkHttpClient): Lyrics? =
        fetchAndStore(song, dao, afterLrcLib(client))

    private suspend fun fetchAndStore(song: Song, dao: LyricsDao, providers: List<ExternalLyricsProvider>): Lyrics? {
        val enabled = providers.filter { NeonLyricsSettings.isProviderEnabled(it.id) }
        if (enabled.isEmpty()) return null
        val request = ExternalLyricsRequest(
            title = song.title,
            artist = song.displayArtist,
            durationMs = song.duration,
            album = song.album.takeIf { it.isNotBlank() },
            videoId = videoIdOf(song)
        )
        val best = pickBest(enabled.filter { !it.needsVideoId || request.videoId != null }) { provider ->
            withTimeout(PROVIDER_TIMEOUT_MS) { provider.getLyrics(request) }
        } ?: return null
        val (lyrics, raw) = best
        try {
            dao.insert(
                LyricsEntity(
                    songId = song.id.toLong(),
                    content = raw,
                    isSynced = !lyrics.synced.isNullOrEmpty(),
                    source = "remote"
                )
            )
        } catch (e: NumberFormatException) {
            Timber.tag(TAG).w("Skipping database save for non-numeric song ID: ${song.id}")
        }
        return lyrics
    }

    /** The video id of a YouTube song, null for anything else. */
    internal fun videoIdOf(song: Song): String? =
        song.contentUriString
            .takeIf { it.startsWith(YOUTUBE_URI_PREFIX) }
            ?.removePrefix(YOUTUBE_URI_PREFIX)
            ?.substringBefore('?')
            ?.takeIf { it.isNotBlank() }

    /**
     * Metrolist's AUTO loop: ask each provider in order, keep the most precisely timed usable
     * result (the earlier provider wins a tie), and stop at the first word-synced one.
     */
    internal suspend fun <P> pickBest(
        providers: List<P>,
        fetch: suspend (P) -> String?
    ): Pair<Lyrics, String>? {
        var best: Pair<Lyrics, String>? = null
        for (provider in providers) {
            try {
                val raw = fetch(provider)?.takeIf { it.isNotBlank() } ?: continue
                val parsed = LyricsUtils.parseLyrics(raw).copy(areFromRemote = true)
                if (!isUsable(parsed)) continue
                val current = best
                if (current == null || timingKind(parsed) > timingKind(current.first)) best = parsed to raw
                if (best?.first?.let { timingKind(it) } == LyricsTimingKind.WORD_SYNCED) break
            } catch (e: CancellationException) {
                // A provider timeout is a TimeoutCancellationException: that is "no lyrics", not a cancelled caller.
                if (e !is kotlinx.coroutines.TimeoutCancellationException) throw e
            } catch (e: Exception) {
                Timber.tag(TAG).d("Lyrics provider failed: ${e.message}")
            }
        }
        return best
    }

    internal fun isUsable(lyrics: Lyrics): Boolean = !lyrics.synced.isNullOrEmpty() || !lyrics.plain.isNullOrEmpty()

    internal fun timingKind(lyrics: Lyrics): LyricsTimingKind = when {
        lyrics.synced?.any { !it.words.isNullOrEmpty() } == true -> LyricsTimingKind.WORD_SYNCED
        !lyrics.synced.isNullOrEmpty() -> LyricsTimingKind.LINE_SYNCED
        else -> LyricsTimingKind.PLAIN
    }
}
