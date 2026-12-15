/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * Ported from Metrolist (GPL-3.0): LyricsTranslationClient.kt, LyricsRepository.kt (translation flow).
 * Metrolist translates the lyric lines with the selected provider, skips lines that are already in
 * the target language, and shows the result under each line. This file does the same on top of
 * NeonPlayer's `SyncedLine.translation` and `SyncedLine.romanization` fields, which the lyrics
 * sheet already displays behind its translation and romanization toggles.
 */
package com.lostf1sh.pixelplayeross.data.network.lyrics

import android.content.Context
import com.google.gson.Gson
import com.lostf1sh.pixelplayeross.data.model.Lyrics
import com.lostf1sh.pixelplayeross.data.model.SyncedLine
import com.lostf1sh.pixelplayeross.data.neon.LyricsTranslationService
import com.lostf1sh.pixelplayeross.data.neon.NeonLyricsSettings
import com.lostf1sh.pixelplayeross.utils.MultiLangRomanizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import timber.log.Timber
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit

/** A finished run, as saved on disk so a song is translated once per language and service. */
internal data class StoredTranslation(
    val translated: List<String>? = null,
    val romanized: List<String?>? = null
)

/**
 * Adds machine translation (and Google romanization for scripts the local romanizer lacks) to a
 * song's synced lyrics. Off by default; see [NeonLyricsSettings].
 */
object NeonLyricsTranslator {
    private const val TAG = "NeonLyricsTranslator"
    private const val FOLDER = "neon_lyrics_translation"

    /** Codes offered in settings; the first entry, empty, means the device language. */
    val targetLanguages = listOf(
        "en", "es", "fr", "de", "it", "pt", "ru", "ja", "ko", "zh-CN", "zh-TW",
        "ar", "hi", "bn", "tr", "vi", "th", "id", "pl", "nl", "sv", "uk"
    )

    private var appContext: Context? = null
    private val gson = Gson()
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .callTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    fun attach(context: Context) {
        appContext = context.applicationContext
    }

    /** The lyrics with translation and romanization filled in, or null when nothing changed. */
    suspend fun enrich(lyrics: Lyrics?): Lyrics? {
        val source = lyrics ?: return null
        val synced = source.synced?.takeIf { it.isNotEmpty() } ?: return null
        val translate = NeonLyricsSettings.translate.value
        val romanizeOnline = NeonLyricsSettings.romanizeOnline.value
        if (!translate && !romanizeOnline) return null
        return withContext(Dispatchers.IO) {
            try {
                var result: List<SyncedLine> = synced
                if (translate && synced.none { !it.translation.isNullOrBlank() }) {
                    translateLines(result)?.let { result = it }
                }
                if (romanizeOnline) {
                    romanizeLines(result)?.let { result = it }
                }
                if (result === synced) null else source.copy(synced = result)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.tag(TAG).w(e, "Lyrics translation failed")
                null
            }
        }
    }

    private suspend fun translateLines(lines: List<SyncedLine>): List<SyncedLine>? {
        val target = resolveTarget(NeonLyricsSettings.translateTarget.value, Locale.getDefault())
        val service = NeonLyricsSettings.translateService.value
        val texts = lines.map { it.line }
        val key = cacheKey("t", service.id, target, texts)
        val stored = readStored(key) ?: run {
            val translator = LyricsTranslationClient(client)
            val result = when (service) {
                LyricsTranslationService.GOOGLE -> translator.translateWithGoogle(texts, target)
                LyricsTranslationService.DEEPL -> translator.translateWithDeepLKeyless(texts, target)
            }.getOrThrow()
            // Google tells us what language the lyrics are in; nothing to show when it is the target.
            val sameLanguage = isSameLanguage(result.sourceLanguage, target)
            StoredTranslation(translated = if (sameLanguage) emptyList() else result.translatedLines)
                .also { writeStored(key, it) }
        }
        return applyTranslation(lines, stored.translated)
    }

    private suspend fun romanizeLines(lines: List<SyncedLine>): List<SyncedLine>? {
        // Lines the local romanizer already handled, or that are Latin, are left alone.
        val missing = lines.map { line ->
            line.line.takeIf { line.romanization.isNullOrBlank() && needsOnlineRomanization(it) }.orEmpty()
        }
        if (missing.all { it.isBlank() }) return null
        val key = cacheKey("r", "google", "", missing)
        val stored = readStored(key) ?: run {
            val result = LyricsTranslationClient(client).romanizeWithGoogle(missing).getOrThrow()
            StoredTranslation(romanized = result.romanizedLines).also { writeStored(key, it) }
        }
        return applyRomanization(lines, missing, stored.romanized)
    }

    /** Non-Latin text the built-in romanizer has no rules for (Arabic, Thai, Greek, Hebrew, ...). */
    internal fun needsOnlineRomanization(text: String): Boolean =
        text.isNotBlank() &&
            !LyricsTranslationClient.isPurelyLatinScript(text) &&
            !MultiLangRomanizer.isScriptThatNeedsRomanization(text)

    internal fun resolveTarget(configured: String, locale: Locale): String {
        if (configured.isNotBlank()) return configured
        return when (locale.language) {
            "zh" -> if (locale.country in setOf("TW", "HK", "MO")) "zh-TW" else "zh-CN"
            "" -> "en"
            else -> locale.language
        }
    }

    internal fun isSameLanguage(detected: String?, target: String): Boolean =
        detected != null && detected.substringBefore('-').equals(target.substringBefore('-'), ignoreCase = true) &&
            // Chinese variants share a base code but are not the same script; keep the translation.
            !(target.startsWith("zh", ignoreCase = true) && !detected.equals(target, ignoreCase = true))

    /** Puts [translated] on the lines. A line whose translation equals the lyric itself gets none. */
    internal fun applyTranslation(lines: List<SyncedLine>, translated: List<String>?): List<SyncedLine>? {
        if (translated.isNullOrEmpty() || translated.size != lines.size) return null
        val out = lines.mapIndexed { index, line ->
            val text = translated[index].trim()
            if (text.isBlank() || text.equals(line.line.trim(), ignoreCase = true)) line else line.copy(translation = text)
        }
        return out.takeIf { changed -> changed.zip(lines).any { (a, b) -> a !== b } }
    }

    /** [sent] holds the text asked about for each line, blank for lines that were not sent. */
    internal fun applyRomanization(lines: List<SyncedLine>, sent: List<String>, romanized: List<String?>?): List<SyncedLine>? {
        if (romanized == null || romanized.size != lines.size) return null
        val out = lines.mapIndexed { index, line ->
            val text = romanized[index]?.trim()
            if (sent[index].isBlank() || text.isNullOrBlank() || text == line.line.trim()) line else line.copy(romanization = text)
        }
        return out.takeIf { changed -> changed.zip(lines).any { (a, b) -> a !== b } }
    }

    internal fun cacheKey(kind: String, service: String, target: String, texts: List<String>): String {
        val digest = MessageDigest.getInstance("SHA-1")
        digest.update("$kind|$service|$target|".toByteArray())
        texts.forEach { digest.update(it.toByteArray()); digest.update(0) }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun cacheFile(key: String): File? =
        appContext?.let { File(File(it.filesDir, FOLDER).apply { mkdirs() }, "$key.json") }

    private fun readStored(key: String): StoredTranslation? = runCatching {
        cacheFile(key)?.takeIf { it.isFile }?.readText()?.let { gson.fromJson(it, StoredTranslation::class.java) }
    }.getOrNull()

    private fun writeStored(key: String, value: StoredTranslation) {
        runCatching { cacheFile(key)?.writeText(gson.toJson(value)) }
    }
}
