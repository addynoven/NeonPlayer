/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * Ported from Metrolist (GPL-3.0): shared/src/commonMain/kotlin/com/metrolist/shared/scrobble/ScrobbleManager.kt
 * (now-playing, threshold, submit, retry-with-backoff). Fed by NeonPlayer's `ScrobbleManager` hooks,
 * the same way the ListenBrainz path is.
 */
package com.lostf1sh.pixelplayeross.data.lastfm

import android.content.Context
import android.os.SystemClock
import com.lostf1sh.pixelplayeross.data.database.MusicDao
import com.lostf1sh.pixelplayeross.data.neon.IncognitoGate
import com.lostf1sh.pixelplayeross.di.AppScope
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

sealed interface LastFmConnectState {
    data object Idle : LastFmConnectState
    data object Connecting : LastFmConnectState
    data object Success : LastFmConnectState
    data class Failed(val reason: LastFmLoginFailure) : LastFmConnectState
}

@Singleton
class LastFmScrobbler @Inject constructor(
    private val api: LastFmApi,
    private val accountStore: LastFmAccountStore,
    private val musicDao: MusicDao,
    @ApplicationContext context: Context,
    @AppScope private val scope: CoroutineScope,
) {
    private val queue = PendingScrobbleQueue(File(context.filesDir, "neon_lastfm_pending.json"))
    private val flushMutex = Mutex()
    private var retryJob: Job? = null
    private var lastPlayingNowSongId: String? = null
    private var lastPlayingNowRealtimeMs = 0L

    private val _connectState = MutableStateFlow<LastFmConnectState>(LastFmConnectState.Idle)
    val connectState: StateFlow<LastFmConnectState> = _connectState.asStateFlow()

    private val _pendingCount = MutableStateFlow(queue.count())
    val pendingCount: StateFlow<Int> = _pendingCount.asStateFlow()

    val accountState get() = accountStore.state
    val isConfigured: Boolean get() = api.isConfigured

    init {
        // Flush scrobbles left queued by a previous process (e.g. killed while offline).
        if (accountStore.session() != null && queue.count() > 0) scheduleFlush(delayMs = STARTUP_FLUSH_DELAY_MS)
    }

    fun connect(username: String, password: String) {
        if (_connectState.value == LastFmConnectState.Connecting) return
        _connectState.value = LastFmConnectState.Connecting
        scope.launch {
            api.getMobileSession(username.trim(), password).fold(
                onSuccess = { auth ->
                    accountStore.save(auth.session!!)
                    _connectState.value = LastFmConnectState.Success
                    if (queue.count() > 0) scheduleFlush()
                },
                onFailure = {
                    Timber.w(it, "Last.fm login failed")
                    _connectState.value = LastFmConnectState.Failed(it.lastFmLoginFailure())
                },
            )
        }
    }

    fun resetConnectState() {
        _connectState.value = LastFmConnectState.Idle
    }

    fun disconnect() {
        retryJob?.cancel()
        accountStore.clear()
        queue.clear()
        _pendingCount.value = 0
        _connectState.value = LastFmConnectState.Idle
    }

    fun onPlayingNow(songId: String) {
        if (!IncognitoGate.canRecord()) return
        val session = accountStore.usableSession() ?: return
        val now = SystemClock.elapsedRealtime()
        synchronized(this) {
            if (songId == lastPlayingNowSongId && now - lastPlayingNowRealtimeMs < PLAYING_NOW_DEBOUNCE_MS) return
            lastPlayingNowSongId = songId
            lastPlayingNowRealtimeMs = now
        }
        scope.launch {
            runCatching {
                val song = resolveSong(songId) ?: return@launch
                val result = api.updateNowPlaying(
                    session = session,
                    artist = song.artistName,
                    track = song.title,
                    album = song.albumName.takeIf { it.isNotBlank() },
                    albumArtist = song.albumArtist?.takeIf { it.isNotBlank() },
                    durationSec = song.duration.takeIf { it > 0 }?.div(1000),
                )
                if (isExpiredSession(result.exceptionOrNull())) accountStore.markExpired()
            }.onFailure { Timber.d(it, "Last.fm now-playing failed for song=%s", songId) }
        }
    }

    fun onSessionFinalized(songId: String, startedAtEpochMs: Long, listenedMs: Long, trackDurationMs: Long) {
        if (!IncognitoGate.canRecord()) return
        if (accountStore.session() == null) return
        if (!LastFmScrobbleRules.meetsThreshold(listenedMs, trackDurationMs)) return
        scope.launch {
            runCatching {
                val song = resolveSong(songId) ?: return@launch
                val account = accountStore.userName() ?: return@launch
                val timestampSec = startedAtEpochMs / 1000
                queue.enqueue(
                    PendingScrobble(
                        id = "$timestampSec:${(song.artistName + "\u0000" + song.title).hashCode()}",
                        account = account,
                        track = song.title,
                        artist = song.artistName,
                        album = song.albumName.takeIf { it.isNotBlank() },
                        albumArtist = song.albumArtist?.takeIf { it.isNotBlank() },
                        durationSec = song.duration.takeIf { it > 0 }?.div(1000),
                        timestampSec = timestampSec,
                    )
                )
                _pendingCount.value = queue.count()
                // While the session is known-expired, scrobbles keep queueing and wait for sign-in.
                if (accountStore.usableSession() != null) scheduleFlush()
            }.onFailure { Timber.e(it, "Failed to enqueue Last.fm scrobble for song=%s", songId) }
        }
    }

    private suspend fun resolveSong(songId: String) = songId.toLongOrNull()
        ?.let { musicDao.getSongByIdOnce(it) }
        ?.takeIf { it.title.isNotBlank() && it.artistName.isNotBlank() }

    private fun scheduleFlush(delayMs: Long = 0L) {
        retryJob?.cancel()
        retryJob = scope.launch {
            if (delayMs > 0) delay(delayMs)
            var next: Long? = flush()
            while (next != null) {
                delay(next)
                next = flush()
            }
        }
    }

    /** Sends every due scrobble. Returns when to run again, or null when nothing is left to retry. */
    private suspend fun flush(): Long? = flushMutex.withLock {
        val session = accountStore.usableSession() ?: return@withLock null
        val account = accountStore.userName() ?: return@withLock null
        var blocked = false
        val now = System.currentTimeMillis()
        for (pending in queue.all()) {
            if (pending.account != account) {
                queue.remove(pending.id)
                continue
            }
            if (blocked || pending.nextAttemptAtMs > now) continue
            val result = api.scrobble(
                session, pending.artist, pending.track, pending.timestampSec,
                pending.album, pending.albumArtist, pending.durationSec,
            )
            val failure = result.exceptionOrNull()
            val apiFailure = failure as? ScrobbleApiException
            when {
                failure == null -> {
                    queue.remove(pending.id)
                    delay(1_000)
                }
                isExpiredSession(failure) -> {
                    accountStore.markExpired()
                    blocked = true
                }
                apiFailure?.disposition == ScrobbleFailureDisposition.AUTHENTICATION ||
                    apiFailure?.disposition == ScrobbleFailureDisposition.PERMANENT -> queue.remove(pending.id)
                else -> {
                    val attempts = pending.attemptCount + 1
                    queue.replaceIfUnchanged(
                        pending,
                        pending.copy(
                            attemptCount = attempts,
                            nextAttemptAtMs = LastFmScrobbleRules.nextAttemptAt(
                                System.currentTimeMillis(), attempts, apiFailure?.retryAfterMs, pending.id.hashCode(),
                            ),
                        ),
                    )
                    blocked = true
                }
            }
        }
        _pendingCount.value = queue.count()
        if (accountStore.usableSession() == null) return@withLock null
        val nowAfter = System.currentTimeMillis()
        queue.all().minOfOrNull { (it.nextAttemptAtMs - nowAfter).coerceAtLeast(LastFmScrobbleRules.BASE_RETRY_MS) }
    }

    // Error 9 means the stored session no longer matches the API key; only signing in again fixes it.
    private fun isExpiredSession(failure: Throwable?) = (failure as? ScrobbleApiException)?.apiErrorCode == 9

    private companion object {
        const val PLAYING_NOW_DEBOUNCE_MS = 30_000L
        const val STARTUP_FLUSH_DELAY_MS = 5_000L
    }
}
