/*
 * Ported from Metrolist (GPL-3.0): https://github.com/MetrolistGroup/Metrolist
 * Original: androidApp/.../playback/AndroidQueueCoordinator.kt (playSongRadio, bootstrapRecommendations),
 * Copyright (C) Metrolist contributors. Reimplemented around our player: the queue is reached through
 * [YouTubeRadioHost] instead of Metrolist's queue coordinator.
 */
package com.lostf1sh.pixelplayeross.data.youtube

import com.lostf1sh.pixelplayeross.data.model.Song
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import timber.log.Timber

/** What the radio needs from the player. Implemented by a thin bridge on the player ViewModel. */
interface YouTubeRadioHost {
    /** Ids (`Song.id`) of every song in the play queue, in order. */
    fun queueSongIds(): List<String>

    /** Songs after the one that is playing. */
    fun upcomingCount(): Int

    /** Content uri of the song that is playing, or null. */
    fun currentUri(): String?

    /** Content uri of the last song in the queue, or null. */
    fun lastQueueUri(): String?

    /** True when repeat mode is off (refilling a repeating queue would change what repeats). */
    fun isRepeatOff(): Boolean

    /** Play [song] alone, as a new queue. */
    fun playSeed(song: Song, queueName: String)

    /** Save [songs] so the queue can resolve them, then append them. */
    suspend fun append(songs: List<Song>)
}

/**
 * Radio and autoplay for YouTube songs, built on Metrolist's flow (`AndroidQueueCoordinator`
 * `playSongRadio` / `bootstrapRecommendations`, ported with the `/next` client in this package):
 * seed `RDAMVM<id>`, take the first page that has songs we have not queued or recommended lately,
 * and keep the continuation so the next refill pulls the following page.
 *
 * [start] begins a radio on a song and keeps it filled. [onTrackChanged] is the autoplay hook: when
 * the queue is nearly finished it appends similar songs, if [autoplayEnabled] or a radio is running.
 */
class YouTubeRadioController(
    private val client: YouTubeRadioClient,
    private val scope: CoroutineScope,
    private val host: YouTubeRadioHost,
    private val autoplayEnabled: () -> Boolean,
    private val classic: Boolean = false,
    private val toast: (String) -> Unit = {},
) {
    private val history = RadioRecommendationHistory()
    private var job: Job? = null

    /** Set while a radio runs: the page token to continue from, and the queue it fills. */
    private var radioContinuation: String? = null
    private var radioActive = false
    private val radioIds = mutableSetOf<String>()

    fun start(song: Song) {
        val videoId = videoIdOf(song.contentUriString) ?: return
        job?.cancel()
        radioActive = true
        radioContinuation = null
        radioIds.clear()
        radioIds += song.id
        host.playSeed(song, "Radio")
        job = scope.launch {
            // The seed is queued asynchronously; refilling before it is there would put the songs first.
            var tries = 0
            while (song.id !in host.queueSongIds() && tries++ < SEED_WAIT_TRIES) delay(SEED_WAIT_MS)
            if (!refill(videoId, fromRadio = true)) toast("Could not start radio")
        }
    }

    /** Call after the player moved to another song. */
    fun onTrackChanged() {
        val uri = host.currentUri()
        val current = uri?.let(::videoIdOf)
        if (current == null) {
            radioActive = false
            return
        }
        if (radioActive && YouTubeIds.songId(current).toString() !in radioIds) radioActive = false
        if (!radioActive && !autoplayEnabled()) return
        if (!host.isRepeatOff()) return
        if (host.upcomingCount() > REFILL_THRESHOLD) return
        if (job?.isActive == true) return
        val seed = host.lastQueueUri()?.let(::videoIdOf) ?: current
        job = scope.launch { refill(seed, fromRadio = radioActive) }
    }

    /** Returns true when songs were appended. */
    private suspend fun refill(seedVideoId: String, fromRadio: Boolean): Boolean {
        return try {
            val queued = host.queueSongIds().toSet()
            val toId: (RadioTrack) -> String = { YouTubeIds.songId(it.id).toString() }
            val filter: (List<RadioTrack>) -> List<RadioTrack> = { songs ->
                buildRadioQueueRecommendations(
                    songs = songs,
                    queuedSongIds = emptySet(),
                    isBlocked = { toId(it) in queued },
                    generatedQueueSourceTitle = if (fromRadio) "Radio" else "Autoplay",
                )
            }
            val resume = if (fromRadio) radioContinuation else null
            val first = if (resume != null) client.continueRadioQueue(resume) else client.startRadioQueue(seedVideoId, classic)
            val page = history.select(
                firstPage = first,
                classic = classic,
                filter = filter,
                isCurrent = { true },
                loadMore = { token -> client.continueRadioQueue(token) },
            )
            if (page == null || page.songs.isEmpty()) {
                // A stale continuation: the next refill starts from a fresh seed.
                if (resume != null) radioContinuation = null
                return false
            }
            history.remember(page.songs)
            if (fromRadio) {
                radioContinuation = page.continuation
                page.songs.forEach { radioIds += toId(it) }
            }
            host.append(page.songs.map { it.toSong() })
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Radio refill failed")
            false
        }
    }

    companion object {
        /** Refill when this many songs or fewer are left after the current one. */
        const val REFILL_THRESHOLD = 2
        private const val SEED_WAIT_TRIES = 20
        private const val SEED_WAIT_MS = 250L

        private const val URI_PREFIX = "youtube://"

        fun videoIdOf(contentUri: String): String? =
            contentUri.takeIf { it.startsWith(URI_PREFIX) }
                ?.removePrefix(URI_PREFIX)?.substringBefore('?')?.takeIf { it.isNotBlank() }
    }
}
