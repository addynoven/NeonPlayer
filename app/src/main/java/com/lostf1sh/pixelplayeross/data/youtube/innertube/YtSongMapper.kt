package com.lostf1sh.pixelplayeross.data.youtube.innertube

import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.model.SongSource
import com.lostf1sh.pixelplayeross.data.youtube.YouTubeIds
import com.lostf1sh.pixelplayeross.data.model.ArtistRef as LibraryArtistRef

private const val YOUTUBE_GENRE = "YouTube Music"
private const val DEFAULT_ALBUM = "YouTube Music"
private const val UNKNOWN_ARTIST = "Unknown Artist"

/**
 * Turns a parsed YouTube Music song into the [Song] the player already plays, with the same id,
 * path and metadata shape as `YouTubeMusicRepository.mapStreamInfoToSong`, so a song tapped on Home
 * resolves through the existing YouTube playback path and de-duplicates against the library.
 */
fun SongItem.toLibrarySong(): Song {
    val names = artists.map { it.name }.filter { it.isNotBlank() }
    val artistName = names.joinToString(", ").ifBlank { UNKNOWN_ARTIST }
    val primaryName = names.firstOrNull() ?: UNKNOWN_ARTIST
    val albumName = album?.name?.takeIf { it.isNotBlank() } ?: DEFAULT_ALBUM
    val primaryId = YouTubeIds.artistId(primaryName)
    val refs = (names.ifEmpty { listOf(UNKNOWN_ARTIST) }).mapIndexed { index, name ->
        LibraryArtistRef(id = YouTubeIds.artistId(name), name = name, isPrimary = index == 0)
    }
    return Song(
        id = YouTubeIds.songId(id).toString(),
        title = title,
        artist = artistName,
        artistId = primaryId,
        artists = refs,
        album = albumName,
        albumId = YouTubeIds.albumId(albumName),
        albumArtist = primaryName,
        path = "youtube://$id",
        contentUriString = "youtube://$id",
        albumArtUriString = YtArtwork.sized(thumbnail, 544),
        duration = (durationSeconds ?: 0) * 1000L,
        genre = YOUTUBE_GENRE,
        mimeType = "audio/opus",
        bitrate = 160,
        sampleRate = 48000,
        sourceType = SongSource.YOUTUBE
    )
}
