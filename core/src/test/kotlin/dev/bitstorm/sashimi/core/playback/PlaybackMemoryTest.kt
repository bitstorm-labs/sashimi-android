package dev.bitstorm.sashimi.core.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackMemoryTest {
    private val mb = 1024 * 1024L

    private fun limit(
        heapMb: Long,
        isLow: Boolean = false,
    ) = PlaybackMemory.bufferLimit(heapMb * mb, isLow) / mb

    @Test
    fun `a small heap keeps room for the rest of the app`() {
        assertEquals(32, limit(96))
        assertEquals(32, limit(128))
        assertEquals(96, limit(192))
    }

    @Test
    fun `a normal phone's heap allows all Media3 asks for`() {
        val video = 125L
        val audio = 13L
        for (heap in listOf(256L, 384L, 512L)) assertTrue("$heap", limit(heap) >= video + audio)
        assertTrue("and no overflow", PlaybackMemory.bufferLimit(Long.MAX_VALUE, false) > 0)
    }

    @Test
    fun `a device with little memory is given less, whatever its heap`() {
        assertEquals(32, limit(128, isLow = true))
        assertEquals(48, limit(192, isLow = true))
        assertEquals(48, limit(512, isLow = true))
    }

    @Test
    fun `the least still starts a 100 Mbps film, and starts it again after a stall`() {
        val seconds = limit(96, isLow = true) * mb * 8 / 100_000_000.0
        // Media3 waits for 1 second at first, and 2 after a stall.
        assertTrue("$seconds", seconds > 2)
    }

    @Test
    fun `a stick with 1 and a half GB is low on memory, and one with 2 isn't`() {
        assertTrue("1.4 GB usable", PlaybackMemory.isLow(1_434 * mb, isLowRamDevice = false))
        assertTrue("1.5 GB exactly", PlaybackMemory.isLow(1_536 * mb, isLowRamDevice = false))
        assertFalse("2 GB that keeps some to itself", PlaybackMemory.isLow(1_843 * mb, isLowRamDevice = false))
        assertFalse("and one that keeps more", PlaybackMemory.isLow(1_600 * mb, isLowRamDevice = false))
        assertTrue("Android says so", PlaybackMemory.isLow(1_900 * mb, isLowRamDevice = true))
        assertFalse("not known", PlaybackMemory.isLow(0, isLowRamDevice = false))
    }
}
