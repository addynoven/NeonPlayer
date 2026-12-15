package com.lostf1sh.pixelplayeross.data.youtube

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class YouTubeDuplicateCleanupTest {

    /** Rows are `id -> uri`; [refs] maps a song id to the things pointing at it. */
    private class FakeStore(
        rows: Map<Long, String>,
        private val refs: MutableMap<Long, MutableList<String>> = mutableMapOf()
    ) : YouTubeDuplicateStore {
        val songs = rows.toMutableMap()
        var transactions = 0

        override fun youtubeRows() = songs.map { it.key to it.value }
        override fun referenceCount(songId: Long) = refs[songId]?.size ?: 0
        override fun merge(survivorId: Long, duplicateId: Long) {
            refs.remove(duplicateId)?.let { moved -> refs.getOrPut(survivorId) { mutableListOf() }.addAll(moved) }
            songs.remove(duplicateId)
        }
        override fun inTransaction(block: () -> Unit) { transactions++; block() }
        fun refsOf(id: Long) = refs[id].orEmpty()
    }

    private val uri = "youtube://1NnT8RjQHg8"
    private val canonical = YouTubeIds.songId("1NnT8RjQHg8")
    private val other = canonical + 1

    @Test
    fun `the canonical row survives even when the other row has the references`() {
        assertThat(chooseSurvivor(mapOf(canonical to 0, other to 3), canonical)).isEqualTo(canonical)
    }

    @Test
    fun `without a canonical row the most referenced row survives`() {
        assertThat(chooseSurvivor(mapOf(10L to 1, 11L to 4, 12L to 2), canonicalId = 99L)).isEqualTo(11L)
    }

    @Test
    fun `a tie without a canonical row keeps the lower id`() {
        assertThat(chooseSurvivor(mapOf(12L to 0, 11L to 0), canonicalId = 99L)).isEqualTo(11L)
    }

    @Test
    fun `references move to the survivor and the duplicate is deleted`() {
        val store = FakeStore(
            rows = mapOf(canonical to uri, other to uri),
            refs = mutableMapOf(other to mutableListOf("playlist 1", "playlist 2", "favorite"))
        )

        val merged = mergeYouTubeDuplicates(store)

        assertThat(merged).isEqualTo(1)
        assertThat(store.songs.keys).containsExactly(canonical)
        assertThat(store.refsOf(canonical)).containsExactly("playlist 1", "playlist 2", "favorite")
        assertThat(store.transactions).isEqualTo(1)
    }

    @Test
    fun `unique videos and a second run change nothing`() {
        val store = FakeStore(mapOf(1L to "youtube://a", 2L to "youtube://b", canonical to uri, other to uri))

        assertThat(mergeYouTubeDuplicates(store)).isEqualTo(1)
        assertThat(mergeYouTubeDuplicates(store)).isEqualTo(0)
        assertThat(store.songs.keys).containsExactly(1L, 2L, canonical)
    }

    @Test
    fun `three rows for one video merge into one`() {
        val store = FakeStore(mapOf(canonical to uri, other to uri, other + 1 to uri))

        assertThat(mergeYouTubeDuplicates(store)).isEqualTo(2)
        assertThat(store.songs.keys).containsExactly(canonical)
    }
}
