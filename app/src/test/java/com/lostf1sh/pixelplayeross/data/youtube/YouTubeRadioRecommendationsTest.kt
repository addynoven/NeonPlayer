package com.lostf1sh.pixelplayeross.data.youtube

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

class YouTubeRadioRecommendationsTest {

    private fun track(id: String, type: String? = null) =
        RadioTrack(id, "t$id", null, listOf(RadioArtist(null, "a")), null, 100L, musicVideoType = type)

    private fun page(vararg ids: String, next: String? = null) =
        RadioQueuePage(ids.map { track(it) }, emptyList(), next)

    @Test
    fun `recommendations drop queued, blocked and duplicate songs and tag the source`() {
        val result = buildRadioQueueRecommendations(
            songs = listOf(track("a"), track("b"), track("a"), track("c"), track("")),
            queuedSongIds = setOf("b"),
            generatedQueueSourceTitle = "Radio",
            isBlocked = { it.id == "c" },
        )
        assertThat(result.map { it.id }).containsExactly("a")
        assertThat(result.single().queueSourceTitle).isEqualTo("Radio")
    }

    @Test
    fun `songs only drops music videos but keeps the audio track`() {
        val result = buildRadioQueueRecommendations(
            songs = listOf(track("v", "MUSIC_VIDEO_TYPE_OMV"), track("s", "MUSIC_VIDEO_TYPE_ATV")),
            queuedSongIds = emptySet(),
            generatedQueueSourceTitle = "Radio",
            songsOnly = true,
        )
        assertThat(result.map { it.id }).containsExactly("s")
    }

    @Test
    fun `classic selection keeps youtube order and loads the next page when the first is empty`() = runTest {
        val history = RadioRecommendationHistory()
        val pages = mapOf("t1" to page("c", "d"))
        val result = history.select(
            firstPage = page("a", next = "t1"),
            classic = true,
            filter = { songs -> songs.filter { it.id != "a" } },
            isCurrent = { true },
            loadMore = { pages.getValue(it) },
        )!!
        assertThat(result.songs.map { it.id }).containsExactly("c", "d").inOrder()
    }

    @Test
    fun `selection prefers songs not recommended before`() = runTest {
        val history = RadioRecommendationHistory()
        history.remember(listOf(track("a"), track("b")))
        val result = history.select(
            firstPage = page("a", "b", "c", "d"),
            classic = false,
            filter = { it },
            isCurrent = { true },
            loadMore = { error("not needed") },
        )!!
        assertThat(result.songs.map { it.id }).containsExactly("c", "d")
    }

    @Test
    fun `selection falls back to old songs, least recent first, when everything was seen`() = runTest {
        val history = RadioRecommendationHistory()
        history.remember(listOf(track("a"), track("b")))
        val result = history.select(
            firstPage = page("b", "a"),
            classic = false,
            filter = { it },
            isCurrent = { true },
            loadMore = { error("no continuation") },
        )!!
        assertThat(result.songs.map { it.id }).containsExactly("a", "b").inOrder()
    }

    @Test
    fun `a stale request returns null`() = runTest {
        val result = RadioRecommendationHistory().select(page("a"), false, { it }, { false }, { error("no") })
        assertThat(result).isNull()
    }

    @Test
    fun `bootstrap stops after the first page that adds songs`() = runTest {
        val loaded = mutableListOf<String?>()
        bootstrapRadioQueue(
            loadPage = { token -> loaded += token; page("x", next = "t${loaded.size}") },
            isCurrent = { true },
            applyPage = { _, _ -> true },
        )
        // First page applied (initial), second page applied (not initial) and the loop ends.
        assertThat(loaded).containsExactly(null, "t1").inOrder()
    }
}
