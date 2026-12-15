package com.lostf1sh.pixelplayeross.data.soundcloud

import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.model.SearchResultItem
import com.lostf1sh.pixelplayeross.data.youtube.YouTubePlaylistSummary
import java.util.Random

/** Which remote source(s) search shows. Library results are always shown. */
enum class SearchSourceFilter { ALL, YOUTUBE, SOUNDCLOUD }

/** The latest remote answers, kept raw so a source-filter change can re-mix without a new search. */
data class RemoteSearchHits(
    val query: String,
    val youTubeSongs: List<Song>,
    val soundCloudSongs: List<Song>,
    val youTubePlaylists: List<YouTubePlaylistSummary>,
    val soundCloudPlaylists: List<YouTubePlaylistSummary>
)

object SearchSourceMix {
    const val MAX_RUN = 3

    /**
     * Merges two ranked lists into one by alternating runs of 1 to [maxRun] items. Each source keeps
     * its own order. Run lengths and which source starts come from a generator seeded by [seed], so
     * the same query always gives the same list (no reshuffle on recomposition) while different
     * queries get different rhythms. While both lists have items no source appears more than
     * [maxRun] times in a row; when one runs out the other fills the rest.
     */
    fun <T> interleave(first: List<T>, second: List<T>, seed: String, maxRun: Int = MAX_RUN): List<T> {
        if (first.isEmpty()) return second
        if (second.isEmpty()) return first
        val random = Random(seed.hashCode().toLong())
        val result = ArrayList<T>(first.size + second.size)
        var i = 0
        var j = 0
        var takeFirst = random.nextBoolean()
        while (i < first.size && j < second.size) {
            val run = 1 + random.nextInt(maxRun)
            if (takeFirst) {
                val end = minOf(first.size, i + run)
                while (i < end) result += first[i++]
            } else {
                val end = minOf(second.size, j + run)
                while (j < end) result += second[j++]
            }
            takeFirst = !takeFirst
        }
        while (i < first.size) result += first[i++]
        while (j < second.size) result += second[j++]
        return result
    }

    /** Songs then playlists, each interleaved across YouTube and SoundCloud, honouring [filter]. */
    fun mix(hits: RemoteSearchHits, filter: SearchSourceFilter): List<SearchResultItem> {
        val useYouTube = filter != SearchSourceFilter.SOUNDCLOUD
        val useSoundCloud = filter != SearchSourceFilter.YOUTUBE
        val songs = interleave(
            if (useYouTube) hits.youTubeSongs else emptyList(),
            if (useSoundCloud) hits.soundCloudSongs else emptyList(),
            seed = hits.query
        )
        val playlists = interleave(
            if (useYouTube) hits.youTubePlaylists else emptyList(),
            if (useSoundCloud) hits.soundCloudPlaylists else emptyList(),
            seed = hits.query + "#playlists"
        )
        return songs.map { SearchResultItem.SongItem(it) } +
            playlists.map { SearchResultItem.YouTubePlaylistItem(it) }
    }
}
