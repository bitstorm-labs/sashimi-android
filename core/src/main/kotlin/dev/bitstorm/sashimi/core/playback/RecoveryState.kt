package dev.bitstorm.sashimi.core.playback

/**
 * What the recovery ladder remembers between failures, for the player's whole
 * life. [PlaybackRecoveryPlan] is the policy; this keeps the counts it is
 * asked with, so the player only carries out the step it is given.
 */
class RecoveryState(
    /** Monotonic milliseconds. */
    private val clock: () -> Long,
) {
    /** Recoveries since the last healthy stretch, viewer's pick or new item. */
    private var attempts = 0
    private var sameQualityRetries = 0
    private var healthyMs = 0L
    private var lastRecoveryAtMs: Long? = null

    /**
     * This item's original failed to decode or load here, so an automatic step
     * back up must keep the transcode.
     */
    var transcodeRequiredByDevice = false
        private set

    /** Time since the last recovery step, or null when there has been none. */
    val msSinceRecovery: Long? get() = lastRecoveryAtMs?.let { clock() - it }

    /** The next step for [failure], counted as taken. [RecoveryDecision.GiveUp] counts nothing. */
    fun next(
        failure: PlaybackFailure,
        isTranscoding: Boolean,
        /** See [PlaybackRecoveryPlan.decide]. */
        currentBitrate: Int?,
    ): RecoveryDecision {
        val decision =
            PlaybackRecoveryPlan.decide(
                failure = failure,
                isTranscoding = isTranscoding,
                currentBitrate = currentBitrate,
                sameQualityRetries = sameQualityRetries,
                attempts = attempts,
            )
        when (decision) {
            RecoveryDecision.GiveUp -> return decision
            RecoveryDecision.Retry -> sameQualityRetries++
            RecoveryDecision.ForceTranscode -> {
                sameQualityRetries = 0
                transcodeRequiredByDevice = true
            }
            is RecoveryDecision.StepDown -> Unit
        }
        attempts++
        healthyMs = 0
        lastRecoveryAtMs = clock()
        return decision
    }

    /** Another [ms] of the stream playing: enough of it since the last trouble gives the budget back. */
    fun played(ms: Long) {
        healthyMs += ms
        if (healthyMs >= PlaybackRecoveryPlan.HEALTHY_PLAYBACK_MS) reset()
    }

    /** A fresh budget: the viewer picked a quality, or pressed Retry or Replay. */
    fun reset() {
        attempts = 0
        sameQualityRetries = 0
        healthyMs = 0
    }

    /** Another item: a decoder that could not play the last one's file says nothing about this one. */
    fun nextItem() {
        transcodeRequiredByDevice = false
        reset()
    }
}
