package com.lostf1sh.pixelplayeross.data.resume

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.lostf1sh.pixelplayeross.data.neon.IncognitoGate
import com.lostf1sh.pixelplayeross.data.neon.NeonSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Saves the playback position every [ResumePolicy.SAVE_INTERVAL_MS] while playing and on
 * pause, and seeks back to it when the song starts again. Driven by two hook calls in
 * `MusicService`'s player listener. Saving stops in incognito mode or when the setting is off.
 */
@Singleton
class ResumeTracker @Inject constructor(
    private val dao: SongResumeDao,
    private val discord: com.lostf1sh.pixelplayeross.data.discord.DiscordPresenceController
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var saveJob: Job? = null
    private var lastMediaId: String? = null

    private fun canSave() = NeonSettings.rememberPosition.value && IncognitoGate.canRecord()

    fun onIsPlayingChanged(isPlaying: Boolean, player: Player) {
        discord.onPlayerState(player) // NEON: Discord presence rides the same player hooks
        saveJob?.cancel()
        saveJob = null
        if (!isPlaying) {
            save(player)
            return
        }
        saveJob = scope.launch {
            while (true) {
                delay(ResumePolicy.SAVE_INTERVAL_MS)
                save(player)
            }
        }
    }

    /** The session switched to another player (crossfade): follow it without seeking. */
    fun rebind(player: Player) {
        lastMediaId = player.currentMediaItem?.mediaId?.takeIf { it.isNotBlank() }
        onIsPlayingChanged(player.isPlaying, player)
    }

    fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int, player: Player) {
        val previous = lastMediaId
        val current = mediaItem?.mediaId?.takeIf { it.isNotBlank() }
        lastMediaId = current
        discord.onPlayerState(player) // NEON: Discord presence
        // A song that played to its end starts from the top next time.
        if (previous != null && reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
            scope.launch { runCatching { dao.delete(previous) } }
        }
        if (current == null || reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) return
        if (!NeonSettings.rememberPosition.value) return
        scope.launch {
            val saved = runCatching { dao.get(current) }.getOrNull() ?: return@launch
            val target = ResumePolicy.resumePosition(saved.positionMs, saved.durationMs) ?: return@launch
            // Skip if the song changed meanwhile or the user already moved within it.
            if (player.currentMediaItem?.mediaId != current || player.currentPosition > 3_000L) return@launch
            Timber.d("Resuming %s at %d ms", current, target)
            player.seekTo(target)
        }
    }

    private fun save(player: Player) {
        if (!canSave()) return
        val id = player.currentMediaItem?.mediaId?.takeIf { it.isNotBlank() } ?: return
        val position = player.currentPosition
        val duration = player.duration
        if (duration <= 0L || position < 0L) return
        scope.launch {
            runCatching {
                dao.upsert(SongResumeEntity(id, position, duration, System.currentTimeMillis()))
            }.onFailure { Timber.w(it, "Could not save resume position") }
        }
    }
}
