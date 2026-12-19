package dev.bitstorm.sashimi.core.themesong

/** What the theme player should do after one poll. */
enum class ThemeEndStep {
    /** Keep playing and poll again. */
    CONTINUE,

    /** Close to the end: start the long end fade now. */
    FADE_OUT,

    /** The track ended on its own. */
    ENDED,

    /** It never became ready: give up and release the player. */
    GIVE_UP,
}

/**
 * The theme player's end-of-track check, one poll at a time.
 *
 * A stream that never becomes ready and never reports an error (a server that
 * accepts the request and then sends nothing) used to be waited on forever:
 * the hero trailer stayed muted, audio focus stayed held and the ExoPlayer
 * stayed allocated. Once it has been ready, a later stall is left alone, as
 * before: the track is real and normally recovers.
 */
class ThemeEndWatch(
    private val fadeEndMs: Long,
    private val prepareTimeoutMs: Long = PREPARE_TIMEOUT_MS,
) {
    private var everReady = false
    private var waitedMs = 0L

    /**
     * @param elapsedMs time since the previous poll.
     * @param durationMs the track length, or null when not known yet.
     */
    fun poll(
        elapsedMs: Long,
        isReady: Boolean,
        isEnded: Boolean,
        durationMs: Long?,
        positionMs: Long,
    ): ThemeEndStep {
        if (isEnded) return ThemeEndStep.ENDED
        if (isReady) everReady = true
        if (durationMs != null && durationMs > 0 && durationMs - positionMs <= fadeEndMs) return ThemeEndStep.FADE_OUT
        if (!everReady) {
            waitedMs += elapsedMs
            if (waitedMs >= prepareTimeoutMs) return ThemeEndStep.GIVE_UP
        }
        return ThemeEndStep.CONTINUE
    }

    companion object {
        /** About ten seconds without ever reaching ready. */
        const val PREPARE_TIMEOUT_MS = 10_000L
    }
}
