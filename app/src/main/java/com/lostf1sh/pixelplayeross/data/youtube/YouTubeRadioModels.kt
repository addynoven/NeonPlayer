/*
 * Ported from Metrolist (GPL-3.0): https://github.com/MetrolistGroup/Metrolist
 * Original files: shared/.../model/RadioQueuePage.kt, shared/.../model/RadioRecommendationHistory.kt,
 * androidApp/.../playback/RadioQueueBootstrap.kt, Copyright (C) Metrolist contributors.
 * Adapted: SongItem became RadioTrack, and the block list became a plain predicate.
 */
package com.lostf1sh.pixelplayeross.data.youtube

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.random.Random

/** One track of a YouTube Music radio queue (Metrolist's `SongItem`, reduced to what we use). */
data class RadioTrack(
    val id: String,
    val title: String,
    val thumbnail: String?,
    val artists: List<RadioArtist>,
    val album: String?,
    val durationSec: Long?,
    val isExplicit: Boolean = false,
    val musicVideoType: String? = null,
    val queueSourceTitle: String? = null,
) {
    /** Music videos, live streams and user uploads, as opposed to the audio track of a song. */
    val isVideoSong: Boolean
        get() {
            val type = musicVideoType?.uppercase()?.removePrefix("MUSIC_VIDEO_TYPE_") ?: return false
            if (type.contains("ATV") || type.contains("PODCAST") || type == "PRIVATELY_OWNED_TRACK") return false
            return type.contains("OMV") || type.contains("OFFICIAL_SOURCE") || type.contains("UGC") ||
                type.contains("USER_GENERATED") || type.contains("LIVE") || type.contains("VIDEO")
        }

    val isPodcast: Boolean
        get() = musicVideoType?.uppercase()?.contains("PODCAST") == true
}

data class RadioArtist(val id: String?, val name: String)

data class RadioQueuePage(
    val songs: List<RadioTrack>,
    val chips: List<RadioQueueChip>,
    val continuation: String? = null,
)

data class RadioQueueChip(
    val id: String,
    val title: String,
    val playlistId: String,
    val params: String?,
    val isSelected: Boolean,
)

fun varyRadioRecommendations(
    songs: List<RadioTrack>,
    classic: Boolean,
    random: Random = Random.Default,
): List<RadioTrack> = if (classic) songs else songs.shuffled(random)

fun buildRadioQueueRecommendations(
    songs: List<RadioTrack>,
    queuedSongIds: Set<String>,
    generatedQueueSourceTitle: String,
    isBlocked: (RadioTrack) -> Boolean = { false },
    songsOnly: Boolean = false,
): List<RadioTrack> =
    songs
        .asSequence()
        .filter { it.id.isNotBlank() }
        .filterNot { songsOnly && (it.isVideoSong || it.isPodcast) }
        .filterNot(isBlocked)
        .filterNot { it.id in queuedSongIds }
        .distinctBy(RadioTrack::id)
        .map { song ->
            if (song.queueSourceTitle == null) song.copy(queueSourceTitle = generatedQueueSourceTitle) else song
        }.toList()

class RadioRecommendationHistory {
    @Volatile
    private var recentIds: List<String> = emptyList()

    @Synchronized
    fun remember(songs: List<RadioTrack>) {
        val ids = songs.map(RadioTrack::id).filter(String::isNotBlank).distinct()
        recentIds = (recentIds.filterNot { it in ids } + ids).takeLast(500)
    }

    suspend fun select(
        firstPage: RadioQueuePage,
        classic: Boolean,
        filter: (List<RadioTrack>) -> List<RadioTrack>,
        isCurrent: () -> Boolean,
        loadMore: suspend (String) -> RadioQueuePage,
    ): RadioQueuePage? {
        if (classic) {
            // Classic (13.x) behaviour: keep YouTube's own order and don't skip songs recommended before.
            val seenContinuations = mutableSetOf<String>()
            var page = firstPage
            var continuation: String? = null
            for (pageIndex in 0 until 10) {
                currentCoroutineContext().ensureActive()
                if (!isCurrent()) return null
                val eligible = filter(page.songs).filter { it.id.isNotBlank() }.distinctBy(RadioTrack::id)
                continuation = page.continuation?.takeIf(seenContinuations::add)
                if (eligible.isNotEmpty()) {
                    return firstPage.copy(songs = eligible, continuation = continuation)
                }
                // Stop before fetching a page the loop can no longer inspect.
                if (pageIndex == 9) break
                val token = continuation ?: break
                page =
                    try {
                        loadMore(token)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        break
                    }
            }
            currentCoroutineContext().ensureActive()
            if (!isCurrent()) return null
            return firstPage.copy(songs = emptyList(), continuation = continuation)
        }
        val previous = recentIds.withIndex().associate { it.value to it.index }
        val seenContinuations = mutableSetOf<String>()
        var page = firstPage
        var fallback = emptyList<RadioTrack>()
        var continuation: String? = null
        var repeatedPages = 0
        for (pageIndex in 0 until 10) {
            currentCoroutineContext().ensureActive()
            if (!isCurrent()) return null
            val eligible = filter(page.songs).filter { it.id.isNotBlank() }.distinctBy(RadioTrack::id)
            val fresh = eligible.filterNot { it.id in previous }
            continuation = page.continuation?.takeIf(seenContinuations::add)
            if (fresh.isNotEmpty()) {
                return firstPage.copy(songs = varyRadioRecommendations(fresh, classic), continuation = continuation)
            }
            if (fallback.isEmpty()) fallback = eligible
            if (fallback.isNotEmpty()) repeatedPages++
            val token = continuation ?: break
            if (repeatedPages == 3 || pageIndex == 9) break
            page =
                try {
                    loadMore(token)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    break
                }
        }
        currentCoroutineContext().ensureActive()
        if (!isCurrent()) return null
        return firstPage.copy(
            songs = varyRadioRecommendations(filter(fallback), classic).sortedBy { previous[it.id] ?: -1 },
            continuation = continuation,
        )
    }
}

/** Loads radio pages one after another until one of them adds songs to the queue (max 10 pages). */
suspend fun bootstrapRadioQueue(
    loadPage: suspend (String?) -> RadioQueuePage,
    isCurrent: () -> Boolean,
    applyPage: suspend (RadioQueuePage, initial: Boolean) -> Boolean,
    nextContinuation: (RadioQueuePage) -> String? = { it.continuation },
) {
    var continuation: String? = null
    val seenContinuations = mutableSetOf<String>()
    var initial = true
    repeat(10) {
        if (!isCurrent()) return
        val page = loadPage(continuation)
        if (!isCurrent()) return
        val appended = applyPage(page, initial)
        if (!isCurrent()) return
        if (appended) {
            if (!initial) return
            initial = false
        }
        continuation = nextContinuation(page)?.takeIf(seenContinuations::add) ?: return
    }
}
