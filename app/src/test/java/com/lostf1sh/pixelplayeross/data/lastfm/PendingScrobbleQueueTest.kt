package com.lostf1sh.pixelplayeross.data.lastfm

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class PendingScrobbleQueueTest {
    @TempDir
    lateinit var dir: File

    private fun scrobble(id: String, ts: Long = 1_700_000_000L) =
        PendingScrobble(id = id, account = "joe", track = "Jóga", artist = "Björk", album = "Homogenic", durationSec = 305, timestampSec = ts)

    @Test
    fun `entries survive a restart`() {
        val file = File(dir, "q.json")
        PendingScrobbleQueue(file).apply { enqueue(scrobble("a")); enqueue(scrobble("b")) }
        val reopened = PendingScrobbleQueue(file)
        assertEquals(listOf("a", "b"), reopened.all().map { it.id })
        assertEquals("Jóga", reopened.all().first().track)
    }

    @Test
    fun `same id replaces instead of duplicating`() {
        val q = PendingScrobbleQueue(File(dir, "q.json"))
        q.enqueue(scrobble("a")); q.enqueue(scrobble("a"))
        assertEquals(1, q.count())
    }

    @Test
    fun `full queue drops the oldest`() {
        val q = PendingScrobbleQueue(File(dir, "q.json"), maxSize = 2)
        q.enqueue(scrobble("a")); q.enqueue(scrobble("b")); q.enqueue(scrobble("c"))
        assertEquals(listOf("b", "c"), q.all().map { it.id })
    }

    @Test
    fun `replaceIfUnchanged ignores a stale entry`() {
        val q = PendingScrobbleQueue(File(dir, "q.json"))
        val original = scrobble("a")
        q.enqueue(original)
        q.replaceIfUnchanged(original, original.copy(attemptCount = 1))
        q.replaceIfUnchanged(original, original.copy(attemptCount = 9))
        assertEquals(1, q.all().single().attemptCount)
    }

    @Test
    fun `remove and clear`() {
        val q = PendingScrobbleQueue(File(dir, "q.json"))
        q.enqueue(scrobble("a")); q.enqueue(scrobble("b"))
        q.remove("a")
        assertEquals(listOf("b"), q.all().map { it.id })
        q.clear()
        assertTrue(q.all().isEmpty())
    }

    @Test
    fun `corrupt file starts empty`() {
        val file = File(dir, "q.json").apply { writeText("{not json") }
        assertEquals(0, PendingScrobbleQueue(file).count())
    }
}
