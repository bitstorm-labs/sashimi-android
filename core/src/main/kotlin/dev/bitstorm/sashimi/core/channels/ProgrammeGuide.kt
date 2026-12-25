package dev.bitstorm.sashimi.core.channels

import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.network.ServerFailure
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class GuideState(
    /** Every channel, also one with nothing planned. */
    val rows: List<ChannelGuide> = emptyList(),
    val isLoading: Boolean = true,
    /** Why there is nothing to show. Null while there is an older guide to go by. */
    val failure: ServerFailure? = null,
)

/** What the server's channels have on, for the week to come. */
class ProgrammeGuide(
    private val client: JellyfinClient,
    now: () -> Instant = Instant::now,
) {
    private val clock = ServerClock(now)
    private val _state = MutableStateFlow(GuideState())
    val state: StateFlow<GuideState> = _state.asStateFlow()

    /** By the server's clock, which decides what is on. */
    fun time(): Instant = clock.now()

    suspend fun load() {
        _state.update { it.copy(isLoading = true) }
        runCatchingCancellable { client.inThisSession { client.getChannelGuide(WEEK_HOURS).also { client.checkSession() } } }
            .onSuccess { guide ->
                clock.setBy(guide)
                _state.value = GuideState(guide, isLoading = false)
            }.onFailure { error ->
                _state.update { it.copy(isLoading = false, failure = if (it.rows.isEmpty()) ServerFailure.of(error) else null) }
            }
    }

    /** For as long as the guide is in sight. */
    suspend fun keepCurrent() {
        while (true) {
            load()
            delay(RELOAD_MS)
        }
    }

    private companion object {
        const val WEEK_HOURS = 168.0
        const val RELOAD_MS = 900_000L
    }
}

/** Where a viewer can go in the week at once: now, tonight, and the evenings of the six days after. */
data class GuideJump(
    val kind: Kind,
    val target: Instant,
    val label: String,
) {
    enum class Kind { NOW, TONIGHT, DAY }

    /** The same place, also when the guide has moved on by a minute. */
    fun isSameAs(other: GuideJump) = kind == other.kind && (kind == Kind.NOW || target == other.target)

    companion object {
        private const val EVENING_HOUR = 18
        private const val DAYS = 6L
        private val Weekday = DateTimeFormatter.ofPattern("EEE", Locale.US)

        fun all(
            now: Instant,
            zone: ZoneId = ZoneId.systemDefault(),
        ): List<GuideJump> {
            val today = now.atZone(zone).toLocalDate()
            val evenings = (0..DAYS).map { today.plusDays(it).atTime(EVENING_HOUR, 0).atZone(zone) }
            // After six it is tonight already.
            val tonight = evenings.first().toInstant().takeIf { it > now }
            return listOfNotNull(GuideJump(Kind.NOW, now, "Now"), tonight?.let { GuideJump(Kind.TONIGHT, it, "Tonight") }) +
                evenings.drop(1).map { GuideJump(Kind.DAY, it.toInstant(), Weekday.format(it)) }
        }
    }
}

/**
 * A channel's programmes from [from] on, or from what is on now. Kept as a moment and not as a
 * number of programmes: those run out from under it as the hours pass.
 */
class GuidePage(
    programmes: List<Programme>,
    from: Instant?,
    time: Instant,
    size: Int,
) {
    /** What is on and all that follows. */
    val ahead: List<Programme> = programmes.filter { it.end > time }.sortedBy { it.start }

    /** In [ahead]. */
    val firstIndex: Int =
        from
            ?.let { moment -> ahead.indexOfFirst { it.end > moment }.takeIf { it >= 0 } ?: ahead.lastIndex }
            ?.coerceAtLeast(0) ?: 0

    val shown: List<Programme> = ahead.drop(firstIndex).take(size)

    /** Where the page before this one starts; null on the first. */
    val earlier: Instant? = if (firstIndex == 0) null else ahead[(firstIndex - size).coerceAtLeast(0)].start

    /** Where the next page starts; null on the last. */
    val later: Instant? = ahead.getOrNull(firstIndex + size)?.start
}
