package dev.bitstorm.sashimi.core.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Whole runs of trouble, as the player goes through them: what each failure in a row leads to. */
class RecoveryStateTest {
    private var now = 1_000L
    private val state = RecoveryState { now }

    /** The stream as each step leaves it: a transcode after one, at the tier it stepped to. */
    private var isTranscoding = false
    private var bitrate: Int? = 20_000_000

    private fun fail(failure: PlaybackFailure): RecoveryDecision =
        state.next(failure, isTranscoding, bitrate).also {
            when (it) {
                RecoveryDecision.ForceTranscode -> isTranscoding = true
                is RecoveryDecision.StepDown -> {
                    isTranscoding = true
                    bitrate = it.to.maxBitrate
                }
                else -> Unit
            }
        }

    @Test
    fun `a link that keeps stalling gets one retry, then a lower tier each time, down to the floor`() {
        assertEquals(RecoveryDecision.Retry, fail(PlaybackFailure.STALL))
        val steps = generateSequence { fail(PlaybackFailure.STALL).takeIf { it != RecoveryDecision.GiveUp } }.toList()

        assertEquals(
            listOf(
                QualityOption.P1080,
                QualityOption.P720,
                QualityOption.P720_LOW,
                QualityOption.P480,
                QualityOption.P360,
            ),
            steps.map { (it as RecoveryDecision.StepDown).to },
        )
        assertFalse("a slow link is not the decoder's fault", state.transcodeRequiredByDevice)
    }

    @Test
    fun `a file this device cannot decode is converted, and remembered until the next item`() {
        assertEquals(RecoveryDecision.ForceTranscode, fail(PlaybackFailure.DECODE))
        assertTrue(state.transcodeRequiredByDevice)

        state.reset()
        assertTrue("a quality pick does not change what the device can decode", state.transcodeRequiredByDevice)
        state.nextItem()
        assertFalse(state.transcodeRequiredByDevice)
    }

    @Test
    fun `a conversion that fails too is retried, lowered once, then given up on`() {
        val steps = List(4) { fail(PlaybackFailure.DECODE) }

        assertEquals(RecoveryDecision.ForceTranscode, steps[0])
        assertEquals(RecoveryDecision.Retry, steps[1])
        assertTrue(steps[2] is RecoveryDecision.StepDown)
        assertEquals(RecoveryDecision.GiveUp, steps[3])
    }

    @Test
    fun `a minute of playback gives the retry back, less does not`() {
        fail(PlaybackFailure.NETWORK)
        state.played(PlaybackRecoveryPlan.HEALTHY_PLAYBACK_MS - 1)
        assertTrue("still the same trouble", fail(PlaybackFailure.NETWORK) is RecoveryDecision.StepDown)

        // That recovery started the minute over.
        state.played(1)
        assertTrue(fail(PlaybackFailure.NETWORK) is RecoveryDecision.StepDown)

        state.played(PlaybackRecoveryPlan.HEALTHY_PLAYBACK_MS)
        assertEquals(RecoveryDecision.Retry, fail(PlaybackFailure.NETWORK))
    }

    @Test
    fun `picking a quality or pressing Retry starts the budget over`() {
        while (fail(PlaybackFailure.OTHER) != RecoveryDecision.GiveUp) Unit
        assertEquals("spent stays spent", RecoveryDecision.GiveUp, fail(PlaybackFailure.OTHER))

        state.reset()

        assertEquals(RecoveryDecision.Retry, fail(PlaybackFailure.OTHER))
    }

    @Test
    fun `a stream with no known bitrate cannot be lowered, but the tries still end`() {
        bitrate = null
        // Never becomes a transcode either: the server keeps answering with the original.
        val steps = generateSequence { state.next(PlaybackFailure.NETWORK, isTranscoding = false, currentBitrate = null) }
        val taken = steps.takeWhile { it != RecoveryDecision.GiveUp }.take(100).toList()

        assertEquals(PlaybackRecoveryPlan.MAX_ATTEMPTS, taken.size)
    }

    @Test
    fun `the time since the last step is kept across a reset, and giving up is not a step`() {
        assertNull(state.msSinceRecovery)
        fail(PlaybackFailure.STALL)
        now += 5_000
        state.reset()
        assertEquals(5_000L, state.msSinceRecovery)

        repeat(PlaybackRecoveryPlan.MAX_ATTEMPTS) { fail(PlaybackFailure.STALL) }
        now += 7_000
        assertEquals(RecoveryDecision.GiveUp, fail(PlaybackFailure.STALL))
        assertEquals(7_000L, state.msSinceRecovery)
    }
}
