package com.lostf1sh.pixelplayeross.data.soundcloud

import com.lostf1sh.pixelplayeross.data.youtube.YouTubePlaylist

/**
 * SoundCloud playlists travel through the YouTube playlist UI (search card, detail screen, play
 * button) under ids like `sc~user~name`. `YouTubeMusicRepository.fetchPlaylist` asks this bridge
 * first; for any other id it answers null and YouTube carries on. A process-wide hook (set when the
 * repository is created) keeps that upstream class's constructor, and its tests, unchanged.
 */
object SoundCloudPlaylistBridge {
    @Volatile
    var repository: SoundCloudRepository? = null

    /** The playlist for a SoundCloud id, or null when [idOrLink] is not one. */
    suspend fun load(idOrLink: String): Result<YouTubePlaylist>? {
        val url = SoundCloudIds.playlistUrlOfId(idOrLink) ?: return null
        val repo = repository ?: return Result.failure(SoundCloudError.Network())
        return repo.fetchPlaylist(url).map { playlist ->
            YouTubePlaylist(
                id = idOrLink,
                title = playlist.title,
                songs = playlist.tracks.map { it.toSong() }
            )
        }
    }
}
