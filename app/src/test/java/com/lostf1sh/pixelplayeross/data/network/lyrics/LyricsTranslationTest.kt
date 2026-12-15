package com.lostf1sh.pixelplayeross.data.network.lyrics

import com.lostf1sh.pixelplayeross.data.model.SyncedLine
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.util.Locale

/** Translation and romanization, on responses captured from Google Translate and DeepL. */
class LyricsTranslationTest {

    private fun fixture(name: String): String =
        checkNotNull(javaClass.classLoader?.getResource("lyrics/$name")) { "missing fixture $name" }.readText()

    private val markers = listOf("__METROLIST_LINE_1__")

    @Test
    fun `Google translation response gives text, romanization and detected language`() {
        val parsed = LyricsTranslationClient.parseGoogleTranslation(fixture("google_translate_ja.json"))
        assertEquals("ja", parsed.sourceLanguage)
        assertTrue(parsed.translated.startsWith("run at night\n"))
        assertTrue(parsed.romanized!!.startsWith("Yoru ni kakeru"))
        val split = LyricsTranslationClient.splitByMarkers(parsed.translated, markers)!!
        assertEquals(listOf("run at night", "A world of only goodbye"), split)
    }

    @Test
    fun `Google romanization response splits on the bar separator`() {
        assertEquals(
            listOf("Privet mir", "annyeonghaseyo"),
            LyricsTranslationClient.parseGoogleRomanization(fixture("google_romanize.json"))
        )
    }

    @Test
    fun `DeepL keyless response and payload`() {
        assertEquals(listOf("Hello, World"), LyricsTranslationClient.parseDeepLResponse(fixture("deepl_keyless.json"), 1))
        assertThrows<IllegalStateException> { LyricsTranslationClient.parseDeepLResponse(fixture("deepl_keyless.json"), 2) }
        val payload = LyricsTranslationClient.buildDeepLPayload(listOf("a", "b"), "zh-TW", "id-1")
        assertTrue(payload.contains(""""target_lang":"zh-Hant""""))
        assertTrue(payload.contains(""""text":["a","b"]"""))
        assertTrue(payload.contains(""""instance_id":"id-1""""))
    }

    @Test
    fun `batches keep blank lines in place and respect the size limit`() = runBlocking {
        val batches = mutableListOf<List<String>>()
        val out = LyricsTranslationClient.translateInBatches(listOf("aaaa", "", "bbbb", "cccc"), maxBatchCharacters = 8) { batch ->
            batches += batch
            batch.map { it.uppercase() }
        }
        assertEquals(listOf(listOf("aaaa", "bbbb"), listOf("cccc")), batches)
        assertEquals(listOf("AAAA", "", "BBBB", "CCCC"), out)
        assertThrows<IllegalStateException> {
            runBlocking { LyricsTranslationClient.translateInBatches(listOf("too long"), 3) { it } }
        }
    }

    @Test
    fun `split by markers fails when a marker is missing`() {
        assertNull(LyricsTranslationClient.splitByMarkers("one two", markers))
        assertEquals(listOf("one"), LyricsTranslationClient.splitByMarkers(" one ", emptyList()))
    }

    @Test
    fun `latin script check`() {
        assertTrue(LyricsTranslationClient.isPurelyLatinScript("Hello, world 123!"))
        assertFalse(LyricsTranslationClient.isPurelyLatinScript("مرحبا"))
        assertFalse(LyricsTranslationClient.isPurelyLatinScript("café"))
    }

    @Test
    fun `target language follows the device unless configured`() {
        assertEquals("fr", NeonLyricsTranslator.resolveTarget("", Locale.FRANCE))
        assertEquals("zh-TW", NeonLyricsTranslator.resolveTarget("", Locale.TAIWAN))
        assertEquals("zh-CN", NeonLyricsTranslator.resolveTarget("", Locale.SIMPLIFIED_CHINESE))
        assertEquals("ja", NeonLyricsTranslator.resolveTarget("ja", Locale.FRANCE))
        assertEquals("en", NeonLyricsTranslator.resolveTarget("", Locale.ROOT))
    }

    @Test
    fun `same language detection ignores region but not Chinese script`() {
        assertTrue(NeonLyricsTranslator.isSameLanguage("en", "en-GB"))
        assertTrue(NeonLyricsTranslator.isSameLanguage("zh-CN", "zh-CN"))
        assertFalse(NeonLyricsTranslator.isSameLanguage("zh-CN", "zh-TW"))
        assertFalse(NeonLyricsTranslator.isSameLanguage("ja", "en"))
        assertFalse(NeonLyricsTranslator.isSameLanguage(null, "en"))
    }

    @Test
    fun `translation is attached to lines and skipped when it repeats the lyric`() {
        val lines = listOf(SyncedLine(1000, "夜に駆ける"), SyncedLine(2000, "Yeah"), SyncedLine(3000, "さよなら"))
        val out = NeonLyricsTranslator.applyTranslation(lines, listOf("run at night", "yeah", "goodbye"))!!
        assertEquals("run at night", out[0].translation)
        assertNull(out[1].translation)
        assertEquals("goodbye", out[2].translation)
        assertNull(NeonLyricsTranslator.applyTranslation(lines, listOf("only one")))
        assertNull(NeonLyricsTranslator.applyTranslation(lines, emptyList()))
        assertNull(NeonLyricsTranslator.applyTranslation(listOf(SyncedLine(0, "Yeah")), listOf("yeah")))
    }

    @Test
    fun `online romanization fills only the lines that were sent`() {
        val lines = listOf(SyncedLine(0, "مرحبا"), SyncedLine(1000, "Hello"), SyncedLine(2000, "سلام", romanization = "salam"))
        val sent = listOf("مرحبا", "", "")
        val out = NeonLyricsTranslator.applyRomanization(lines, sent, listOf("marhaba", "Hello", "salam"))!!
        assertEquals("marhaba", out[0].romanization)
        assertNull(out[1].romanization)
        assertEquals("salam", out[2].romanization)
    }

    @Test
    fun `cache key changes with service, language and text`() {
        val base = NeonLyricsTranslator.cacheKey("t", "google", "en", listOf("a", "b"))
        assertEquals(base, NeonLyricsTranslator.cacheKey("t", "google", "en", listOf("a", "b")))
        assertFalse(base == NeonLyricsTranslator.cacheKey("t", "deepl", "en", listOf("a", "b")))
        assertFalse(base == NeonLyricsTranslator.cacheKey("t", "google", "fr", listOf("a", "b")))
        assertFalse(base == NeonLyricsTranslator.cacheKey("t", "google", "en", listOf("ab")))
    }
}
