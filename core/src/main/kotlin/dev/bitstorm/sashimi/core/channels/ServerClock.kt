package dev.bitstorm.sashimi.core.channels

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Duration
import java.time.Instant

/** Keeps how far a server's clock is ahead, for what has to know before the server has been asked again. */
interface ServerClockStore {
    /** Null when nothing is known of [account]'s server. */
    fun load(account: String): Duration?

    fun save(
        account: String,
        isAhead: Duration,
    )

    object None : ServerClockStore {
        override fun load(account: String): Duration? = null

        override fun save(
            account: String,
            isAhead: Duration,
        ) = Unit
    }
}

/**
 * The server's time, as far as its answers about the channels give it away. Everything that compares a
 * programme's times with now goes by this one clock.
 *
 * The guide cuts what is on to the moment it was asked for. A device a second behind the server would
 * have every one of those begin in the future, and call every channel off the air.
 */
class ServerClock(
    private val store: ServerClockStore = ServerClockStore.None,
    private val device: () -> Instant = Instant::now,
) {
    private var account: String? = null

    private val _isAhead = MutableStateFlow<Duration?>(null)

    /** How far the server's clock is ahead of the device's; behind, below zero. Null until an answer has said so. */
    val isAhead: StateFlow<Duration?> = _isAhead.asStateFlow()

    fun now(): Instant = toServer(device())

    private fun toServer(time: Instant): Instant = time + (_isAhead.value ?: Duration.ZERO)

    /** What the device's clock says when the server's says [time]. */
    fun toDevice(time: Instant): Instant = time - (_isAhead.value ?: Duration.ZERO)

    /** Whose server it is from now on. Null: nobody is signed in. */
    @Synchronized
    fun useAccount(account: String?) {
        if (account == this.account) return
        this.account = account
        _isAhead.value = account?.let(store::load)
    }

    /** Goes by the programme that was on when the guide was asked for. With none on, it stays as it was. */
    fun setBy(guide: List<ChannelGuide>) {
        val asked =
            guide
                .mapNotNull {
                    it.programmes
                        .minByOrNull(Programme::start)
                        ?.takeIf { first -> first.startPositionSeconds > 0 }
                        ?.start
                }.minOrNull()
        setTo(asked ?: return)
    }

    /** Goes by how far in the programme is. A break doesn't say what time it is. */
    fun setBy(playing: ChannelNowPlaying) {
        if (!playing.isBreak) setTo(playing.end - playing.left)
    }

    @Synchronized
    private fun setTo(time: Instant) {
        val found = Duration.between(device(), time)
        // With nothing on at all, the first to come can begin halfway too.
        if (found.abs() > LARGEST_ERROR) return
        // An answer that was long on its way makes the server look slower than it is.
        val before = _isAhead.value
        if (before != null && found < before && before - found <= LONGEST_WAY) return
        _isAhead.value = found
        account?.let { store.save(it, found) }
    }

    private companion object {
        val LARGEST_ERROR: Duration = Duration.ofMinutes(10)
        val LONGEST_WAY: Duration = Duration.ofSeconds(2)
    }
}
