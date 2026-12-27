package dev.bitstorm.sashimi.core.playback

import dev.bitstorm.sashimi.core.time.Ticks

/**
 * Converts between the player's stream timeline and absolute positions in the
 * item.
 *
 * They are the same for every stream the app plays now: a file, and an HLS
 * conversion by Jellyfin or Plex, whose playlist covers the whole title wherever
 * playback was asked to start. The offset is for a stream that physically begins
 * at the resume point. Jellyfin's HLS was once taken for one: the picture then
 * started at 0:00 while the app counted from the resume point, and saved that.
 */
object ResumeTimeline {
    /**
     * Where the player should start on the stream's own timeline.
     *
     * The resume point, or zero for a stream that already starts there.
     */
    fun playerStartMs(
        startsAtResume: Boolean,
        resumeTicks: Long,
    ): Long = if (startsAtResume && resumeTicks > 0) 0L else (resumeTicks / Ticks.PER_MS).coerceAtLeast(0)

    /** How far into the item the stream's timeline zero actually sits. */
    fun timelineOffsetMs(
        startsAtResume: Boolean,
        resumeTicks: Long,
    ): Long = if (startsAtResume && resumeTicks > 0) resumeTicks / Ticks.PER_MS else 0L

    /** Player timeline position -> absolute position in the item. */
    fun absoluteMs(
        offsetMs: Long,
        playerPositionMs: Long,
    ): Long = offsetMs + playerPositionMs.coerceAtLeast(0)

    /** Absolute position in the item -> player timeline position. */
    fun timelineMs(
        offsetMs: Long,
        absoluteMs: Long,
    ): Long = (absoluteMs - offsetMs).coerceAtLeast(0)

    /**
     * True when an absolute target sits before the start of the current stream,
     * so it cannot be reached by seeking and needs a re-negotiation.
     */
    fun requiresRenegotiation(
        offsetMs: Long,
        absoluteTargetMs: Long,
    ): Boolean = offsetMs > 0 && absoluteTargetMs < offsetMs

    /**
     * The absolute target of a relative skip (Rewind / Forward), kept inside
     * the item. [durationMs] 0 means unknown: no upper bound. Feed the result
     * to the absolute seek, which re-negotiates when it lies before the
     * current stream's start ([requiresRenegotiation]).
     */
    fun skipTargetMs(
        absoluteMs: Long,
        deltaMs: Long,
        durationMs: Long,
    ): Long {
        val target = (absoluteMs + deltaMs).coerceAtLeast(0)
        return if (durationMs > 0) target.coerceAtMost(durationMs) else target
    }
}
