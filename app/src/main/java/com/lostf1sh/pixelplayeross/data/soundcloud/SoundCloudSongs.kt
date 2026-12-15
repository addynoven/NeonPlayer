package com.lostf1sh.pixelplayeross.data.soundcloud

import com.lostf1sh.pixelplayeross.data.database.AlbumEntity
import com.lostf1sh.pixelplayeross.data.database.ArtistEntity
import com.lostf1sh.pixelplayeross.data.database.MusicDao
import com.lostf1sh.pixelplayeross.data.database.SongEntity
import com.lostf1sh.pixelplayeross.data.database.SourceType
import com.lostf1sh.pixelplayeross.data.model.ArtistRef
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.model.SongSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

internal const val SOUNDCLOUD_ALBUM = "SoundCloud"
internal const val SOUNDCLOUD_PARENT_DIRECTORY = "/Cloud/SoundCloud"

/** The queue/library shape of a track. `Song.id` is the stringified synthetic id, as for YouTube. */
fun SoundCloudTrack.toSong(): Song {
    val artistId = SoundCloudIds.artistId(artist)
    return Song(
        id = songId.toString(),
        title = title,
        artist = artist,
        artistId = artistId,
        artists = listOf(ArtistRef(id = artistId, name = artist, isPrimary = true)),
        album = SOUNDCLOUD_ALBUM,
        albumId = SoundCloudIds.albumId(SOUNDCLOUD_ALBUM),
        albumArtist = artist,
        path = playbackUri,
        contentUriString = playbackUri,
        albumArtUriString = thumbnailUrl,
        duration = durationMs,
        genre = SOUNDCLOUD_ALBUM,
        mimeType = SOUNDCLOUD_HLS_MIME_TYPE, // makes ExoPlayer pick the HLS source
        bitrate = 128,
        sampleRate = 44100,
        sourceType = SongSource.SOUNDCLOUD
    )
}

/**
 * Saves SoundCloud songs as library rows (with the parent artist and album rows the foreign keys
 * need), the same approach as `YouTubeMusicRepository.saveSongsToLibrary`. Rows are stored under
 * [SoundCloudIds.songRowId] so the id equals the one a playlist stores for the song.
 */
@Singleton
class SoundCloudLibrary @Inject constructor(private val musicDao: MusicDao) {

    suspend fun saveSongs(songs: List<Song>): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val now = System.currentTimeMillis()
            val entities = songs.map { song ->
                SongEntity(
                    id = SoundCloudIds.songRowId(song.id),
                    title = song.title,
                    artistId = SoundCloudIds.artistId(song.artist),
                    artistName = song.artist,
                    albumId = SoundCloudIds.albumId(song.album),
                    albumName = song.album,
                    albumArtist = song.albumArtist ?: song.artist,
                    filePath = song.contentUriString,
                    parentDirectoryPath = SOUNDCLOUD_PARENT_DIRECTORY,
                    contentUriString = song.contentUriString,
                    albumArtUriString = song.albumArtUriString,
                    duration = song.duration,
                    genre = SOUNDCLOUD_ALBUM,
                    trackNumber = 0,
                    year = 0,
                    dateAdded = now,
                    mimeType = SOUNDCLOUD_HLS_MIME_TYPE,
                    sourceType = SourceType.SOUNDCLOUD
                )
            }
            val artists = songs.distinctBy { it.artist }.map {
                ArtistEntity(id = SoundCloudIds.artistId(it.artist), name = it.artist, trackCount = 0)
            }
            val albums = songs.distinctBy { it.album }.map {
                AlbumEntity(
                    id = SoundCloudIds.albumId(it.album),
                    title = it.album,
                    artistName = it.artist,
                    artistId = SoundCloudIds.artistId(it.artist),
                    albumArtUriString = it.albumArtUriString,
                    songCount = 0,
                    dateAdded = now,
                    year = 0,
                    albumArtist = it.albumArtist ?: it.artist
                )
            }
            musicDao.insertMusicData(entities, albums, artists)
            Result.success(Unit)
        } catch (e: Exception) {
            Timber.e(e, "Failed to save SoundCloud songs to library")
            Result.failure(e)
        }
    }
}

/** Search results as queue-ready songs; a failed search is an empty list (YouTube still answers). */
suspend fun searchSoundCloudSongs(repository: SoundCloudRepository, query: String): List<Song> =
    repository.searchTracks(query).getOrElse { emptyList() }.map { it.toSong() }

/** Playlist search hits in the card shape the search screen already draws. */
suspend fun searchSoundCloudPlaylists(
    repository: SoundCloudRepository,
    query: String
): List<com.lostf1sh.pixelplayeross.data.youtube.YouTubePlaylistSummary> =
    repository.searchPlaylists(query).getOrElse { emptyList() }.map {
        com.lostf1sh.pixelplayeross.data.youtube.YouTubePlaylistSummary(
            id = it.id,
            title = it.title,
            uploader = it.uploader,
            trackCount = it.trackCount,
            thumbnailUrl = it.thumbnailUrl
        )
    }
