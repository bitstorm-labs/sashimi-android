package dev.bitstorm.sashimi.core.playback

import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

/**
 * One player's /Sessions reports, sent one at a time in the order they were
 * made, and the [ProgressReporter] of the stream playing now.
 *
 * Two things went wrong when every report was its own coroutine and the
 * reporter was simply overwritten on a re-negotiation:
 *  - a pause report and the next periodic report could reach the server out
 *    of order, leaving a resume point up to 5 s off;
 *  - the replaced stream was never reported stopped, and its reporter kept
 *    posting progress with the old PlaySessionId while the new stream was
 *    negotiated, so the dashboard showed two "Now playing" sessions until the
 *    server timed one out.
 *
 * Run the queue on a scope that outlives the player (the ViewModel's is
 * cancelled before its final stopped report could go out). Every report is
 * best effort: a failure is dropped and the next one still goes.
 */
class PlaybackReports(
    scope: CoroutineScope,
    /**
     * Nothing about what plays is told to the server: a channel runs whether or not anyone
     * watches, so its programmes must not become watched or in progress. Decided here, once, and
     * not by whoever has something to report. [send] still works: a transcode has to be stopped.
     */
    private val isMuted: Boolean = false,
) {
    private val queue = Channel<suspend () -> Unit>(Channel.UNLIMITED)

    init {
        scope.launch {
            for (send in queue) runCatchingCancellable { send() }
        }
    }

    /** The reporter of the stream playing now; null while none is (being negotiated, failed, ended). */
    var current: ProgressReporter? = null
        private set

    /** A new stream started: the previous one, if still current, is reported stopped first. */
    fun start(
        reporter: ProgressReporter,
        startTicks: Long,
    ) {
        if (isMuted) return
        retire(startTicks)
        current = reporter
        send { reporter.reportStart(startTicks) }
    }

    fun progress(
        positionTicks: Long,
        isPaused: Boolean,
    ) {
        val r = current ?: return
        send { r.reportProgress(positionTicks, isPaused) }
    }

    /** The stream is going away (re-negotiation, close): report it stopped, then forget it. */
    fun retire(positionTicks: Long) {
        val r = current ?: return
        current = null
        send { r.reportStopped(positionTicks) }
    }

    /** The item played to its end: the end report (and mark played) replaces the stopped one. */
    fun ended(durationTicks: Long) {
        val r = current ?: return
        current = null
        send { r.reportEndOfPlayback(durationTicks) }
    }

    /** Forget the current stream without reporting it (its stop goes another way). */
    fun drop() {
        current = null
    }

    /** Runs [block] after every report queued so far. */
    fun send(block: suspend () -> Unit) {
        queue.trySend(block)
    }

    /** Returns once every report made so far has been answered, or has failed. */
    suspend fun settle() {
        val done = CompletableDeferred<Unit>()
        // A closed queue takes nothing more, and what it still has is sent without anyone waiting.
        if (queue.trySend { done.complete(Unit) }.isSuccess) done.await()
    }

    /** No more reports: the queue drains what it has and stops. */
    fun close() {
        current = null
        queue.close()
    }
}
