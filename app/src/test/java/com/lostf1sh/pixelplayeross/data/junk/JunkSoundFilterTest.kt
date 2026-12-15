package com.lostf1sh.pixelplayeross.data.junk

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class JunkSoundFilterTest {

    @Test
    fun `whatsapp voice notes and recordings are junk`() {
        listOf(
            "/storage/emulated/0/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Voice Notes/202401/PTT-20240101-WA0001.opus",
            "/storage/emulated/0/Android/media/com.whatsapp.w4b/WhatsApp Business/Media/WhatsApp Business Voice Notes/x.opus",
            "/storage/emulated/0/WhatsApp/Media/WhatsApp Audio/AUD-20240101-WA0002.mp3",
            "/storage/emulated/0/Download/PTT-20240101-WA0003.opus"
        ).forEach { assertTrue(JunkSoundFilter.isJunkPath(it), it) }
    }

    @Test
    fun `telegram audio and system sounds are junk`() {
        listOf(
            "/storage/emulated/0/Telegram/Telegram Audio/song.mp3",
            "/storage/emulated/0/Ringtones/a.ogg",
            "/storage/emulated/0/Alarms/b.ogg",
            "/storage/emulated/0/Notifications/c.ogg",
            "/storage/emulated/0/Call Recordings/d.m4a",
            "/storage/emulated/0/Recordings/Call/e.m4a"
        ).forEach { assertTrue(JunkSoundFilter.isJunkPath(it), it) }
    }

    @Test
    fun `normal music is kept`() {
        listOf(
            "/storage/emulated/0/Music/Artist/Album/01 Song.mp3",
            "/storage/emulated/0/Download/AUD-song.mp3",
            "/storage/emulated/0/Music/AUD-20240101-WA0002.mp3",
            "/storage/emulated/0/Download/AUD-20240101-WA0002.m4a",
            "/storage/emulated/0/Music/Sounds of Alarms Band/track.flac",
            "/storage/emulated/0/Music/WhatsApp Tribute/track.mp3"
        ).forEach { assertFalse(JunkSoundFilter.isJunkPath(it), it) }
        assertFalse(JunkSoundFilter.isJunkPath(null))
        assertFalse(JunkSoundFilter.isJunkPath(""))
    }

    @Test
    fun `aud wa name is junk only inside a whatsapp folder`() {
        assertFalse(JunkSoundFilter.isJunkPath("/storage/emulated/0/Music/AUD-20240101-WA0002.mp3"))
        assertTrue(JunkSoundFilter.isJunkPath("/storage/emulated/0/WhatsApp/Media/WhatsApp Audio/AUD-20240101-WA0002.mp3"))
        assertTrue(JunkSoundFilter.isJunkPath("/storage/emulated/0/WhatsApp/AUD-20240101-WA0002.mp3"))
    }

    @Test
    fun `matching ignores case`() {
        assertTrue(JunkSoundFilter.isJunkPath("/sdcard/RINGTONES/x.mp3"))
    }

    @Test
    fun `disabled filter leaves the selection untouched`() {
        val (sel, args) = JunkSoundFilter.apply("a = ?", arrayOf("1"), isEnabled = false)
        assertEquals("a = ?", sel)
        assertArrayEquals(arrayOf("1"), args)
    }

    @Test
    fun `enabled filter adds one placeholder per pattern`() {
        val (sel, args) = JunkSoundFilter.apply("a = ?", arrayOf("1"), dataColumn = "_data", isEnabled = true)
        assertEquals(sel.count { it == '?' }, args.size)
        assertEquals("1", args.first())
        assertTrue(args.drop(1).all { it == it.lowercase() })
        assertTrue(sel.startsWith("(a = ?) AND ("))
    }
}
