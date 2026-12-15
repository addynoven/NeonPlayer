package com.lostf1sh.pixelplayeross.data.playlist

import com.lostf1sh.pixelplayeross.data.spotify.SpotifyPlaylistParser
import com.lostf1sh.pixelplayeross.data.youtube.extractYouTubePlaylistId

/**
 * Decides which service a pasted playlist link belongs to, so the import dialog does not need a
 * source picker. Pure: no Android types, so it runs under plain JVM unit tests.
 *
 * It reuses the existing id parsers and adds only the routing: a Spotify link or URI goes to the
 * Spotify parser, a youtube.com / youtu.be link goes to the YouTube parser, and a bare id is
 * tried as Spotify (22 base62 characters) and then as YouTube. Any other website, or a link
 * with no playlist id in it, returns null.
 */
object PlaylistLinkDetector {

    /** Returns the source for [input], or null when it is not a YouTube or Spotify playlist. */
    fun detect(input: String): PlaylistImportSource? {
        val text = input.trim()
        if (text.isEmpty()) return null
        return when {
            text.contains("soundcloud.com", ignoreCase = true) -> // NEON:
                PlaylistImportSource.SOUNDCLOUD.takeIf { com.lostf1sh.pixelplayeross.data.soundcloud.SoundCloudIds.isImportableLink(text) }
            text.contains("spotify", ignoreCase = true) -> spotify(text)
            text.contains("youtube.com", ignoreCase = true) ||
                text.contains("youtu.be", ignoreCase = true) -> youtube(text)
            // Some other website, or a path or query with no YouTube host: not ours to guess at.
            text.any { it == '/' || it == '?' || it == '=' || it == '.' || it == ':' } -> null
            // Plain text: a bare Spotify id, or a bare YouTube playlist id (PL..., VL..., OLAK5uy_...).
            else -> spotify(text) ?: youtube(text)
        }
    }

    private fun spotify(text: String): PlaylistImportSource? =
        SpotifyPlaylistParser.extractPlaylistId(text)?.let { PlaylistImportSource.SPOTIFY }

    private fun youtube(text: String): PlaylistImportSource? =
        extractYouTubePlaylistId(text)?.let { PlaylistImportSource.YOUTUBE }
}
