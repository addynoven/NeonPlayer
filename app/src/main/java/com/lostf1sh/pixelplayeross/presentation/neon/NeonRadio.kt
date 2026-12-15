package com.lostf1sh.pixelplayeross.presentation.neon

import android.content.Context
import androidx.lifecycle.viewModelScope
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.youtube.YouTubeMusicRepository
import com.lostf1sh.pixelplayeross.data.youtube.YouTubeRadioController
import com.lostf1sh.pixelplayeross.data.youtube.YouTubeRadioHost
import com.lostf1sh.pixelplayeross.data.youtube.YouTubeRadioSettings
import com.lostf1sh.pixelplayeross.presentation.viewmodel.PlayerViewModel
import androidx.media3.common.Player

/**
 * Entry point for YouTube radio and autoplay. `PlayerViewModel` calls [attach] once and
 * [onTrackChanged] on every song change (two hook lines); the song menu calls [start].
 */
object NeonRadio {
    @Volatile
    private var controller: YouTubeRadioController? = null

    fun attach(vm: PlayerViewModel, repository: YouTubeMusicRepository, context: Context) {
        YouTubeRadioSettings.init(context)
        controller = YouTubeRadioController(
            client = repository.radioClient,
            scope = vm.viewModelScope,
            host = PlayerHost(vm, repository),
            autoplayEnabled = { YouTubeRadioSettings.autoplay.value },
            toast = vm::sendToast,
        )
    }

    fun start(song: Song) {
        controller?.start(song)
    }

    fun onTrackChanged() {
        controller?.onTrackChanged()
    }

    private class PlayerHost(
        private val vm: PlayerViewModel,
        private val repository: YouTubeMusicRepository,
    ) : YouTubeRadioHost {
        private fun queue() = vm.playerUiState.value.currentPlaybackQueue

        override fun queueSongIds(): List<String> = queue().map { it.id }

        override fun upcomingCount(): Int {
            val q = queue()
            val currentId = vm.stablePlayerState.value.currentSong?.id ?: return 0
            val index = q.indexOfLast { it.id == currentId }
            return if (index < 0) 0 else q.size - 1 - index
        }

        override fun currentUri(): String? = vm.stablePlayerState.value.currentSong?.contentUriString

        override fun lastQueueUri(): String? =
            queue().lastOrNull { it.contentUriString.startsWith("youtube://") }?.contentUriString

        override fun isRepeatOff(): Boolean = vm.stablePlayerState.value.repeatMode == Player.REPEAT_MODE_OFF

        override fun playSeed(song: Song, queueName: String) {
            vm.playSongs(listOf(song), song, queueName)
        }

        override suspend fun append(songs: List<Song>) {
            repository.saveSongsToLibrary(songs)
            songs.forEach(vm::addSongToQueue)
        }
    }
}
