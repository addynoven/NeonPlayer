package com.lostf1sh.pixelplayeross.data.resume

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Last playback position of a song, keyed by the player's media id (the song id), so it
 * works for local, YouTube and SoundCloud ids alike. Pure additive table: no foreign keys.
 */
@Entity(tableName = "song_resume")
data class SongResumeEntity(
    @PrimaryKey @ColumnInfo(name = "song_id") val songId: String,
    @ColumnInfo(name = "position_ms") val positionMs: Long,
    @ColumnInfo(name = "duration_ms") val durationMs: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long
)

@Dao
interface SongResumeDao {
    @Upsert
    suspend fun upsert(entity: SongResumeEntity)

    @Query("SELECT * FROM song_resume WHERE song_id = :songId")
    suspend fun get(songId: String): SongResumeEntity?

    @Query("DELETE FROM song_resume WHERE song_id = :songId")
    suspend fun delete(songId: String)

    @Query("DELETE FROM song_resume")
    suspend fun clearAll()
}

/** Room migration 7 to 8: adds the `song_resume` table. Nothing else changes. */
val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `song_resume` (" +
                "`song_id` TEXT NOT NULL, " +
                "`position_ms` INTEGER NOT NULL, " +
                "`duration_ms` INTEGER NOT NULL, " +
                "`updated_at` INTEGER NOT NULL, " +
                "PRIMARY KEY(`song_id`))"
        )
    }
}
