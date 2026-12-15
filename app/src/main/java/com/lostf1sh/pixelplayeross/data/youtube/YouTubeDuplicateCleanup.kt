package com.lostf1sh.pixelplayeross.data.youtube

import androidx.sqlite.db.SupportSQLiteDatabase
import com.lostf1sh.pixelplayeross.data.database.PixelPlayerDatabase
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Library rows for one YouTube video that were saved under two ids.
 *
 * Before the id fix in #34 a playlist import stored a song under a double-hashed id, and playing
 * the same video later stored it again under the right one, so Library > Songs listed it twice.
 * The playlist may reference either id, so the duplicate is merged into a survivor: everything
 * that pointed at the duplicate is repointed first, then the duplicate row is deleted.
 */
internal interface YouTubeDuplicateStore {
    /** Every `(song id, content uri)` pair whose uri starts with `youtube://`. */
    fun youtubeRows(): List<Pair<Long, String>>

    /** How many playlist entries, favorites, stats and other rows point at [songId]. */
    fun referenceCount(songId: Long): Int

    /** Repoints everything from [duplicateId] to [survivorId], then deletes [duplicateId]. */
    fun merge(survivorId: Long, duplicateId: Long)

    fun inTransaction(block: () -> Unit)
}

/**
 * The row to keep: the one under the canonical [YouTubeIds.songId] when it exists, because the
 * playlist cache and new saves use that id; otherwise the one with the most references.
 */
internal fun chooseSurvivor(candidates: Map<Long, Int>, canonicalId: Long): Long {
    if (canonicalId in candidates) return canonicalId
    return candidates.entries.sortedWith(compareByDescending<Map.Entry<Long, Int>> { it.value }.thenBy { it.key }).first().key
}

/** Merges every duplicated YouTube song and returns how many duplicate rows were removed. */
internal fun mergeYouTubeDuplicates(store: YouTubeDuplicateStore): Int {
    val groups = store.youtubeRows().groupBy({ it.second }, { it.first }).filterValues { it.size > 1 }
    if (groups.isEmpty()) return 0
    var merged = 0
    store.inTransaction {
        groups.forEach { (uri, ids) ->
            val canonical = YouTubeIds.songId(uri.removePrefix(YOUTUBE_URI_PREFIX))
            val survivor = chooseSurvivor(ids.associateWith(store::referenceCount), canonical)
            ids.filter { it != survivor }.forEach { duplicate ->
                store.merge(survivor, duplicate)
                merged++
            }
        }
    }
    return merged
}

private const val YOUTUBE_URI_PREFIX = "youtube://"

@Singleton
class YouTubeDuplicateCleanup @Inject constructor(
    private val database: PixelPlayerDatabase
) {
    /** Idempotent: with no duplicates it only runs one read query. Call off the main thread. */
    fun run(): Int = try {
        mergeYouTubeDuplicates(RoomStore(database)).also { merged ->
            if (merged > 0) Timber.i("Merged %d duplicate YouTube song rows", merged)
        }
    } catch (e: Exception) {
        Timber.w(e, "YouTube duplicate cleanup failed")
        0
    }

    private class RoomStore(private val room: PixelPlayerDatabase) : YouTubeDuplicateStore {
        private val db: SupportSQLiteDatabase get() = room.openHelper.writableDatabase

        override fun youtubeRows(): List<Pair<Long, String>> =
            db.query("SELECT id, content_uri_string FROM songs WHERE content_uri_string LIKE 'youtube://%'").use { c ->
                buildList { while (c.moveToNext()) add(c.getLong(0) to c.getString(1)) }
            }

        override fun referenceCount(songId: Long): Int {
            val text = songId.toString()
            return count("SELECT COUNT(*) FROM playlist_songs WHERE song_id = ?", text) +
                count("SELECT COUNT(*) FROM favorites WHERE songId = ?", songId) +
                count("SELECT COUNT(*) FROM lyrics WHERE songId = ?", songId) +
                count("SELECT COUNT(*) FROM song_engagements WHERE song_id = ?", text) +
                count("SELECT COUNT(*) FROM offline_tracks WHERE song_id = ?", text) +
                count("SELECT COUNT(*) FROM audio_bookmarks WHERE song_id = ?", text)
        }

        private fun count(sql: String, arg: Any): Int =
            db.query(sql, arrayOf(arg)).use { if (it.moveToFirst()) it.getInt(0) else 0 }

        override fun merge(survivorId: Long, duplicateId: Long) {
            val s = survivorId.toString()
            val d = duplicateId.toString()
            // OR IGNORE skips rows the survivor already has (primary key or unique index); the
            // leftovers belong to the duplicate and go away with it.
            db.execSQL("UPDATE playlist_songs SET song_id = ? WHERE song_id = ?", arrayOf(s, d))
            db.execSQL("UPDATE audio_bookmarks SET song_id = ? WHERE song_id = ?", arrayOf(s, d))
            db.execSQL("UPDATE OR IGNORE offline_tracks SET song_id = ? WHERE song_id = ?", arrayOf(s, d))
            db.execSQL("UPDATE OR IGNORE song_engagements SET song_id = ? WHERE song_id = ?", arrayOf(s, d))
            db.execSQL("DELETE FROM song_engagements WHERE song_id = ?", arrayOf(d))
            db.execSQL("UPDATE OR IGNORE transition_rules SET fromTrackId = ? WHERE fromTrackId = ?", arrayOf(s, d))
            db.execSQL("UPDATE OR IGNORE transition_rules SET toTrackId = ? WHERE toTrackId = ?", arrayOf(s, d))
            db.execSQL("UPDATE OR IGNORE favorites SET songId = ? WHERE songId = ?", arrayOf<Any>(survivorId, duplicateId))
            db.execSQL("DELETE FROM favorites WHERE songId = ?", arrayOf<Any>(duplicateId))
            db.execSQL("UPDATE OR IGNORE lyrics SET songId = ? WHERE songId = ?", arrayOf<Any>(survivorId, duplicateId))
            db.execSQL("DELETE FROM lyrics WHERE songId = ?", arrayOf<Any>(duplicateId))
            db.execSQL("UPDATE OR IGNORE song_artist_cross_ref SET song_id = ? WHERE song_id = ?", arrayOf<Any>(survivorId, duplicateId))
            // Deleting the song cascades to any cross-ref rows the survivor already had.
            db.execSQL("DELETE FROM songs WHERE id = ?", arrayOf<Any>(duplicateId))
        }

        override fun inTransaction(block: () -> Unit) = room.runInTransaction(block)
    }
}
