package com.lostf1sh.pixelplayeross.data.playlist

import com.lostf1sh.pixelplayeross.data.model.ArtistRef
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.model.SongSource
import com.lostf1sh.pixelplayeross.data.spotify.SpotifyPlaylistTrack
import com.lostf1sh.pixelplayeross.data.youtube.YouTubeIds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import javax.inject.Inject
import javax.inject.Singleton

/**
 * YouTube Music search for the Spotify importer. Asks the SONGS filter first (auto-generated
 * "- Topic" audio, the best match for catalog tracks) and only adds the VIDEOS filter when the
 * songs did not already hold a HIGH confidence match, so most tracks cost one request.
 * Results are merged and de-duplicated by video id, songs first.
 */
@Singleton
class YouTubeTrackSearchSource @Inject constructor() : TrackSearchSource {

    override val name: String = "YouTube"

    override suspend fun search(query: String, track: SpotifyPlaylistTrack): List<MatchCandidate> {
        if (query.isBlank()) return emptyList()
        val songs = searchFiltered(query, YoutubeSearchQueryHandlerFactory.MUSIC_SONGS)
        val firstBest = SpotifyTrackMatcher.best(track, songs)
        if (firstBest?.score?.confidence == MatchConfidence.HIGH) return songs
        val videos = searchFiltered(query, YoutubeSearchQueryHandlerFactory.MUSIC_VIDEOS)
        return mergeByIdKeepingOrder(songs, videos)
    }

    private suspend fun searchFiltered(query: String, filter: String): List<MatchCandidate> =
        withContext(Dispatchers.IO) {
            val handler = ServiceList.YouTube.searchQHFactory.fromQuery(query, listOf(filter), "")
            SearchInfo.getInfo(ServiceList.YouTube, handler).relatedItems
                .filterIsInstance<StreamInfoItem>()
                .map(::toCandidate)
        }

    private fun toCandidate(item: StreamInfoItem): MatchCandidate {
        val videoId = item.url.substringAfter("v=").substringBefore("&")
        val artistName = item.uploaderName ?: "Unknown Artist"
        val albumName = "YouTube Music"
        val artistId = YouTubeIds.artistId(artistName)
        val albumId = YouTubeIds.albumId(albumName)
        val song = Song(
            id = YouTubeIds.songId(videoId).toString(),
            title = item.name ?: "Unknown Title",
            artist = artistName,
            artistId = artistId,
            artists = listOf(ArtistRef(id = artistId, name = artistName, isPrimary = true)),
            album = albumName,
            albumId = albumId,
            albumArtist = artistName,
            path = "youtube://$videoId",
            contentUriString = "youtube://$videoId",
            albumArtUriString = item.thumbnails.firstOrNull()?.url,
            duration = item.duration * 1000L,
            genre = "YouTube Music",
            mimeType = "audio/opus",
            bitrate = 160,
            sampleRate = 48000,
            sourceType = SongSource.YOUTUBE
        )
        return MatchCandidate(
            id = videoId,
            title = song.title,
            channel = artistName,
            durationMs = song.duration,
            sourceName = name,
            song = song
        )
    }

    companion object {
        /** Concatenates lists, dropping later candidates whose id was already seen. */
        fun mergeByIdKeepingOrder(vararg lists: List<MatchCandidate>): List<MatchCandidate> =
            lists.asList().flatten().distinctBy { it.id }
    }
}
