/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * Ported from Metrolist (GPL-3.0): LyricsTranslationClient.kt
 * Only the keyless providers are ported (Google Translate and DeepL keyless), together with
 * Google romanization. Metrolist's AI providers need an API key and are not included.
 */
package com.lostf1sh.pixelplayeross.data.network.lyrics

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.UUID

/** What Google Translate returned for a batch: the translation, its romanization, and the detected source language. */
data class GoogleTranslation(
    val translated: String,
    val romanized: String?,
    val sourceLanguage: String?
)

/** Per-line result of a translation run. */
data class LyricsTranslationResult(
    val translatedLines: List<String>? = null,
    val romanizedLines: List<String>? = null,
    /** Language code Google detected for the lyrics, when known. */
    val sourceLanguage: String? = null
)

class LyricsTranslationClient(private val client: OkHttpClient) {
    private val deepLInstanceId = UUID.randomUUID().toString()

    suspend fun translateWithGoogle(lines: List<String>, targetLanguage: String): Result<LyricsTranslationResult> =
        runCatchingCancellable {
            val allTranslated = mutableListOf<String>()
            val allRomanized = mutableListOf<String>()
            var detected: String? = null
            translateInBatches(lines, maxBatchCharacters = 1_200) { batch ->
                val markers = List((batch.size - 1).coerceAtLeast(0)) { "__METROLIST_LINE_${it + 1}__" }
                val input = batch
                    .mapIndexed { index, line -> line + markers.getOrNull(index)?.let { "\n$it\n" }.orEmpty() }
                    .joinToString("")
                val first = translateGoogleText(input, targetLanguage)
                detected = detected ?: first.sourceLanguage
                val splitTranslated = splitByMarkers(first.translated, markers)
                    ?: batch.map { translateGoogleText(it, targetLanguage).translated }
                val splitRomanized = first.romanized?.let { splitByMarkers(it, markers) }
                allTranslated.addAll(splitTranslated)
                if (splitRomanized != null) allRomanized.addAll(splitRomanized)
                splitTranslated
            }
            LyricsTranslationResult(
                translatedLines = allTranslated,
                romanizedLines = allRomanized.takeIf { it.size == allTranslated.size },
                sourceLanguage = detected
            )
        }

    suspend fun translateWithDeepLKeyless(lines: List<String>, targetLanguage: String): Result<LyricsTranslationResult> =
        runCatchingCancellable {
            val translated = translateInBatches(lines, maxBatchCharacters = 1_400) { batch ->
                val payload = buildDeepLPayload(batch, targetLanguage, deepLInstanceId)
                val request = Request.Builder()
                    .url("https://oneshot-free.www.deepl.com/v1/translate")
                    .header("Origin", "chrome-extension://cofdbpoegempjloogbagkncekinflcnj")
                    .header("Authorization", "None")
                    .post(payload.toRequestBody("application/json".toMediaType()))
                    .build()
                val body = execute(request, "DeepL keyless")
                parseDeepLResponse(body, batch.size)
            }
            LyricsTranslationResult(translatedLines = translated)
        }

    /** Port of `romanizeWithGoogle`: asks Google for a Latin transliteration of every non-Latin line. */
    suspend fun romanizeWithGoogle(lines: List<String>): Result<LyricsTranslationResult> =
        runCatchingCancellable {
            val results = mutableMapOf<Int, String>()
            val validIndices = mutableListOf<Int>()
            val textsToFetch = mutableListOf<String>()
            lines.forEachIndexed { index, text ->
                if (text.isNotBlank() && !isPurelyLatinScript(text)) {
                    validIndices.add(index)
                    textsToFetch.add(text)
                }
            }
            if (textsToFetch.isEmpty()) return@runCatchingCancellable LyricsTranslationResult(romanizedLines = lines)

            val batchSize = 50
            for (i in textsToFetch.indices step batchSize) {
                currentCoroutineContext().ensureActive()
                val batch = textsToFetch.subList(i, (i + batchSize).coerceAtMost(textsToFetch.size))
                val form = FormBody.Builder()
                    .add("client", "gtx").add("sl", "auto").add("tl", "la").add("dt", "rm")
                    .add("q", batch.joinToString("|"))
                    .build()
                val body = execute(googleRequest(form), "Google romanization")
                val split = parseGoogleRomanization(body)
                if (split.size != batch.size || split.any(String::isBlank)) {
                    throw IOException("Google returned incomplete romanization")
                }
                batch.indices.forEach { results[validIndices[i + it]] = split[it] }
            }
            LyricsTranslationResult(romanizedLines = lines.mapIndexed { index, text -> results[index] ?: text })
        }

    private suspend fun translateGoogleText(text: String, targetLanguage: String): GoogleTranslation {
        val form = FormBody.Builder()
            .add("client", "gtx").add("sl", "auto").add("tl", targetLanguage)
            .add("dt", "t").add("dt", "rm")
            .add("q", text)
            .build()
        return parseGoogleTranslation(execute(googleRequest(form), "Google Translate"))
    }

    private fun googleRequest(form: FormBody) =
        Request.Builder().url("https://translate.googleapis.com/translate_a/single").post(form).build()

    private suspend fun execute(request: Request, name: String): String = withContext(Dispatchers.IO) {
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("$name request failed (${response.code})")
            response.body?.string().orEmpty()
        }
    }

    companion object {
        /** Port of `translateGoogleText`'s response handling. */
        internal fun parseGoogleTranslation(body: String): GoogleTranslation {
            val root = JsonParser.parseString(body).asJsonArray
            val firstArr = root.firstOrNull()?.takeIf { it.isJsonArray }?.asJsonArray
                ?: return GoogleTranslation("", null, null)
            val translated = firstArr.mapNotNull { segment ->
                runCatching { segment.asJsonArray.firstOrNull()?.stringOrNull() }.getOrNull()
            }.joinToString("")

            var romanized: String? = null
            for (element in firstArr) {
                val arr = runCatching { element.asJsonArray }.getOrNull() ?: continue
                if (arr.size() >= 3 && arr[0].stringOrNull() == null) {
                    val candidate = arr.getOrNull(2)?.stringOrNull() ?: arr.getOrNull(3)?.stringOrNull()
                    if (!candidate.isNullOrBlank()) {
                        romanized = candidate
                        break
                    }
                }
            }
            // Google puts the language it detected for the input at index 2 of the root array.
            val source = root.getOrNull(2)?.stringOrNull()
            return GoogleTranslation(translated, romanized, source)
        }

        /** Port of `romanizeWithGoogle`'s response handling: the `|` separated transliterations. */
        internal fun parseGoogleRomanization(body: String): List<String> {
            val root = JsonParser.parseString(body).asJsonArray
            val firstArr = root.firstOrNull()?.takeIf { it.isJsonArray }?.asJsonArray
            val full = firstArr
                ?.mapNotNull { segment ->
                    val arr = segment.asJsonArray
                    arr.getOrNull(3)?.stringOrNull() ?: arr.getOrNull(2)?.stringOrNull() ?: arr.getOrNull(0)?.stringOrNull()
                }
                ?.joinToString("")
                .orEmpty()
            return full.replace(Regex("\\s*\\|\\s*"), "|").split("|").map(String::trim)
        }

        internal fun buildDeepLPayload(batch: List<String>, targetLanguage: String, instanceId: String): String {
            val text = JsonArray().also { array -> batch.forEach(array::add) }
            val app = JsonObject().apply {
                addProperty("app_version", "1.59.0")
                addProperty("app_build", "10059000")
                addProperty("app_name", "chromeExtension")
                addProperty("os", "macOS")
                addProperty("os_version", "10.15.7")
                addProperty("device", "MacIntel")
                addProperty("instance_id", instanceId)
            }
            return JsonObject().apply {
                add("text", text)
                addProperty("target_lang", deepLTargetLanguage(targetLanguage))
                addProperty("usage_type", "translate")
                add("app_information", app)
            }.toString()
        }

        internal fun parseDeepLResponse(body: String, expected: Int): List<String> {
            val translations = JsonParser.parseString(body).asJsonObject["translations"]?.asJsonArray
                ?.mapNotNull { it.asJsonObject["text"]?.stringOrNull() }
                .orEmpty()
            check(translations.size == expected) { "DeepL returned an incomplete translation" }
            return translations
        }

        /** Port of `resolveDeepLTargetLanguage` without the content-country refinement. */
        internal fun deepLTargetLanguage(code: String): String = when (code.lowercase()) {
            "zh-cn", "zh-hans" -> "zh-Hans"
            "zh-tw", "zh-hant" -> "zh-Hant"
            else -> code
        }

        internal fun isPurelyLatinScript(text: String): Boolean {
            if (text.isBlank()) return true
            return text.all { char ->
                char.isWhitespace() || char in 'a'..'z' || char in 'A'..'Z' || char in '0'..'9' ||
                    char in "!\"#$%&'()*+,-./:;<=>?@[\\]^_`{|}~"
            }
        }

        /** Runs [translateBatch] on character-limited batches of the non-blank lines, keeping blanks in place. */
        internal suspend fun translateInBatches(
            lines: List<String>,
            maxBatchCharacters: Int,
            translateBatch: suspend (List<String>) -> List<String>
        ): List<String> {
            val translated = MutableList(lines.size) { "" }
            val nonBlank = lines.withIndex().filter { it.value.isNotBlank() }
            var cursor = 0
            while (cursor < nonBlank.size) {
                currentCoroutineContext().ensureActive()
                val batch = mutableListOf<IndexedValue<String>>()
                var characters = 0
                while (cursor < nonBlank.size) {
                    val candidate = nonBlank[cursor]
                    check(candidate.value.length <= maxBatchCharacters) { "A lyric line is too long to translate safely" }
                    if (batch.isNotEmpty() && characters + candidate.value.length > maxBatchCharacters) break
                    batch += candidate
                    characters += candidate.value.length
                    cursor++
                }
                val batchResult = translateBatch(batch.map { it.value })
                check(batchResult.size == batch.size) { "Translation provider returned an incomplete response" }
                batch.forEachIndexed { index, original -> translated[original.index] = batchResult[index].trim() }
            }
            return translated
        }

        internal fun splitByMarkers(translated: String, markers: List<String>): List<String>? {
            if (markers.isEmpty()) return listOf(translated.trim())
            val parts = mutableListOf<String>()
            var remaining = translated
            markers.forEach { marker ->
                val markerIndex = remaining.indexOf(marker)
                if (markerIndex < 0) return null
                parts += remaining.substring(0, markerIndex).trim()
                remaining = remaining.substring(markerIndex + marker.length)
            }
            parts += remaining.trim()
            return parts
        }

        private fun JsonElement.stringOrNull(): String? =
            if (isJsonPrimitive && asJsonPrimitive.isString) asString else null

        private fun JsonArray.getOrNull(index: Int): JsonElement? = if (index in 0 until size()) get(index) else null

        private suspend fun <T> runCatchingCancellable(block: suspend () -> T): Result<T> =
            try {
                Result.success(block())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
    }
}
