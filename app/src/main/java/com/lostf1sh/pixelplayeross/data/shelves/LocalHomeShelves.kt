/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * Ported from Metrolist (GPL-3.0): SongDao.quickPicks(), SongDao.forgottenFavorites(),
 * SongDao.mostPlayedSongs() and HomeViewModel.classicQuickPicks(), plus the shelf
 * de-duplication and minimum sizes of HomeShelfBuilder. The Room SQL is rewritten as
 * Kotlin over our play history (playback_history.json events) and engagement stats,
 * because NeonPlayer keeps no `event` table. See docs/NOTICE-metrolist.md.
 */
package com.lostf1sh.pixelplayeross.data.shelves

import com.lostf1sh.pixelplayeross.data.model.Song
import kotlin.random.Random

/** One finished listen: Metrolist's `event` row (`playTime` is [playTimeMs], known when above zero). */
data class ShelfPlay(
    val songId: String,
    val timestamp: Long,
    val playTimeMs: Long
) {
    /** Metrolist `playTimeKnown = 1`. */
    val playTimeKnown: Boolean get() = playTimeMs > 0L
    val countedPlayTimeMs: Long get() = if (playTimeKnown) playTimeMs else 0L
}

data class LocalHomeShelvesResult(
    val keepListening: List<Song>,
    val quickPicks: List<Song>,
    val forgottenFavorites: List<Song>
)

object LocalHomeShelves {
    const val DAY_MS = 86_400_000L
    const val QUICK_PICKS_LIMIT = 100
    const val FORGOTTEN_LIMIT = 100
    /** HomeViewModel: mostPlayedSongs(fromTimeStamp = now - 30 days, limit = 20). */
    const val KEEP_LISTENING_DAYS = 30
    const val KEEP_LISTENING_LIMIT = 20
    /** HomeShelfBuilder.MIN_KEEP_LISTENING_ITEMS. */
    const val MIN_KEEP_LISTENING_ITEMS = 5
    /** classicQuickPicks: all quick picks plus this many forgotten favorites, then 20. */
    const val CLASSIC_FORGOTTEN_TAKE = 8
    const val CLASSIC_QUICK_PICKS_SIZE = 20

    /**
     * mostPlayedSongs: per song, the listen time inside (from, to], most listened first.
     * Only songs present in [songsById] are returned (the SQL joins `song`).
     */
    fun mostPlayedSongs(
        plays: List<ShelfPlay>,
        songsById: Map<String, Song>,
        fromTimestamp: Long,
        toTimestamp: Long,
        limit: Int = 100,
        offset: Int = 0
    ): List<Song> =
        plays.asSequence()
            .filter { it.timestamp > fromTimestamp && it.timestamp <= toTimestamp }
            .groupBy { it.songId }
            .map { (id, rows) -> id to rows.sumOf { it.countedPlayTimeMs } }
            .sortedByDescending { it.second }
            .drop(offset)
            .take(limit)
            .mapNotNull { (id, _) -> songsById[id] }

    /**
     * forgottenFavorites: songs listened to before the last 30 days whose recent listen time
     * has dropped under a fifth of the old one (`0.2 * oldPlayTime > newPlayTime`).
     * Ordered by old play time as Metrolist's inner query orders it, limit 100.
     */
    fun forgottenFavorites(
        plays: List<ShelfPlay>,
        songsById: Map<String, Song>,
        now: Long
    ): List<Song> {
        val cutoff = now - DAY_MS * 30
        return plays.groupBy { it.songId }
            .mapNotNull { (id, rows) ->
                // HAVING SUM(timestamp < cutoff) > 0
                if (rows.none { it.timestamp < cutoff }) return@mapNotNull null
                val old = rows.filter { it.timestamp < cutoff }.sumOf { it.countedPlayTimeMs }
                val new = rows.filter { it.timestamp > cutoff }.sumOf { it.countedPlayTimeMs }
                if (0.2 * old > new) id to old else null
            }
            .sortedBy { it.second }
            .mapNotNull { (id, _) -> songsById[id] }
            .take(FORGOTTEN_LIMIT)
    }

    /**
     * quickPicks: Metrolist counts, per candidate, how many seed songs list it in
     * `related_song_map` (YouTube "related" data). NeonPlayer has no such map for local
     * songs, so "related" here means the candidate shares the artist, the album or the genre
     * with the seed. The seed set is Metrolist's, unchanged: the last 5 listens, the 5 most
     * listened songs of the last 7 days, and the 10 songs with the most total play time
     * ([totalPlayTimeMs]: engagement stats). Seeds themselves are not offered.
     */
    fun quickPicks(
        plays: List<ShelfPlay>,
        songs: Collection<Song>,
        totalPlayTimeMs: Map<String, Long>,
        now: Long
    ): List<Song> {
        val byId = songs.associateBy { it.id }
        val lastFive = plays.sortedByDescending { it.timestamp }.take(5).map { it.songId }
        val topWeek = plays.asSequence()
            .filter { it.timestamp > now - DAY_MS * 7 }
            .groupBy { it.songId }
            .map { (id, rows) -> id to rows.sumOf { it.countedPlayTimeMs } }
            .sortedByDescending { it.second }
            .take(5)
            .map { it.first }
        val topTotal = totalPlayTimeMs.entries.sortedByDescending { it.value }.take(10).map { it.key }
        val seeds = (lastFive + topWeek + topTotal).distinct().mapNotNull { byId[it] }
        if (seeds.isEmpty()) return emptyList()
        val seedIds = seeds.mapTo(HashSet()) { it.id }

        return songs.asSequence()
            .filter { it.id !in seedIds }
            .map { candidate -> candidate to seeds.count { seed -> related(seed, candidate) } }
            .filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<Song, Int>> { it.second }.thenBy { it.first.id })
            .take(QUICK_PICKS_LIMIT)
            .map { it.first }
            .toList()
    }

    internal fun related(seed: Song, candidate: Song): Boolean {
        if (seed.artistId != 0L && seed.artistId == candidate.artistId) return true
        if (seed.albumId != 0L && seed.albumId == candidate.albumId) return true
        val genre = seed.genre?.trim()?.lowercase()
        return !genre.isNullOrEmpty() && genre == candidate.genre?.trim()?.lowercase()
    }

    /** classicQuickPicks: quick picks plus the first 8 forgotten favorites, shuffled, 20 kept. */
    fun classicQuickPicks(
        quickPicks: List<Song>,
        forgottenFavorites: List<Song>,
        random: Random = Random.Default
    ): List<Song> =
        (quickPicks + forgottenFavorites.take(CLASSIC_FORGOTTEN_TAKE))
            .distinctBy { it.id }
            .shuffled(random)
            .take(CLASSIC_QUICK_PICKS_SIZE)

    /**
     * Builds the three shelves as HomeShelfBuilder does: Keep listening first (shown from
     * 5 songs), then Quick picks, then Forgotten favorites, each without songs an earlier
     * shelf already shows.
     */
    fun build(
        plays: List<ShelfPlay>,
        songs: Collection<Song>,
        totalPlayTimeMs: Map<String, Long>,
        now: Long,
        random: Random = Random.Default
    ): LocalHomeShelvesResult {
        val byId = songs.associateBy { it.id }
        val forgotten = forgottenFavorites(plays, byId, now)
        val quick = classicQuickPicks(quickPicks(plays, songs, totalPlayTimeMs, now), forgotten, random)
        val keep = mostPlayedSongs(
            plays, byId,
            fromTimestamp = now - DAY_MS * KEEP_LISTENING_DAYS,
            toTimestamp = now,
            limit = KEEP_LISTENING_LIMIT
        ).distinctBy { it.id }

        val seen = HashSet<String>()
        val keepShelf = if (keep.size >= MIN_KEEP_LISTENING_ITEMS) keep.also { list -> list.forEach { seen += it.id } } else emptyList()
        val quickShelf = quick.filter { it.id !in seen }.also { list -> list.forEach { seen += it.id } }
        val forgottenShelf = forgotten.filter { it.id !in seen }.distinctBy { it.id }
        return LocalHomeShelvesResult(keepShelf, quickShelf, forgottenShelf)
    }
}
