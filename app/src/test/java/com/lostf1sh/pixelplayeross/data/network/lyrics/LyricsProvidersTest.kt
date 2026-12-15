package com.lostf1sh.pixelplayeross.data.network.lyrics

import com.lostf1sh.pixelplayeross.utils.LyricsUtils
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

/** Parsers of the Metrolist lyrics providers, run on responses captured from the real services. */
class LyricsProvidersTest {

    private fun fixture(name: String): String =
        checkNotNull(javaClass.classLoader?.getResource("lyrics/$name")) { "missing fixture $name" }.readText()

    // BetterLyrics

    @Test
    fun `BetterLyrics response yields the ttml document`() {
        val ttml = BetterLyricsProvider.parseResponse(fixture("betterlyrics_blinding_lights.json"))
        assertNotNull(ttml)
        assertTrue(ttml!!.startsWith("<tt "))
    }

    @Test
    fun `BetterLyrics empty ttml is no lyrics`() {
        assertNull(BetterLyricsProvider.parseResponse("""{"ttml":""}"""))
    }

    @Test
    fun `BetterLyrics reads the global lyricOffset`() {
        val ttml = BetterLyricsProvider.parseResponse(fixture("betterlyrics_blinding_lights.json"))!!
        assertEquals(1.115, BetterLyricsProvider.lyricOffsetSeconds(ttml), 0.0001)
        assertEquals(0.0, BetterLyricsProvider.lyricOffsetSeconds("<tt></tt>"), 0.0)
    }

    @Test
    fun `BetterLyrics shifts line and word timestamps by the offset`() {
        val shifted = BetterLyricsProvider.shiftTimestamps("[00:27.39]v1:<00:27.39>I <00:27.54>been<00:27.74>", 1115)
        assertEquals("[00:28.50]v1:<00:28.50>I <00:28.65>been<00:28.85>", shifted)
        assertEquals("[00:00.00]x", BetterLyricsProvider.shiftTimestamps("[00:00.50]x", -2000))
        assertEquals("[00:01.00]x", BetterLyricsProvider.shiftTimestamps("[00:01.00]x", 0))
    }

    @Test
    fun `BetterLyrics ttml converts to word synced lyrics with the offset applied`() {
        val ttml = BetterLyricsProvider.parseResponse(fixture("betterlyrics_blinding_lights.json"))!!
        val lyrics = LyricsUtils.parseLyrics(BetterLyricsProvider.convert(ttml))
        val synced = lyrics.synced.orEmpty()
        assertTrue(synced.size > 10)
        val first = synced.first()
        assertEquals("I been tryna call", first.line)
        // begin 27.395 s in the document plus the 1.115 s lyricOffset
        assertEquals(28.51, first.time / 1000.0, 0.02)
        assertTrue(first.words.orEmpty().size >= 4)
        assertEquals(LyricsTimingKind.WORD_SYNCED, NeonExternalLyrics.timingKind(lyrics))
    }

    // SimpMusic

    @Test
    fun `SimpMusic picks the track closest to the song duration and drops the credit line`() {
        val lrc = SimpMusicLyricsProvider.parse(fixture("simpmusic_sample.json"), duration = 200_000)
        assertEquals("[00:27.40] I been tryna call\n[00:30.20] I've been on my own for long enough", lrc)
    }

    @Test
    fun `SimpMusic without a duration takes the first track`() {
        val lrc = SimpMusicLyricsProvider.parse(fixture("simpmusic_sample.json"), duration = null)
        assertEquals("[00:01.00] wrong cut", lrc!!.lines().first())
    }

    @Test
    fun `SimpMusic failure and empty data`() {
        assertThrows<IllegalStateException> { SimpMusicLyricsProvider.parse("""{"type":"error"}""", 1000) }
        assertNull(SimpMusicLyricsProvider.parse("""{"type":"success","data":[]}""", 1000))
        assertNull(SimpMusicLyricsProvider.parse("""{"type":"success","data":[{"durationSeconds":10}]}""", 10_000))
    }

    // KuGou

    @Test
    fun `KuGou search picks the candidate within the duration tolerance`() {
        val search = fixture("kugou_search.json")
        assertEquals(61230407L to "79BEF01E940F234E5B3F2FBB10B674B0", KuGouLyricsProvider.pickCandidate(search, 200))
        assertNull(KuGouLyricsProvider.pickCandidate(search, 260))
        assertEquals(61230407L, KuGouLyricsProvider.pickCandidate(search, 0)!!.first)
    }

    @Test
    fun `KuGou duration difference reads seconds or milliseconds`() {
        assertEquals(2.0, KuGouLyricsProvider.durationDiffSeconds(202, 200), 0.0001)
        assertEquals(2.0, KuGouLyricsProvider.durationDiffSeconds(202_000, 200), 0.0001)
    }

    @Test
    fun `KuGou download decodes, drops credits and unescapes text`() {
        val lrc = KuGouLyricsProvider.normalize(KuGouLyricsProvider.decodeDownload(fixture("kugou_download.json")))
        val lines = lrc.lines()
        assertFalse(lines.any { it.startsWith("[ti:") || it.contains("Composedby") })
        assertEquals("[00:14.07]Yeah", lines.first())
        assertTrue(lines.contains("[00:27.67]I've been tryna call"))
        assertTrue(lines.all { it.startsWith("[") })
        assertEquals(LyricsTimingKind.LINE_SYNCED, NeonExternalLyrics.timingKind(LyricsUtils.parseLyrics(lrc)))
    }

    @Test
    fun `KuGou keyword strips bracketed title parts and joins artists`() {
        val keyword = KuGouLyricsProvider.generateKeyword("夜に駆ける (Live)", "A, B & C.", "Album")
        assertEquals("夜に駆ける", keyword.title)
        assertEquals("A、B、C", keyword.artist)
        assertEquals("夜に駆ける - A、B、C Album", KuGouLyricsProvider.buildQuery(keyword))
    }

    // Limusic

    @Test
    fun `Limusic lines with word timings become enhanced LRC`() {
        val lrc = LimusicLyricsProvider.toEnhancedLrc(fixture("limusic_sample.json"), "4NRXx6U8ABQ")!!
        val lyrics = LyricsUtils.parseLyrics(lrc)
        val synced = lyrics.synced.orEmpty()
        assertEquals(2, synced.size)
        assertEquals("I been tryna call", synced[0].line)
        assertEquals(27390, synced[0].time) // LRC keeps hundredths
        assertEquals(4, synced[0].words.orEmpty().size)
        assertEquals(1, synced[0].voice)
        assertEquals("on my own", synced[1].line)
    }

    @Test
    fun `Limusic rejects another video, instrumentals and empty lyrics`() {
        val body = fixture("limusic_sample.json")
        assertNull(LimusicLyricsProvider.toEnhancedLrc(body, "AAAAAAAAAAA"))
        assertNull(LimusicLyricsProvider.toEnhancedLrc("""{"video_id":"x","instrumental":true,"lines":[]}""", "x"))
        assertNull(LimusicLyricsProvider.toEnhancedLrc("""{"video_id":"x","lines":[]}""", "x"))
    }

    // Provider loop

    @Test
    fun `pickBest stops at the first word synced result`() = runBlocking {
        val calls = mutableListOf<String>()
        val result = NeonExternalLyrics.pickBest(listOf("line", "word", "later")) { name ->
            calls += name
            when (name) {
                "line" -> "[00:01.00]hello\n[00:02.00]world"
                "word" -> "[00:01.00]<00:01.00>hel<00:01.40>lo <00:01.80>world\n[00:03.00]<00:03.00>x<00:03.50>"
                else -> "[00:01.00]never"
            }
        }
        assertEquals(listOf("line", "word"), calls)
        assertEquals(LyricsTimingKind.WORD_SYNCED, NeonExternalLyrics.timingKind(result!!.first))
    }

    @Test
    fun `pickBest keeps the earlier provider on a tie and skips failures`() = runBlocking {
        val result = NeonExternalLyrics.pickBest(listOf("broken", "empty", "first", "second")) { name ->
            when (name) {
                "broken" -> throw java.io.IOException("down")
                "empty" -> null
                "first" -> "[00:01.00]one"
                else -> "[00:01.00]two"
            }
        }
        assertEquals("[00:01.00]one", result!!.second)
    }

    @Test
    fun `pickBest returns null when nobody has lyrics`() = runBlocking {
        assertNull(NeonExternalLyrics.pickBest(listOf("a")) { null })
    }
}
