package dev.bitstorm.sashimi.core.channels

import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.Instant
import kotlin.math.abs

/** A channel as it was found, and the film or episode to play. */
data class TunedChannel(
    val channel: VirtualChannel,
    val now: ChannelNowPlaying,
    val item: BaseItemDto,
    /** On the clock that only goes forward, for [livePositionMs]. */
    private val foundAtMs: Long,
) {
    /** Where the broadcast is in [item] by [elapsedMs], watched or not. */
    fun livePositionMs(elapsedMs: Long): Long = (now.startPositionSeconds * MS_PER_SECOND).toLong() + (elapsedMs - foundAtMs)
}

/** What the channel's bar says is on, and what follows. */
data class OnAir(
    val title: String,
    val detail: ProgrammeLine?,
    val isNew: Boolean,
    val start: Instant,
    val end: Instant,
    val nextTitle: String? = null,
    val nextStart: Instant? = null,
)

/** Finds what the server's channels air, for a player that stays on one or goes from one to the next. */
class ChannelTuner(
    private val client: JellyfinClient,
    private val clock: ServerClock = ServerClock(),
    /** A clock that only goes forward. */
    private val elapsedMs: () -> Long,
) {
    private var channels: List<VirtualChannel> = emptyList()

    private suspend fun channels(): List<VirtualChannel> = channels.ifEmpty { client.getVirtualChannels().also { channels = it } }

    /** Null when the channel is off the air. Throws when the server doesn't say. */
    suspend fun tune(channelId: String): TunedChannel? = nowPlaying(channelId)?.let { found(channelId, it) }

    private suspend fun nowPlaying(channelId: String) = client.getChannelNowPlaying(channelId)?.also(clock::setBy)

    private suspend fun found(
        channelId: String,
        playing: ChannelNowPlaying,
    ): TunedChannel {
        val foundAt = elapsedMs()
        // Without the list there is only no name to show.
        val known = runCatchingCancellable { channels() }.getOrDefault(emptyList()).firstOrNull { it.isSameAs(channelId) }
        return TunedChannel(known ?: VirtualChannel(channelId, CHANNELS_TITLE), playing, client.getItem(playing.itemId), foundAt)
    }

    /**
     * The channels to try, best first, for going [steps] up the guide (down below zero) from [channelId].
     * After the last comes the first. Several, because the nearest can be off the air.
     */
    suspend fun channelsFrom(
        channelId: String,
        steps: Int,
    ): List<VirtualChannel> {
        val all = if (steps < 0) channels().asReversed() else channels()
        val here = all.indexOfFirst { it.isSameAs(channelId) }
        if (here < 0) return emptyList()
        val target = (here + abs(steps)) % all.size
        return (all.drop(target) + all.take(target)).filterIndexed { index, channel -> index == 0 || !channel.isSameAs(channelId) }
    }

    /**
     * What follows [last], whose picture has ended, or whose break is on. Null when the channel goes off the air.
     *
     * The picture can end a moment before the server's schedule does, and the server then
     * still names what has just ended: played again, that is a black screen over and over.
     */
    suspend fun next(last: TunedChannel): TunedChannel? {
        if (last.now.isBreak) {
            // A break doesn't say what time it is for the server, but another channel in the guide can.
            if (clock.isAhead.value == null) guide()
            // Even so it is asked now and then, and never without a pause.
            val left = Duration.between(clock.now(), last.now.start).toMillis()
            delay(left.coerceIn(BREAK_ASK_MIN_MS, BREAK_ASK_MAX_MS))
        }
        var tries = 0
        while (true) {
            val playing = nowPlaying(last.channel.id) ?: return null
            val hasMovedOn = last.now.isBreak || playing.isBreak || playing.itemId != last.now.itemId || playing.start != last.now.start
            if (hasMovedOn || ++tries > BOUNDARY_TRIES) return found(last.channel.id, playing)
            delay(playing.left.toMillis().coerceIn(0, BOUNDARY_MAX_MS - MS_PER_SECOND) + MS_PER_SECOND)
        }
    }

    /** Empty when the server doesn't say. */
    private suspend fun guide(): List<ChannelGuide> =
        runCatchingCancellable { client.getChannelGuide(GUIDE_HOURS) }.getOrDefault(emptyList()).also(clock::setBy)

    /** What is on [tuned] by the server's clock, in [known] or else asked for again. */
    suspend fun onAir(
        tuned: TunedChannel,
        known: OnAir?,
    ): OnAir = known?.takeIf { clock.now() < it.end } ?: onAir(tuned)

    /** For the bar. Without the guide it still says what plays. */
    suspend fun onAir(tuned: TunedChannel): OnAir {
        val programmes =
            guide()
                .firstOrNull { tuned.channel.isSameAs(it.id) }
                ?.programmes
                .orEmpty()
        // By what plays, not by the clock: a viewer who paused is still in the programme before.
        val current = programmes.firstOrNull { channelKey(it.itemId) == channelKey(tuned.now.itemId) }
        val next = programmes.firstOrNull { it.start >= (current?.end ?: tuned.now.end) }
        return OnAir(
            title = current?.title ?: tuned.item.programmeTitle,
            detail = current?.detail ?: tuned.item.programmeDetail,
            isNew = current?.isNew == true,
            start = current?.realStart ?: tuned.now.start,
            end = current?.end ?: tuned.now.end,
            nextTitle = next?.title,
            nextStart = next?.start,
        )
    }

    companion object {
        private const val GUIDE_HOURS = 3.0
        private const val BREAK_ASK_MIN_MS = 2_000L
        private const val BREAK_ASK_MAX_MS = 15_000L
        private const val BOUNDARY_TRIES = 4
        private const val BOUNDARY_MAX_MS = 20_000L
    }
}
