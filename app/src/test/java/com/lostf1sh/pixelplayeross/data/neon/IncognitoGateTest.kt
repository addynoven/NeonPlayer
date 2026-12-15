package com.lostf1sh.pixelplayeross.data.neon

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class IncognitoGateTest {
    @AfterEach
    fun reset() {
        IncognitoGate.enabled = false
    }

    @Test
    fun `recording is allowed by default`() {
        assertTrue(IncognitoGate.canRecord())
    }

    @Test
    fun `incognito blocks recording`() {
        IncognitoGate.enabled = true
        assertFalse(IncognitoGate.canRecord())
        IncognitoGate.enabled = false
        assertTrue(IncognitoGate.canRecord())
    }

    @Test
    fun `explicit flag overrides the process-wide state`() {
        assertFalse(IncognitoGate.canRecord(incognito = true))
        assertTrue(IncognitoGate.canRecord(incognito = false))
    }
}
