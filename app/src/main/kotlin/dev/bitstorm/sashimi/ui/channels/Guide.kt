package dev.bitstorm.sashimi.ui.channels

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.bitstorm.sashimi.core.channels.GuideJump
import dev.bitstorm.sashimi.core.channels.Programme
import dev.bitstorm.sashimi.core.channels.ProgrammeGuide
import dev.bitstorm.sashimi.core.channels.VirtualChannel
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import dev.bitstorm.sashimi.di.ServiceLocator
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The week's guide, and where in it the viewer is. */
class GuideViewModel(
    private val client: JellyfinClient = ServiceLocator.jellyfin,
) : ViewModel() {
    val guide = ProgrammeGuide(client)

    /** Null is now, and stays now as time passes. */
    var jump by mutableStateOf<GuideJump?>(null)
        private set

    /** Channels the viewer has turned to another moment than [jump]. */
    val turnedTo = mutableStateMapOf<String, Instant>()

    /** How often the viewer went somewhere with the buttons above the guide. */
    var jumps by mutableIntStateOf(0)
        private set

    fun jumpTo(place: GuideJump) {
        jumps++
        jump = place.takeIf { it.kind != GuideJump.Kind.NOW }
        turnedTo.clear()
    }

    fun load() {
        viewModelScope.launch { guide.load() }
    }

    /** For its picture and story. Without them there is still the guide's own word on it. */
    suspend fun item(id: String): BaseItemDto? = runCatchingCancellable { client.getItem(id) }.getOrNull()
}

/** The guide of whoever is signed in, kept current for as long as it is in sight. */
@Composable
internal fun rememberGuide(): GuideViewModel {
    val account by ServiceLocator.session.activeServerId.collectAsStateWithLifecycle()
    val vm: GuideViewModel = viewModel(key = "guide-$account")
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(vm) { lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { vm.guide.keepCurrent() } }
    return vm
}

/** A programme the viewer asked about: too early to watch it. */
internal data class PickedProgramme(
    val channel: VirtualChannel,
    val programme: Programme,
)

internal const val NOT_YET_NOTE = "Airs later. Tune in when it starts."

private const val MINUTES_PER_HOUR = 60
private val Weekday = DateTimeFormatter.ofPattern("EEE", Locale.US)
private val WholeWeekday = DateTimeFormatter.ofPattern("EEEE", Locale.US)
private val WholeDate = DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.US)
private val Date = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US)

/** "1h 37m left", "12 min left". */
internal fun timeLeft(
    until: Instant,
    now: Instant,
): String {
    val minutes = minutesLeft(until, now)
    return if (minutes < MINUTES_PER_HOUR) "$minutes min left" else "${minutes / MINUTES_PER_HOUR}h ${minutes % MINUTES_PER_HOUR}m left"
}

/** "Now · 12 min left", "6:30 PM", or "Sat 6:00 PM" for another day. */
internal fun Programme.airs(
    now: Instant,
    use24Hour: Boolean,
    zone: ZoneId = ZoneId.systemDefault(),
): String {
    if (isOnAt(now)) return "Now · ${timeLeft(end, now)}"
    val time = clockTime(start, use24Hour)
    val day = start.atZone(zone)
    return if (day.toLocalDate() == now.atZone(zone).toLocalDate()) time else "${Weekday.format(day)} $time"
}

/** [airs] for a screen reader, to which "Sat" is a word and "53m" a length: "now, 1 hour 53 minutes left", "Saturday 6:00 PM". */
internal fun Programme.airsSpoken(
    now: Instant,
    use24Hour: Boolean,
    resources: Resources,
    zone: ZoneId = ZoneId.systemDefault(),
): String {
    if (isOnAt(now)) return "now, ${timeLeftSpoken(end, now, resources)}"
    val time = clockTime(start, use24Hour)
    val day = start.atZone(zone)
    return if (day.toLocalDate() == now.atZone(zone).toLocalDate()) time else "${WholeWeekday.format(day)} $time"
}

/** "Tonight", or "Saturday" in full. */
internal fun GuideJump.spoken(zone: ZoneId = ZoneId.systemDefault()): String =
    if (kind == GuideJump.Kind.DAY) WholeWeekday.format(target.atZone(zone)) else label

/** "Sat, Dec 27 · 6:00 PM – 7:37 PM". */
internal fun Programme.times(use24Hour: Boolean): String =
    "${Date.format(start.atZone(ZoneId.systemDefault()))} · ${clockTime(start, use24Hour)} – ${clockTime(end, use24Hour)}"

/** [times] for a screen reader: "Saturday, December 27, 6:00 PM to 7:37 PM". */
internal fun Programme.timesSpoken(use24Hour: Boolean): String =
    "${WholeDate.format(start.atZone(ZoneId.systemDefault()))}, ${clockTime(start, use24Hour)} to ${clockTime(end, use24Hour)}"

/** "Thu, Dec 25 · 2:55 AM". */
internal fun dateAndTime(
    now: Instant,
    use24Hour: Boolean,
): String = "${Date.format(now.atZone(ZoneId.systemDefault()))} · ${clockTime(now, use24Hour)}"

/** All of a programme's card in words. */
internal fun Programme.spoken(
    channel: VirtualChannel,
    now: Instant,
    use24Hour: Boolean,
    resources: Resources,
): String =
    listOfNotNull(
        channel.name,
        title,
        detail,
        "new".takeIf {
            isNew
        },
        airsSpoken(now, use24Hour, resources = resources),
    ).joinToString(", ")

private val RailColors =
    listOf(
        Color(0xFF4DC7CC),
        Color(0xFFF2A640),
        Color(0xFFED5C7A),
        Color(0xFF66CC80),
        Color(0xFF5CADE6),
        Color(0xFFE0C759),
    )

/** The colour beside a channel's name, by its place in the guide. Never the purple of what is on now. */
internal fun railColor(index: Int): Color = RailColors[index % RailColors.size]
