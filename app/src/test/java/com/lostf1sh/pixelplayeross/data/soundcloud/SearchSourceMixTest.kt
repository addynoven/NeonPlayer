package com.lostf1sh.pixelplayeross.data.soundcloud

import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.model.SearchResultItem
import com.lostf1sh.pixelplayeross.data.model.SongSource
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

    private fun runs(list: List<String>): List<Int> {
        val out = mutableListOf<Int>()
        var run = 0
        var last = ""
        for (item in list) {
            if (item.take(2) == last) run++ else { if (run > 0) out += run; run = 1 }
            last = item.take(2)
        }
        out += run
        return out
    }

    @Test
    fun `soundcloud is always first then runs alternate with at most three in a row`() {
        listOf("night", "flume", "lofi beats", "a", "the weeknd", "x", "").forEach { query ->
            val mixed = SearchSourceMix.interleave(sc, yt, query)
            assertThat(mixed).hasSize(24)
            assertThat(mixed.first()).startsWith("sc")
            // The cap holds while both sources still have items: up to the moment one is used up.
            // After that the other source legitimately fills the rest of the list.
            val exhausted = minOf(mixed.indexOfLast { it.startsWith("sc") }, mixed.indexOfLast { it.startsWith("yt") })
            assertThat(maxRun(mixed.take(exhausted + 1))).isAtMost(3)
            // Both sources show up near the top: no "all of one source first".
            assertThat(mixed.take(7).map { it.take(2) }.toSet()).containsExactly("yt", "sc")
        }
    }

    @Test
    fun `each source keeps its own order`() {
        val mixed = SearchSourceMix.interleave(sc, yt, "q")
        assertThat(mixed.filter { it.startsWith("yt") }).containsExactlyElementsIn(yt).inOrder()
        assertThat(mixed.filter { it.startsWith("sc") }).containsExactlyElementsIn(sc).inOrder()
    }

    @Test
    fun `no fixed rhythm consecutive runs differ and lengths vary`() {
        listOf("a", "b", "flume", "night", "variety", "z9").forEach { query ->
            val full = runs(SearchSourceMix.interleave(sc, yt, query))
            // The run that uses up the first list is cut short and the last run is the other list's
            // tail; every run before those two follows the rule.
            val body = full.dropLast(2)
            body.zipWithNext().forEach { (x, y) -> assertThat(x).isNotEqualTo(y) }
            assertThat(body.toSet().size).isGreaterThan(1)
        }
        val lists = listOf("a", "b", "c", "d", "e", "f").map { SearchSourceMix.interleave(sc, yt, it) }
        assertThat(lists.toSet().size).isGreaterThan(1)
    }

    @Test
    fun `same query gives the same list every time`() {
        val first = SearchSourceMix.interleave(sc, yt, "flume")
        repeat(5) { assertThat(SearchSourceMix.interleave(sc, yt, "flume")).isEqualTo(first) }
    }

    @Test
    fun `an empty or exhausted source lets the other fill the rest`() {
        assertThat(SearchSourceMix.interleave(yt, emptyList(), "q")).isEqualTo(yt)
        assertThat(SearchSourceMix.interleave(emptyList(), yt, "q")).isEqualTo(yt)
        assertThat(SearchSourceMix.interleave(emptyList<String>(), emptyList(), "q")).isEmpty()
        val mixed = SearchSourceMix.interleave(listOf("sc1"), yt, "q")
        assertThat(mixed).hasSize(13)
        assertThat(mixed.first()).isEqualTo("sc1")
        assertThat(mixed.filter { it.startsWith("yt") }).containsExactlyElementsIn(yt).inOrder()
    }

    private fun playlist(id: String) = YouTubePlaylistSummary(id, id, null, null, null)

    @Test
    fun `mix puts songs before playlists and soundcloud first in each`() {
        val hits = RemoteSearchHits(
            query = "flume",
            youTubeSongs = listOf(song("y1"), song("y2")),
            soundCloudSongs = listOf(song("s1"), song("s2")),
            youTubePlaylists = listOf(playlist("PLyt")),
            soundCloudPlaylists = listOf(playlist("sc~u~p"))
        )
        val all = SearchSourceMix.mix(hits)
        assertThat(all).hasSize(6)
        assertThat(all.take(4).all { it is SearchResultItem.SongItem }).isTrue()
        assertThat((all.first() as SearchResultItem.SongItem).song.id).isEqualTo("s1")
        assertThat((all[4] as SearchResultItem.YouTubePlaylistItem).playlist.id).isEqualTo("sc~u~p")
    }

    @Test
    fun `library songs saved from youtube do not lead the list`() {
        val libraryYouTube = song("lib-yt", SongSource.YOUTUBE)
        val libraryLocal = song("lib-local", SongSource.LOCAL)
        val hits = RemoteSearchHits("flume", listOf(song("y1")), listOf(song("s1")), emptyList(), emptyList())
        val online = SearchSourceMix.mix(hits)
        val combined = SearchSourceMix.combine(
            local = listOf(SearchResultItem.SongItem(libraryYouTube), SearchResultItem.SongItem(libraryLocal)),
            online = online,
            hits = hits
        )
        val songIds = combined.filterIsInstance<SearchResultItem.SongItem>().map { it.song.id }
        // Local file first, then the mix starting with SoundCloud.
        assertThat(songIds.first()).isEqualTo("lib-local")
        assertThat(songIds[1]).isEqualTo("s1")
        assertThat(songIds).containsExactly("lib-local", "s1", "lib-yt", "y1").inOrder()
    }

    @Test
    fun `without online hits the library list is unchanged`() {
        val local = listOf<SearchResultItem>(SearchResultItem.SongItem(song("a", SongSource.YOUTUBE)))
        assertThat(SearchSourceMix.combine(local, emptyList(), null)).isEqualTo(local)
    }

    private fun song(id: String, source: SongSource = SongSource.LOCAL) = com.lostf1sh.pixelplayeross.data.model.Song(
        id = id, title = id, artist = "a", artistId = 1L, album = "b", albumId = 1L,
        path = "/p/$id", contentUriString = "u$id", albumArtUriString = null, duration = 1L,
        mimeType = "audio/mpeg", bitrate = 128, sampleRate = 44_100, sourceType = source
    )
}
