package com.lostf1sh.pixelplayeross.data.resume

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ResumePolicyTest {
    private val min = 60_000L

    @Test
    fun `under five seconds starts fresh`() {
        assertNull(ResumePolicy.resumePosition(4_999, 3 * min))
        assertEquals(5_000L, ResumePolicy.resumePosition(5_000, 3 * min))
    }

    @Test
    fun `within ten seconds of the end starts fresh`() {
        assertEquals(20 * min - 10_000, ResumePolicy.resumePosition(20 * min - 10_000, 20 * min))
        assertNull(ResumePolicy.resumePosition(20 * min - 9_999, 20 * min))
    }

    @Test
    fun `long tracks always resume in the middle`() {
        assertEquals(19 * min, ResumePolicy.resumePosition(19 * min, 20 * min))
        assertEquals(9 * min, ResumePolicy.resumePosition(9 * min, 9 * min + 30_000))
    }

    @Test
    fun `short tracks resume only before ninety percent`() {
        assertEquals(2 * min, ResumePolicy.resumePosition(2 * min, 4 * min))
        assertNull(ResumePolicy.resumePosition((3.7 * min).toLong(), 4 * min))
    }

    @Test
    fun `eight minutes counts as short`() {
        assertNull(ResumePolicy.resumePosition((7.5 * min).toLong(), 8 * min))
        assertEquals(4 * min, ResumePolicy.resumePosition(4 * min, 8 * min))
    }

    @Test
    fun `unknown duration starts fresh`() {
        assertNull(ResumePolicy.resumePosition(60_000, 0))
        assertNull(ResumePolicy.resumePosition(60_000, -1))
    }
}
