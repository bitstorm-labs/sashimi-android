package dev.bitstorm.sashimi.core.util

import org.junit.Assert.assertEquals
import org.junit.Test

class ResumeRefreshGateTest {
    @Test
    fun `the first resume skips, every later one refreshes`() {
        val gate = ResumeRefreshGate()
        assertEquals(listOf(false, true, true), List(3) { gate.onResume() })
    }

    @Test
    fun `a change refreshes the screen on show, and one left behind when they come back`() {
        val gate = ResumeRefreshGate()
        assertEquals("not shown yet", false, gate.onChange())
        assertEquals("so its first resume does", true, gate.onResume())
        assertEquals(true, gate.onChange())
        gate.onPause()
        assertEquals(false, gate.onChange())
        assertEquals(true, gate.onResume())
    }
}
