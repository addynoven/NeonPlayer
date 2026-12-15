package com.lostf1sh.pixelplayeross.data.youtube

import com.lostf1sh.pixelplayeross.data.model.ArtistRef
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.model.SongSource

/** The [Song] a radio track plays as: same shape as every other YouTube song (`youtube://<videoId>`). */
internal fun RadioTrack.toSong(): Song {
    val artistName = artists.joinToString(", ") { it.name }.ifBlank { "Unknown Artist" }
    val albumName = album?.takeIf { it.isNotBlank() } ?: "YouTube Music"
    // Same id the library save uses (it hashes the whole artist string).
    val primaryId = YouTubeIds.artistId(artistName)
    return Song(
        id = YouTubeIds.songId(id).toString(),
        title = title,
        artist = artistName,
        artistId = primaryId,
        artists = listOf(ArtistRef(id = primaryId, name = artistName, isPrimary = true)),
        album = albumName,
        albumId = YouTubeIds.albumId(albumName),
        albumArtist = artistName,
        path = "youtube://$id",
        contentUriString = "youtube://$id",
        albumArtUriString = thumbnail,
        duration = (durationSec ?: 0L) * 1000L,
        genre = "YouTube Music",
        mimeType = "audio/opus",
        bitrate = 160,
        sampleRate = 48000,
        sourceType = SongSource.YOUTUBE
    )
}
