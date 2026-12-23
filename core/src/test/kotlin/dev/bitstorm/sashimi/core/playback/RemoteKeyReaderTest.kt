package dev.bitstorm.sashimi.core.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import dev.bitstorm.sashimi.core.playback.PlayerRemoteInput as Input

class RemoteKeyReaderTest {
    private val reader = RemoteKeyReader()

    private fun down(
        key: RemoteKey,
        atMs: Long = 0,
        repeat: Int = 0,
    ) = reader.read(key, isDown = true, repeatCount = repeat, atMs = atMs)

    private fun up(
        key: RemoteKey,
        atMs: Long = 0,
    ) = reader.read(key, isDown = false, repeatCount = 0, atMs = atMs)

    @Test
    fun `an arrow pressed and let go is one press, on release`() {
        assertNull(down(RemoteKey.LEFT))
        assertEquals(Input.Left, up(RemoteKey.LEFT, 80))
        assertNull(down(RemoteKey.RIGHT, 100))
        assertEquals(Input.Right, up(RemoteKey.RIGHT, 180))
    }

    @Test
    fun `an arrow held scrubs on each repeat, and letting go is not also a press`() {
        assertNull(down(RemoteKey.RIGHT))
        assertEquals(Input.Hold(forward = true, elapsedMs = 500, isFirst = true), down(RemoteKey.RIGHT, 500, repeat = 1))
        assertEquals(Input.Hold(forward = true, elapsedMs = 50), down(RemoteKey.RIGHT, 550, repeat = 2))
        assertNull(up(RemoteKey.RIGHT, 560))
        // And the next press is a press again.
        assertNull(down(RemoteKey.RIGHT, 900))
        assertEquals(Input.Right, up(RemoteKey.RIGHT, 950))
    }

    @Test
    fun `every other key counts once, on the way down, however long it is held`() {
        val inputs =
            mapOf(
                RemoteKey.OK to Input.Ok,
                RemoteKey.UP to Input.Up,
                RemoteKey.DOWN to Input.Down,
                RemoteKey.PLAY_PAUSE to Input.PlayPause,
            )
        for ((key, input) in inputs) {
            assertEquals(input, down(key))
            for (repeat in 1..5) assertNull("$key repeat $repeat", down(key, repeat * 50L, repeat))
            assertNull(up(key, 300))
        }
    }

    @Test
    fun `a key that was already down when the player opened does nothing`() {
        assertNull(down(RemoteKey.LEFT, 50, repeat = 3))
        assertNull(up(RemoteKey.LEFT, 60))
        assertNull(down(RemoteKey.OK, 50, repeat = 3))
    }
}
