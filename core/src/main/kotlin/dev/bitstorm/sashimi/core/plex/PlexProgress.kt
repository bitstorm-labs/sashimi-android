package dev.bitstorm.sashimi.core.plex

import dev.bitstorm.sashimi.core.plex.PlexServer.Companion.metadataPath
import dev.bitstorm.sashimi.core.time.Ticks
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

/**
 * What somebody has watched: the reports while playing, watched marks and resume points.
 *
 * Plex doesn't always act on a stopped report. On a real server, reports near the end neither
 * saved a position nor counted a play over its address at home, while answering 200, and did
 * over its public one. So what a stop left behind is read back, and written when it is missing.
 */
internal class PlexProgress(
    private val server: PlexServer,
    /** Milliseconds, of any clock that only goes forward. */
    private val now: () -> Long,
) {
    private data class Mark(
        val itemId: String,
        val sessionId: String?,
        val state: String,
        val sentAt: Long,
    )

    /** One play of a title, from its start report. */
    private class Play(
        val sessionId: String?,
        /** How often it had been watched then; null when nobody had looked. */
        var viewCount: Int?,
        var countedAt: Long? = null,
    )

    // All guarded by this object's lock.
    private var lastReport: Mark? = null
    private val plays = mutableMapOf<String, Play>()
    private val playedMarks = mutableMapOf<String, Int>()

    // Reports

    suspend fun started(
        itemId: String,
        positionTicks: Long,
        sessionId: String?,
    ) {
        // Before the report, so that one that fails can't leave an earlier play's count here.
        val play = Play(sessionId, server.viewCounts[itemId])
        synchronized(this) { plays[itemId] = play }
        report(itemId, positionTicks, "playing", sessionId, isThrottled = false)
        synchronized(this) { if (play.viewCount == null) play.viewCount = server.viewCounts[itemId] }
    }

    suspend fun progressed(
        itemId: String,
        positionTicks: Long,
        isPaused: Boolean,
        sessionId: String?,
    ) = report(itemId, positionTicks, if (isPaused) "paused" else "playing", sessionId, isThrottled = true)

    suspend fun stopped(
        itemId: String,
        positionTicks: Long,
        sessionId: String?,
    ) {
        report(itemId, positionTicks, "stopped", sessionId, isThrottled = false)
        val ms = milliseconds(positionTicks)
        val duration = duration(itemId)
        if (duration > 0 && ms >= duration * WATCHED_THRESHOLD) {
            confirmCounted(itemId, sessionId)
        } else {
            confirmPosition(itemId, ms, sessionId)
        }
    }

    /**
     * One report in ten seconds while nothing changes; every start, stop and pause goes out.
     *
     * The time never goes past the length sent with it: a player's end can be a second later,
     * and Plex answers that with a 400 and counts nothing. A title Plex has no length for goes
     * without one, or every report would set it back to the start.
     */
    private suspend fun report(
        itemId: String,
        positionTicks: Long,
        state: String,
        sessionId: String?,
        isThrottled: Boolean,
    ) {
        val key = metadataPath(itemId)
        val mark = Mark(itemId, sessionId, state, now())
        val previous =
            synchronized(this) {
                val last = lastReport
                val isRepeat = last != null && last.copy(sentAt = mark.sentAt) == mark && mark.sentAt - last.sentAt < REPORT_INTERVAL_MS
                if (isThrottled && isRepeat) return
                // Noted now, so that one asked for meanwhile isn't sent as well.
                lastReport = mark
                last
            }
        var isSent = false
        try {
            val duration = duration(itemId)
            val time = milliseconds(positionTicks).let { if (duration > 0) minOf(it, duration) else it }
            server.write(
                "/:/timeline",
                listOfNotNull(
                    "ratingKey" to itemId,
                    "key" to key,
                    "state" to state,
                    "time" to "$time",
                    ("duration" to "$duration").takeIf { duration > 0 },
                ),
                headers = sessionId?.let { mapOf(PlexPlayback.SESSION to it) }.orEmpty(),
            )
            isSent = true
        } finally {
            // One that didn't arrive mustn't hold back the next.
            if (!isSent) synchronized(this) { if (lastReport === mark) lastReport = previous }
        }
    }

    /** Milliseconds, 0 when Plex has none. */
    private suspend fun duration(itemId: String): Long = server.durations[itemId] ?: server.metadata(itemId).duration ?: 0

    /** The title is being played again, or on a new stream, by the time an earlier one's stop arrives. */
    private fun isEarlier(
        play: Play?,
        sessionId: String?,
    ): Boolean = play != null && sessionId != null && play.sessionId != null && play.sessionId != sessionId

    /**
     * A stop in the credits is a play. The count is read again: when it hasn't gone up since
     * the start, or that isn't known, the title is marked played. A play counted twice now and
     * then is better than one lost.
     */
    private suspend fun confirmCounted(
        itemId: String,
        sessionId: String?,
    ) {
        val play = synchronized(this) { plays[itemId] }
        val isEarlier = isEarlier(play, sessionId)
        val (before, isCounted) = synchronized(this) { play?.viewCount to (play?.countedAt != null) }
        if (isCounted && !isEarlier) return
        val current = runCatchingCancellable { server.metadata(itemId).viewCount ?: 0 }.getOrNull()
        if (before == null || current == null || current <= before) server.writeOnce("/:/scrobble", libraryQuery(itemId))
        synchronized(this) {
            when {
                play == null -> Unit
                // The play under way began before this one was counted, and still counts itself.
                isEarlier -> play.viewCount = before?.plus(1)
                else -> play.countedAt = now()
            }
        }
    }

    /** Plex keeps no position below a minute. */
    private suspend fun confirmPosition(
        itemId: String,
        ms: Long,
        sessionId: String?,
    ) {
        if (ms < SHORTEST_POSITION_MS) return
        val marks = synchronized(this) { playedMarks[itemId] }
        val current = server.metadata(itemId).viewOffset ?: 0
        val isOutdated =
            synchronized(this) {
                // Marked as played meanwhile, it would come back to Continue Watching.
                playedMarks[itemId] != marks || isEarlier(plays[itemId], sessionId)
            }
        if (isOutdated || abs(current - ms) <= CLOSE_ENOUGH_MS) return
        server.write("/:/progress", libraryQuery(itemId) + position(ms))
    }

    // Marks

    /** The player marks a title at its end, when its stop has counted the play already: that is once, not twice. */
    suspend fun markPlayed(itemId: String) {
        metadataPath(itemId)
        val isCounted =
            synchronized(this) {
                playedMarks[itemId] = (playedMarks[itemId] ?: 0) + 1
                val countedAt = plays.remove(itemId)?.countedAt
                countedAt != null && now() - countedAt < SAME_END_MS
            }
        if (!isCounted) server.writeOnce("/:/scrobble", libraryQuery(itemId))
    }

    suspend fun markUnplayed(itemId: String) {
        metadataPath(itemId)
        synchronized(this) { plays.remove(itemId) }
        server.writeOnce("/:/unscrobble", libraryQuery(itemId))
    }

    suspend fun setPosition(
        itemId: String,
        positionTicks: Long,
    ) {
        metadataPath(itemId)
        if (positionTicks > 0) {
            server.write("/:/progress", libraryQuery(itemId) + position(milliseconds(positionTicks)))
        } else {
            clearPosition(itemId)
        }
    }

    /**
     * Plex ignores a position of zero; marking a title played is what clears it. So it is
     * marked and marked back, ending as watched or unwatched as it was. A watched one's play
     * count becomes 1. Half of it would leave the mark wrong, so once begun it goes on when
     * whoever asked has left, for a limited time, and what fails is put back.
     */
    private suspend fun clearPosition(itemId: String) {
        val before = server.metadata(itemId)
        withContext(NonCancellable) {
            val failure =
                try {
                    withTimeout(CLEARING_MS) { markAndBack(itemId, wasWatched = before.isWatched) }
                    null
                } catch (_: TimeoutCancellationException) {
                    PlexError.Network
                } catch (e: PlexError) {
                    e
                }
            if (failure != null) {
                withTimeoutOrNull(REPAIR_MS) { runCatchingCancellable { putBack(itemId, before) } }
                throw failure
            }
        }
    }

    private suspend fun markAndBack(
        itemId: String,
        wasWatched: Boolean,
    ) {
        mark(itemId, isWatched = !wasWatched)
        try {
            mark(itemId, isWatched = wasWatched)
        } catch (_: PlexError) {
            mark(itemId, isWatched = wasWatched)
        }
        // The lookups in between saw the mark that was only passing.
        server.viewCounts[itemId] = if (wasWatched) 1 else 0
    }

    /** Fails only when the title isn't marked so: with the answer lost, Plex may have done it, and says so when asked. */
    private suspend fun mark(
        itemId: String,
        isWatched: Boolean,
    ) {
        try {
            server.writeOnce(if (isWatched) "/:/scrobble" else "/:/unscrobble", libraryQuery(itemId))
        } catch (e: PlexError) {
            if (e.isRefusal || server.metadata(itemId).isWatched != isWatched) throw e
        }
    }

    /** As [before] says it was, if it isn't. When Plex doesn't say, it is marked: a play too many is better than none. */
    private suspend fun putBack(
        itemId: String,
        before: PlexMetadata,
    ) {
        val now = runCatchingCancellable { server.metadata(itemId) }.getOrNull()
        val query = libraryQuery(itemId)
        if (now?.isWatched != before.isWatched) {
            val times = if (now == null) 1 else minOf(before.viewCount ?: 0, MOST_RESTORED)
            if (before.isWatched) repeat(times) { server.writeOnce("/:/scrobble", query) } else server.writeOnce("/:/unscrobble", query)
        }
        val offset = before.viewOffset ?: 0
        if (offset > 0 && now?.viewOffset != offset) server.write("/:/progress", query + position(offset))
        server.viewCounts[itemId] = before.viewCount ?: 0
    }

    private val PlexMetadata.isWatched: Boolean get() = (viewCount ?: 0) > 0

    /** Plex has said no, so it did nothing. Trouble of its own, or of a proxy in front of it, says nothing. */
    private val PlexError.isRefusal: Boolean
        get() = this !is PlexError.Network && !(this is PlexError.HttpStatus && code >= SERVER_TROUBLE)

    companion object {
        private const val REPORT_INTERVAL_MS = 10_000L

        /** Plex's own: past it, a title is watched. */
        private const val WATCHED_THRESHOLD = 0.9
        private const val SHORTEST_POSITION_MS = 60_000L
        private const val CLOSE_ENOUGH_MS = 10_000L
        private const val SAME_END_MS = 60_000L
        private const val MOST_RESTORED = 25
        private const val CLEARING_MS = 30_000L
        private const val REPAIR_MS = 15_000L
        private const val SERVER_TROUBLE = 500

        private fun libraryQuery(itemId: String) = listOf("key" to itemId, "identifier" to "com.plexapp.plugins.library")

        private fun position(ms: Long) = listOf("time" to "$ms", "state" to "stopped")

        private fun milliseconds(ticks: Long): Long = (ticks / Ticks.PER_MS).coerceAtLeast(0)
    }
}
