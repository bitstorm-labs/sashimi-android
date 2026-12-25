package dev.bitstorm.sashimi.core.channels

import java.time.Duration
import java.time.Instant

/**
 * The server's time, as far as a guide gives it away.
 *
 * The guide cuts what is on to the moment it was asked for. A device a second behind the server would
 * have every one of those begin in the future, and call every channel off the air.
 */
internal class ServerClock(
    private val device: () -> Instant,
) {
    /** How far the server's clock is ahead of the device's; behind, below zero. */
    private var isAhead: Duration = Duration.ZERO

    fun now(): Instant = device() + isAhead

    fun setBy(guide: List<ChannelGuide>) {
        isAhead =
            guide
                .mapNotNull {
                    it.programmes
                        .minByOrNull(Programme::start)
                        ?.takeIf { first -> first.startPositionSeconds > 0 }
                        ?.start
                }.minOrNull()
                ?.let { Duration.between(device(), it) }
                // With nothing on at all, the first to come can begin halfway too.
                ?.takeIf { it.abs() <= LARGEST_ERROR }
                ?: Duration.ZERO
    }

    private companion object {
        val LARGEST_ERROR: Duration = Duration.ofMinutes(10)
    }
}
