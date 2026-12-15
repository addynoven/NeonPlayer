/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * Ported from Metrolist (GPL-3.0): shared/src/commonMain/kotlin/com/metrolist/shared/scrobble/PendingScrobbleStore.kt
 */
package com.lostf1sh.pixelplayeross.data.lastfm

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class PendingScrobble(
    val id: String,
    val account: String,
    val track: String,
    val artist: String,
    val album: String? = null,
    val albumArtist: String? = null,
    val durationSec: Long? = null,
    val timestampSec: Long,
    val attemptCount: Int = 0,
    val nextAttemptAtMs: Long = 0L,
)

/**
 * Offline scrobble queue. Metrolist keeps this in a Room table; here it is a small JSON file so
 * NeonPlayer needs no Room migration (the database files are hot upstream). Every call is
 * synchronized and rewrites the file atomically, which is plenty for a few thousand entries.
 */
class PendingScrobbleQueue(private val file: File, private val maxSize: Int = MAX_QUEUE_SIZE) {
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(PendingScrobble.serializer())
    private var cache: MutableList<PendingScrobble>? = null

    @Synchronized
    fun all(): List<PendingScrobble> = load().toList()

    @Synchronized
    fun count(): Int = load().size

    /** Adds [scrobble], dropping the oldest entries when full. Replaces an entry with the same id. */
    @Synchronized
    fun enqueue(scrobble: PendingScrobble) {
        val list = load()
        list.removeAll { it.id == scrobble.id }
        list.add(scrobble)
        while (list.size > maxSize) list.removeAt(0)
        save(list)
    }

    @Synchronized
    fun remove(id: String) {
        val list = load()
        if (list.removeAll { it.id == id }) save(list)
    }

    /** Replaces [previous] only if it is still queued unchanged (a retry must not undo a newer write). */
    @Synchronized
    fun replaceIfUnchanged(previous: PendingScrobble, updated: PendingScrobble) {
        val list = load()
        val index = list.indexOfFirst { it.id == previous.id }
        if (index < 0 || list[index] != previous) return
        list[index] = updated
        save(list)
    }

    @Synchronized
    fun clear() {
        save(mutableListOf())
    }

    private fun load(): MutableList<PendingScrobble> {
        cache?.let { return it }
        val loaded = runCatching {
            if (file.exists()) json.decodeFromString(serializer, file.readText()).toMutableList() else mutableListOf()
        }.getOrElse { mutableListOf() }
        cache = loaded
        return loaded
    }

    private fun save(list: MutableList<PendingScrobble>) {
        cache = list
        runCatching {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(json.encodeToString(serializer, list))
            if (!tmp.renameTo(file)) {
                file.writeText(tmp.readText())
                tmp.delete()
            }
        }
    }

    companion object {
        const val MAX_QUEUE_SIZE = 3000
    }
}
