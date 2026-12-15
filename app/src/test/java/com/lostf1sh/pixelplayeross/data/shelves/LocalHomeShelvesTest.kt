package com.lostf1sh.pixelplayeross.data.shelves

import com.lostf1sh.pixelplayeross.data.model.Song
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.random.Random

class LocalHomeShelvesTest {
    private val now = 1_800_000_000_000L
    private val day = LocalHomeShelves.DAY_MS

    private fun song(id: String, artist: Long = 0, album: Long = 0, genre: String? = null) = Song(
        id = id, title = id, artist = "a$artist", artistId = artist, album = "al$album", albumId = album,
        path = "/$id", contentUriString = "content://$id", albumArtUriString = null, duration = 1000,
        genre = genre, mimeType = null, bitrate = null, sampleRate = null
    )

    private fun play(id: String, daysAgo: Long, ms: Long = 60_000) = ShelfPlay(id, now - daysAgo * day, ms)

    @Test
    fun `mostPlayed sums listen time inside the window and sorts descending`() {
        val songs = listOf(song("a"), song("b"), song("c")).associateBy { it.id }
        val plays = listOf(play("a", 1, 10_000), play("a", 2, 10_000), play("b", 3, 50_000), play("c", 40, 999_999))
        val r = LocalHomeShelves.mostPlayedSongs(plays, songs, now - 30 * day, now)
        assertEquals(listOf("b", "a"), r.map { it.id })
    }

    @Test
    fun `mostPlayed ignores unknown play time but still counts the song`() {
        val songs = listOf(song("a"), song("b")).associateBy { it.id }
        val plays = listOf(play("a", 1, 0), play("b", 1, 5_000))
        assertEquals(listOf("b", "a"), LocalHomeShelves.mostPlayedSongs(plays, songs, now - 30 * day, now).map { it.id })
    }

    @Test
    fun `forgotten favorites need old plays and a recent drop under a fifth`() {
        val songs = listOf(song("old"), song("still"), song("never"), song("dropped")).associateBy { it.id }
        val plays = listOf(
            play("old", 60, 100_000),                       // heard long ago, silent since: forgotten
            play("still", 60, 100_000), play("still", 2, 100_000), // still played: not forgotten
            play("dropped", 90, 100_000), play("dropped", 3, 10_000), // 0.2*100k=20k > 10k: forgotten
            play("never", 5, 100_000)                       // no old play: not forgotten
        )
        val r = LocalHomeShelves.forgottenFavorites(plays, songs, now)
        assertEquals(setOf("old", "dropped"), r.map { it.id }.toSet())
    }

    @Test
    fun `quick picks rank songs related to more seeds first and skip the seeds`() {
        val seedA = song("sA", artist = 1)
        val seedB = song("sB", artist = 2, genre = "Rock")
        val both = song("both", artist = 1, genre = "rock") // related to sA and sB
        val one = song("one", artist = 1)
        val unrelated = song("x", artist = 9, genre = "Jazz")
        val plays = listOf(play("sA", 1), play("sB", 1))
        val r = LocalHomeShelves.quickPicks(plays, listOf(seedA, seedB, both, one, unrelated), emptyMap(), now)
        assertEquals(listOf("both", "one"), r.map { it.id })
    }

    @Test
    fun `quick picks use engagement play time as seeds even without recent plays`() {
        val seed = song("s", album = 5)
        val mate = song("m", album = 5)
        val r = LocalHomeShelves.quickPicks(emptyList(), listOf(seed, mate), mapOf("s" to 1_000L), now)
        assertEquals(listOf("m"), r.map { it.id })
    }

    @Test
    fun `quick picks are empty without any listening`() {
        assertTrue(LocalHomeShelves.quickPicks(emptyList(), listOf(song("a", artist = 1)), emptyMap(), now).isEmpty())
    }

    @Test
    fun `classic quick picks merge, dedupe and cap at 20`() {
        val quick = (1..30).map { song("q$it") }
        val forgotten = (1..12).map { song("f$it") } + song("q1")
        val r = LocalHomeShelves.classicQuickPicks(quick, forgotten, Random(1))
        assertEquals(20, r.size)
        assertEquals(r.size, r.map { it.id }.toSet().size)
    }

    @Test
    fun `keep listening hides under five songs and shelves do not repeat songs`() {
        val songs = (1..8).map { song("s$it", artist = 1) }
        val plays = (1..8).map { play("s$it", 1, it * 1000L) }
        val full = LocalHomeShelves.build(plays, songs, emptyMap(), now, Random(1))
        assertEquals(8, full.keepListening.size)
        val keepIds = full.keepListening.map { it.id }.toSet()
        assertTrue(full.quickPicks.none { it.id in keepIds })

        val few = LocalHomeShelves.build(plays.take(4), songs, emptyMap(), now, Random(1))
        assertTrue(few.keepListening.isEmpty())
    }
}
