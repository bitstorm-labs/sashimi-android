package dev.bitstorm.sashimi.core.channels

import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Duration
import java.time.Instant

/** A channel on Home. */
data class ChannelCard(
    val channel: VirtualChannel,
    /** Null when the channel is off the air. [next] then says when it is back. */
    val current: Programme? = null,
    val next: Programme? = null,
    /** [current]'s film or episode, for its picture and facts. */
    val item: BaseItemDto? = null,
) {
    val isOffAir: Boolean get() = current == null

    /** How much of [current] is over at [time], from 0 to 1. */
    fun progress(time: Instant): Float {
        val programme = current ?: return 0f
        val all = Duration.between(programme.realStart, programme.end).toMillis()
        if (all <= 0) return 0f
        return (Duration.between(programme.realStart, time).toMillis().toFloat() / all).coerceIn(0f, 1f)
    }
}

/**
 * The server's channels and what each has on, for Home. Empty without the Channels plugin.
 * A server that doesn't answer leaves what was there: that isn't a channel off the air.
 */
class HomeChannels(
    private val client: JellyfinClient,
    private val clock: ServerClock = ServerClock(),
) {
    private val _cards = MutableStateFlow<List<ChannelCard>>(emptyList())
    val cards: StateFlow<List<ChannelCard>> = _cards.asStateFlow()
    private val loading = Mutex()

    /** Somebody else has signed in, or on another server. */
    fun clear() {
        _cards.value = emptyList()
    }

    /** False when the server didn't answer. */
    suspend fun load(): Boolean =
        loading.withLock {
            runCatchingCancellable {
                client.inThisSession {
                    val cards = cards(client.getChannelGuide(GUIDE_HOURS))
                    client.checkSession()
                    _cards.value = cards
                }
            }.isSuccess
        }

    private suspend fun cards(guide: List<ChannelGuide>): List<ChannelCard> {
        client.checkSession()
        clock.setBy(guide)
        val time = clock.now()
        val onAir = guide.map { row -> row to row.programmes.filter { it.end > time }.sortedBy { it.start } }
        val wanted = onAir.mapNotNull { (_, programmes) -> programmes.firstOrNull()?.takeIf { it.isOnAt(time) }?.itemId }.distinct()
        // Only for the pictures: without them the row still says what is on.
        val items =
            if (wanted.isEmpty()) {
                emptyMap()
            } else {
                runCatchingCancellable { client.getItems(ids = wanted, limit = wanted.size).items }
                    .getOrDefault(emptyList())
                    .associateBy { channelKey(it.id) }
            }
        return onAir.map { (row, programmes) ->
            val current = programmes.firstOrNull()?.takeIf { it.isOnAt(time) }
            ChannelCard(row.channel, current, programmes.firstOrNull { it.start > time }, current?.let { items[channelKey(it.itemId)] })
        }
    }

    /** For as long as Home is in sight: again as soon as one of the programmes on it ends. */
    suspend fun keepCurrent() {
        while (true) {
            load()
            delay(waitMs())
        }
    }

    private fun waitMs(): Long {
        val time = clock.now()
        val next = _cards.value.mapNotNull { it.current?.end ?: it.next?.start }.minOrNull()
        // A little after, so that the server has moved on too. Never at once: its clock may be behind.
        val wait = next?.let { Duration.between(time, it).toMillis() + MS_PER_SECOND } ?: LONGEST_WAIT_MS
        return wait.coerceIn(SHORTEST_WAIT_MS, LONGEST_WAIT_MS)
    }

    companion object {
        private const val GUIDE_HOURS = 4.0
        private const val SHORTEST_WAIT_MS = 15_000L
        private const val LONGEST_WAIT_MS = 300_000L
    }
}
