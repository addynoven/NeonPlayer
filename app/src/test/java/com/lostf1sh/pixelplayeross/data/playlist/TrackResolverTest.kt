package com.lostf1sh.pixelplayeross.data.playlist

import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.spotify.SpotifyPlaylistTrack
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TrackResolverTest {

    private val track = SpotifyPlaylistTrack("Flowers", listOf("Miley Cyrus"), null, 200_000L)

    private fun candidate(id: String, title: String, channel: String, ms: Long, source: String = "Fake") =
        MatchCandidate(id, title, channel, ms, source, Song.emptySong().copy(id = id, title = title))

    private class FakeSource(
        override val name: String,
        private val answer: (String) -> List<MatchCandidate>
    ) : TrackSearchSource {
        val queries = mutableListOf<String>()
        override suspend fun search(query: String, track: SpotifyPlaylistTrack): List<MatchCandidate> {
            queries += query
            return answer(query)
        }
    }

    @Test
    fun `merging songs and videos drops duplicate ids and keeps songs first`() {
        val songs = listOf(candidate("a", "Flowers", "Miley Cyrus - Topic", 200_000L), candidate("b", "x", "y", 1L))
        val videos = listOf(candidate("b", "x dup", "y", 1L), candidate("c", "Miley Cyrus - Flowers", "MILEY", 201_000L))

        val merged = YouTubeTrackSearchSource.mergeByIdKeepingOrder(songs, videos)

        assertEquals(listOf("a", "b", "c"), merged.map { it.id })
        assertEquals("x", merged[1].title)
    }

    @Test
    fun `the best candidate across the merged songs and videos wins`() {
        val songs = listOf(candidate("s", "Flowers (Live)", "Miley Cyrus - Topic", 200_000L))
        val videos = listOf(candidate("v", "Miley Cyrus - Flowers (Official Audio)", "MILEY", 200_500L))
        val best = SpotifyTrackMatcher.best(track, YouTubeTrackSearchSource.mergeByIdKeepingOrder(songs, videos))
        assertEquals("v", best!!.candidate.id)
    }

    @Test
    fun `resolve returns the match and stops at the first query that finds one`() = runBlocking {
        val source = FakeSource("Fake") { listOf(candidate("a", "Flowers", "Miley Cyrus - Topic", 200_000L)) }
        val resolution = TrackResolver(listOf(source), retryDelayMs = 0).resolve(track, relaxed = false)

        assertEquals("a", resolution.match!!.candidate.id)
        assertEquals(MatchConfidence.HIGH, resolution.match!!.score.confidence)
        assertEquals(1, source.queries.size)
    }

    @Test
    fun `a second source is only asked when the first finds nothing acceptable`() = runBlocking {
        val first = FakeSource("First") { emptyList() }
        val second = FakeSource("Second") { listOf(candidate("sc", "Flowers", "Miley Cyrus", 200_000L, "Second")) }
        val resolution = TrackResolver(listOf(first, second), retryDelayMs = 0).resolve(track, relaxed = false)

        assertEquals("Second", resolution.match!!.candidate.sourceName)
        assertTrue(first.queries.isNotEmpty())

        val good = FakeSource("Good") { listOf(candidate("g", "Flowers", "Miley Cyrus - Topic", 200_000L)) }
        val unused = FakeSource("Unused") { emptyList() }
        TrackResolver(listOf(good, unused), retryDelayMs = 0).resolve(track, relaxed = false)
        assertTrue(unused.queries.isEmpty())
    }

    @Test
    fun `no results is not a failed search, errors on every attempt are`() = runBlocking {
        val empty = FakeSource("Empty") { emptyList() }
        val none = TrackResolver(listOf(empty), retryDelayMs = 0).resolve(track, relaxed = false)
        assertNull(none.match)
        assertFalse(none.searchFailed)

        val broken = FakeSource("Broken") { throw java.io.IOException("offline") }
        val failed = TrackResolver(listOf(broken), retryDelayMs = 0).resolve(track, relaxed = false)
        assertNull(failed.match)
        assertTrue(failed.searchFailed)
    }

    @Test
    fun `a search that fails once is retried and can succeed`() = runBlocking {
        var calls = 0
        val flaky = FakeSource("Flaky") {
            if (calls++ == 0) throw java.io.IOException("blip")
            listOf(candidate("a", "Flowers", "Miley Cyrus - Topic", 200_000L))
        }
        val resolution = TrackResolver(listOf(flaky), retryDelayMs = 0).resolve(track, relaxed = false)
        assertNotNull(resolution.match)
    }
}
