package dev.bitstorm.sashimi.core.time

/** Jellyfin counts time in 100 ns ticks. One definition, so no file re-derives it. */
object Ticks {
    const val PER_MS = 10_000L
    const val PER_SECOND = 10_000_000L
    const val PER_MINUTE = 600_000_000L
}
