package com.lostf1sh.pixelplayeross.data.junk

/**
 * Hides voice messages and system sounds from the local library, the way VLC does.
 *
 * MediaStore already drops folders that hold a `.nomedia` file (the media scanner skips them,
 * and since Android 10 they are excluded from the audio collection), so that part needs no
 * code here. This file is the built-in ban list for the junk that has no `.nomedia`.
 *
 * The same [BANNED_PATH_GLOBS] list drives both the SQL clause added to the MediaStore
 * selection ([selectionClause]) and the in-memory matcher ([isJunkPath]), so the unit test of
 * the matcher also pins down what the query excludes.
 */
object JunkSoundFilter {

    /** Process-wide switch, mirrored from the setting by [com.lostf1sh.pixelplayeross.data.neon.NeonSettings]. */
    @Volatile
    var enabled: Boolean = false

    /**
     * Lower-case globs matched against the lower-cased absolute path. `*` is any run of
     * characters, `?` is exactly one character.
     */
    val BANNED_PATH_GLOBS: List<String> = listOf(
        // WhatsApp and WhatsApp Business, scoped storage layout and legacy layout.
        "*/android/media/com.whatsapp*",
        "*/whatsapp*/media/*voice notes*",
        "*/whatsapp*/media/*audio*/*ptt*",
        // The AUD-...-WA... name only counts inside a WhatsApp folder, so a real song that
        // happens to be named like it in Music/ or Download/ is kept.
        "*/whatsapp*/*aud-????????-wa*",
        "*/ptt-*",
        // Telegram audio and voice folders.
        "*/telegram/telegram audio/*",
        "*/telegram/telegram voice*/*",
        "*/android/media/org.telegram*",
        // System sounds.
        "*/ringtones/*",
        "*/alarms/*",
        "*/notifications/*",
        // Call recorders that are clearly named.
        "*/call recordings/*",
        "*/callrecordings/*",
        "*/recordings/call/*",
        "*/call_recordings/*"
    )

    private val regexes: List<Regex> = BANNED_PATH_GLOBS.map { globToRegex(it) }

    fun isJunkPath(path: String?): Boolean {
        if (path.isNullOrEmpty()) return false
        val lower = path.lowercase()
        return regexes.any { it.matches(lower) }
    }

    /** SQL `LIKE` patterns for [BANNED_PATH_GLOBS] (`*` to `%`, `?` to `_`). */
    fun likePatterns(): List<String> =
        BANNED_PATH_GLOBS.map { it.replace('*', '%').replace('?', '_') }

    /**
     * Appends our exclusion clause to a MediaStore selection when the filter is on.
     * [dataColumn] is the file path column.
     */
    fun apply(
        selection: String,
        args: Array<String>,
        dataColumn: String = "_data",
        isEnabled: Boolean = enabled
    ): Pair<String, Array<String>> {
        if (!isEnabled) return selection to args
        val patterns = likePatterns()
        val clause = patterns.joinToString(" AND ") { "LOWER(COALESCE($dataColumn, '')) NOT LIKE ?" }
        return "($selection) AND ($clause)" to (args + patterns.toTypedArray())
    }

    private fun globToRegex(glob: String): Regex {
        val sb = StringBuilder()
        for (c in glob) {
            when (c) {
                '*' -> sb.append(".*")
                '?' -> sb.append('.')
                else -> sb.append(Regex.escape(c.toString()))
            }
        }
        return Regex(sb.toString())
    }
}
