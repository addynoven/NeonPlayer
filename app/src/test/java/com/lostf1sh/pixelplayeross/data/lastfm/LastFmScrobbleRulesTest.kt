package com.lostf1sh.pixelplayeross.data.lastfm

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LastFmScrobbleRulesTest {
    @Test
    fun `short tracks under 30 seconds never scrobble`() {
        assertNull(LastFmScrobbleRules.thresholdMs(29_999L))
        assertFalse(LastFmScrobbleRules.meetsThreshold(29_000L, 29_999L))
    }

    @Test
    fun `unknown duration never scrobbles`() {
        assertNull(LastFmScrobbleRules.thresholdMs(0L))
        assertFalse(LastFmScrobbleRules.meetsThreshold(600_000L, 0L))
    }

    @Test
    fun `threshold is half the track up to three minutes`() {
        assertEquals(15_000L, LastFmScrobbleRules.thresholdMs(30_000L))
        assertEquals(90_000L, LastFmScrobbleRules.thresholdMs(180_000L))
        assertEquals(180_000L, LastFmScrobbleRules.thresholdMs(360_000L))
        assertEquals(180_000L, LastFmScrobbleRules.thresholdMs(3_600_000L))
    }

    @Test
    fun `meets threshold at the boundary`() {
        assertFalse(LastFmScrobbleRules.meetsThreshold(89_999L, 180_000L))
        assertTrue(LastFmScrobbleRules.meetsThreshold(90_000L, 180_000L))
    }

    @Test
    fun `backoff doubles then caps at six hours`() {
        val t = 1_000_000L
        assertEquals(t + 30_000L, LastFmScrobbleRules.nextAttemptAt(t, 1, null, seed = 0))
        assertEquals(t + 60_000L, LastFmScrobbleRules.nextAttemptAt(t, 2, null, seed = 0))
        assertEquals(t + LastFmScrobbleRules.MAX_RETRY_MS, LastFmScrobbleRules.nextAttemptAt(t, 40, null, seed = 0))
    }

    @Test
    fun `retry after wins when longer and jitter is bounded`() {
        val t = 5_000L
        assertEquals(t + 600_000L, LastFmScrobbleRules.nextAttemptAt(t, 1, 600_000L, seed = 0))
        val jittered = LastFmScrobbleRules.nextAttemptAt(t, 1, null, seed = -1)
        assertTrue(jittered in (t + 30_000L)..(t + 40_000L))
    }
}
