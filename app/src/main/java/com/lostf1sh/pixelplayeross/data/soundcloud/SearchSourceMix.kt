package com.lostf1sh.pixelplayeross.data.soundcloud

import com.lostf1sh.pixelplayeross.data.model.SearchResultItem
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.model.SongSource
import com.lostf1sh.pixelplayeross.data.youtube.YouTubePlaylistSummary
import java.util.Random

/** The latest online answers, kept raw so library rows from the same sources can join the mix. */
data class RemoteSearchHits(
    val query: String,
    val youTubeSongs: List<Song>,
    val soundCloudSongs: List<Song>,
    val youTubePlaylists: List<YouTubePlaylistSummary>,
    val soundCloudPlaylists: List<YouTubePlaylistSummary>
)

/**
 * How online results from SoundCloud and YouTube are mixed in search.
 *
 * Only songs and playlists have a counterpart on both sources. The app has no online album or
 * artist search for YouTube, and SoundCloud albums are playlists (they appear under Playlists), so
 * the Albums and Artists chips list library results only.
 */
object SearchSourceMix {
    const val MAX_RUN = 3

    /**
     * Merges two ranked lists: [primary] always supplies the first item, then runs of 1 to [maxRun]
     * items alternate primary, secondary, primary, ... Each list keeps its own order. A run is never
     * as long as the previous one (so no 3-3-3 or 2-2-2 rhythm), and no list appears more than
     * [maxRun] times in a row while both have items. Run lengths come from a generator seeded by
     * [seed], so the same query always gives the same list. When one list is empty or runs out the
     * other fills the rest.
     */
    fun <T> interleave(primary: List<T>, secondary: List<T>, seed: String, maxRun: Int = MAX_RUN): List<T> {
        if (primary.isEmpty()) return secondary
        if (secondary.isEmpty()) return primary
        val random = Random(seed.hashCode().toLong())
        val result = ArrayList<T>(primary.size + secondary.size)
        var i = 0
        var j = 0
        var takePrimary = true
        var previousRun = 0
        while (i < primary.size && j < secondary.size) {
            val run = if (previousRun == 0) {
                1 + random.nextInt(maxRun)
            } else {
                // Uniform over 1..maxRun except previousRun.
                val pick = 1 + random.nextInt(maxRun - 1)
                if (pick >= previousRun) pick + 1 else pick
            }
            previousRun = run
            if (takePrimary) {
                val end = minOf(primary.size, i + run)
                while (i < end) result += primary[i++]
            } else {
                val end = minOf(secondary.size, j + run)
                while (j < end) result += secondary[j++]
            }
            takePrimary = !takePrimary
        }
        while (i < primary.size) result += primary[i++]
        while (j < secondary.size) result += secondary[j++]
        return result
    }

    /** Online songs then playlists, SoundCloud first in each. */
    fun mix(hits: RemoteSearchHits): List<SearchResultItem> =
        mixSongs(hits.query, hits.soundCloudSongs, hits.youTubeSongs).map { SearchResultItem.SongItem(it) } +
            mixPlaylists(hits).map { SearchResultItem.YouTubePlaylistItem(it) }

    private fun mixSongs(query: String, soundCloud: List<Song>, youTube: List<Song>): List<Song> =
        interleave(soundCloud.distinctBy { it.id }, youTube.distinctBy { it.id }, seed = query)

    private fun mixPlaylists(hits: RemoteSearchHits): List<YouTubePlaylistSummary> =
        interleave(hits.soundCloudPlaylists, hits.youTubePlaylists, seed = hits.query + "#playlists")

    /**
     * The list search shows: library rows first, then the online mix. Library songs that came from
     * YouTube or SoundCloud (saved when played or imported) join their source's side of the mix
     * instead of leading the list, otherwise a library full of YouTube rows would put YouTube first.
     * With no online hits the library list is returned as is.
     */
    fun combine(
        local: List<SearchResultItem>,
        online: List<SearchResultItem>,
        hits: RemoteSearchHits?
    ): List<SearchResultItem> {
        if (hits == null || online.isEmpty()) return local + online
        fun cloud(source: SongSource) = local
            .filterIsInstance<SearchResultItem.SongItem>()
            .map { it.song }
            .filter { it.sourceType == source }
        val libraryYouTube = cloud(SongSource.YOUTUBE)
        val librarySoundCloud = cloud(SongSource.SOUNDCLOUD)
        val rest = local.filterNot {
            it is SearchResultItem.SongItem &&
                (it.song.sourceType == SongSource.YOUTUBE || it.song.sourceType == SongSource.SOUNDCLOUD)
        }
        val songs = mixSongs(
            hits.query,
            librarySoundCloud + hits.soundCloudSongs,
            libraryYouTube + hits.youTubeSongs
        )
        return rest + songs.map { SearchResultItem.SongItem(it) } +
            mixPlaylists(hits).map { SearchResultItem.YouTubePlaylistItem(it) }
    }
}
