package com.lostf1sh.pixelplayeross.data.youtube.filter

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ContentFilterRulesTest {
    private val explicit = YouTubeContentFlags(explicit = true, aiGenerated = false)
    private val clean = YouTubeContentFlags(explicit = false, aiGenerated = false)
    private val ai = YouTubeContentFlags(explicit = false, aiGenerated = true)

    private fun blocked(
        flags: YouTubeContentFlags?,
        explicitOnly: Boolean = false,
        sfw: Boolean = false,
        hideAi: Boolean = false,
        onList: Boolean = false
    ) = ContentFilterRules.isBlocked(flags, explicitOnly, sfw, hideAi, onList)

    @Test
    fun `no filter blocks nothing`() {
        assertFalse(blocked(explicit))
        assertFalse(blocked(clean))
        assertFalse(blocked(ai))
    }

    @Test
    fun `explicit only keeps explicit songs`() {
        assertFalse(blocked(explicit, explicitOnly = true))
        assertTrue(blocked(clean, explicitOnly = true))
    }

    @Test
    fun `sfw hides explicit songs`() {
        assertTrue(blocked(explicit, sfw = true))
        assertFalse(blocked(clean, sfw = true))
    }

    @Test
    fun `explicit only wins over sfw like Metrolist`() {
        assertFalse(blocked(explicit, explicitOnly = true, sfw = true))
        assertTrue(blocked(clean, explicitOnly = true, sfw = true))
    }

    @Test
    fun `ai label and blocklist both hide`() {
        assertTrue(blocked(ai, hideAi = true))
        assertTrue(blocked(clean, hideAi = true, onList = true))
        assertFalse(blocked(ai, hideAi = false))
        assertFalse(blocked(clean, hideAi = false, onList = true))
    }

    @Test
    fun `unknown flags fail open but the blocklist still applies`() {
        assertFalse(blocked(null, explicitOnly = true))
        assertFalse(blocked(null, sfw = true, hideAi = true))
        assertTrue(blocked(null, hideAi = true, onList = true))
    }

    @Test
    fun `result lists keep order`() {
        val kept = listOf(explicit to "a", clean to "b", explicit to "c").filterNot { blocked(it.first, explicitOnly = true) }
        assertEquals(listOf("a", "c"), kept.map { it.second })
    }
}
