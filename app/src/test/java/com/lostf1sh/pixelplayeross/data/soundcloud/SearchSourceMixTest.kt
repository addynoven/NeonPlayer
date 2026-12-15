package com.lostf1sh.pixelplayeross.data.soundcloud

import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.model.SearchResultItem
import com.lostf1sh.pixelplayeross.data.youtube.YouTubePlaylistSummary
import org.junit.jupiter.api.Test

class SearchSourceMixTest {
    private val yt = (1..12).map { "yt$it" }
    private val sc = (1..12).map { "sc$it" }

    private fun maxRun(list: List<String>): Int {
        var best = 0
        var run = 0
        var last = ""
        for (item in list) {
            val source = item.take(2)
            run = if (source == last) run + 1 else 1
            last = source
            if (run > best) best = run
        }
        return best
    }

    @Test
    fun `sources alternate with runs of at most three while both have items`() {
        listOf("night", "flume", "lofi beats", "a", "the weeknd").forEach { query ->
            val mixed = SearchSourceMix.interleave(yt, sc, query)
            assertThat(mixed).hasSize(24)
            assertThat(maxRun(mixed)).isAtMost(3)
            // Both sources appear in the first six rows: no "all YouTube first".
            assertThat(mixed.take(6).map { it.take(2) }.toSet()).containsExactly("yt", "sc")
        }
    }

    @Test
    fun `each source keeps its own order`() {
        val mixed = SearchSourceMix.interleave(yt, sc, "q")
        assertThat(mixed.filter { it.startsWith("yt") }).containsExactlyElementsIn(yt).inOrder()
        assertThat(mixed.filter { it.startsWith("sc") }).containsExactlyElementsIn(sc).inOrder()
    }

    @Test
    fun `run lengths vary between queries and within one list`() {
        val lists = listOf("a", "b", "c", "d", "e", "f").map { SearchSourceMix.interleave(yt, sc, it) }
        assertThat(lists.toSet().size).isGreaterThan(1)
        val runs = mutableListOf<Int>()
        var run = 0
        var last = ""
        for (item in SearchSourceMix.interleave(yt, sc, "variety")) {
            if (item.take(2) == last) run++ else { if (run > 0) runs += run; run = 1 }
            last = item.take(2)
        }
        assertThat(runs.toSet().size).isGreaterThan(1)
    }

    @Test
    fun `same query gives the same list every time`() {
        val first = SearchSourceMix.interleave(yt, sc, "flume")
        repeat(5) { assertThat(SearchSourceMix.interleave(yt, sc, "flume")).isEqualTo(first) }
    }

    @Test
    fun `an empty or exhausted source lets the other fill the rest`() {
        assertThat(SearchSourceMix.interleave(yt, emptyList(), "q")).isEqualTo(yt)
        assertThat(SearchSourceMix.interleave(emptyList(), sc, "q")).isEqualTo(sc)
        assertThat(SearchSourceMix.interleave(emptyList<String>(), emptyList(), "q")).isEmpty()
        val mixed = SearchSourceMix.interleave(listOf("yt1"), sc, "q")
        assertThat(mixed).hasSize(13)
        assertThat(mixed.filter { it.startsWith("sc") }).containsExactlyElementsIn(sc).inOrder()
    }

    private fun playlist(id: String) = YouTubePlaylistSummary(id, id, null, null, null)

    @Test
    fun `mix honours the source filter and keeps songs before playlists`() {
        val hits = RemoteSearchHits(
            query = "q",
            youTubeSongs = listOf(song("1")),
            soundCloudSongs = listOf(song("2")),
            youTubePlaylists = listOf(playlist("PLyt")),
            soundCloudPlaylists = listOf(playlist("sc~u~p"))
        )
        val all = SearchSourceMix.mix(hits, SearchSourceFilter.ALL)
        assertThat(all.take(2).all { it is SearchResultItem.SongItem }).isTrue()
        assertThat(all.drop(2).all { it is SearchResultItem.YouTubePlaylistItem }).isTrue()
        assertThat(all).hasSize(4)

        val onlyYt = SearchSourceMix.mix(hits, SearchSourceFilter.YOUTUBE)
        assertThat(onlyYt).containsExactly(
            SearchResultItem.SongItem(song("1")), SearchResultItem.YouTubePlaylistItem(playlist("PLyt"))
        ).inOrder()
        val onlySc = SearchSourceMix.mix(hits, SearchSourceFilter.SOUNDCLOUD)
        assertThat(onlySc).containsExactly(
            SearchResultItem.SongItem(song("2")), SearchResultItem.YouTubePlaylistItem(playlist("sc~u~p"))
        ).inOrder()
    }

    private fun song(id: String) = com.lostf1sh.pixelplayeross.data.model.Song(
        id = id, title = id, artist = "a", artistId = 1L, album = "b", albumId = 1L,
        path = "/p/$id", contentUriString = "u$id", albumArtUriString = null, duration = 1L,
        mimeType = "audio/mpeg", bitrate = 128, sampleRate = 44_100
    )
}
