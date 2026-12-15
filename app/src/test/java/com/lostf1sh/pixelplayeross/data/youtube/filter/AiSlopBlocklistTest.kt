package com.lostf1sh.pixelplayeross.data.youtube.filter

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AiSlopBlocklistTest {
    // Shape copied from the head of the real list (aislist_blocklist.txt): "!" comments, then @handles and UC ids.
    private val sample = """
        ! AI Block Community Blocklist (High Confidence)
        ! Title: AISList - Blocklist
        !
        @ChickofHonor-l
        @chickofhonor-t3ii
        UCabcdefghijklmnopqrstuv
        not a channel
    """.trimIndent()

    @Test
    fun `parses handles and channel ids, lowercased, skipping comments`() {
        assertEquals(setOf("@chickofhonor-l", "@chickofhonor-t3ii", "ucabcdefghijklmnopqrstuv"), AiSlopBlocklist.parse(sample))
    }

    @Test
    fun `matches by channel id or by name as handle`() {
        val entries = AiSlopBlocklist.parse(sample)
        assertTrue(AiSlopBlocklist.matches(entries, "UCabcdefghijklmnopqrstuv", null))
        assertTrue(AiSlopBlocklist.matches(entries, null, " ChickofHonor-l "))
        assertFalse(AiSlopBlocklist.matches(entries, null, "Daft Punk"))
        assertFalse(AiSlopBlocklist.matches(emptySet(), "x", "y"))
    }

    @Test
    fun `empty or oversized downloads are rejected`() {
        assertThrows(IllegalStateException::class.java) { AiSlopBlocklist.parseDownloaded("! only comments") }
        assertThrows(IllegalStateException::class.java) { AiSlopBlocklist.checkDeclaredSize(AiSlopBlocklist.MAX_RESPONSE_CHARACTERS + 1L) }
    }
}
