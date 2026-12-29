package dev.bitstorm.sashimi.ui.channels

import android.content.res.Resources
import android.text.format.DateFormat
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
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.channels.GuideJump
import dev.bitstorm.sashimi.core.channels.Programme
import dev.bitstorm.sashimi.core.channels.ProgrammeGuide
import dev.bitstorm.sashimi.core.channels.VirtualChannel
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.util.episodeLetters
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The week's guide, and where in it the viewer is. */
class GuideViewModel(
    private val client: JellyfinClient = ServiceLocator.jellyfin,
) : ViewModel() {
    val guide = ProgrammeGuide(client, ServiceLocator.serverClock)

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

    /** For as long as the guide is in sight: again whenever somebody changes the channels in the app. */
    suspend fun keepUpWithChanges() {
        ServiceLocator.channelManagement.changes.collect { guide.load() }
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
    LaunchedEffect(vm) { vm.keepUpWithChanges() }
    return vm
}

/** A programme the viewer asked about: too early to watch it. */
internal data class PickedProgramme(
    val channel: VirtualChannel,
    val programme: Programme,
)

private const val MINUTES_PER_HOUR = 60

// Made as they are used: the language of the app can change while it runs.
private fun weekday(time: ZonedDateTime) = DateTimeFormatter.ofPattern("EEE", Locale.getDefault()).format(time)

private fun wholeWeekday(time: ZonedDateTime) = DateTimeFormatter.ofPattern("EEEE", Locale.getDefault()).format(time)

/** A date with the parts of [skeleton], in the order and punctuation the language writes them. */
internal fun localDate(
    skeleton: String,
    time: ZonedDateTime,
): String {
    val locale = Locale.getDefault()
    return DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale).format(time)
}

/** "Sat, Dec 27". */
internal fun shortDay(time: Instant): String = localDate("EEEMMMd", time.atZone(ZoneId.systemDefault()))

/** "Saturday, December 27". */
internal fun wholeDay(time: Instant): String = localDate("EEEEMMMMd", time.atZone(ZoneId.systemDefault()))

/** "1h 37m left", "12 min left". */
internal fun timeLeft(
    until: Instant,
    now: Instant,
    resources: Resources,
): String {
    val minutes = minutesLeft(until, now)
    return if (minutes < MINUTES_PER_HOUR) {
        resources.getString(R.string.player_card_minutes_left, minutes)
    } else {
        resources.getString(R.string.common_remaining_hours_minutes, minutes / MINUTES_PER_HOUR, minutes % MINUTES_PER_HOUR)
    }
}

/** "Now · 12 min left", "6:30 PM", or "Sat 6:00 PM" for another day. */
internal fun Programme.airs(
    now: Instant,
    use24Hour: Boolean,
    resources: Resources,
    zone: ZoneId = ZoneId.systemDefault(),
): String {
    if (isOnAt(now)) return resources.getString(R.string.player_guide_now_time_left, timeLeft(end, now, resources))
    val time = clockTime(start, use24Hour)
    val day = start.atZone(zone)
    if (day.toLocalDate() == now.atZone(zone).toLocalDate()) return time
    return resources.getString(R.string.player_guide_day_time, weekday(day), time)
}

/** [airs] for a screen reader, to which "Sat" is a word and "53m" a length: "now, 1 hour 53 minutes left", "Saturday 6:00 PM". */
internal fun Programme.airsSpoken(
    now: Instant,
    use24Hour: Boolean,
    resources: Resources,
    zone: ZoneId = ZoneId.systemDefault(),
): String {
    if (isOnAt(now)) return resources.getString(R.string.player_guide_now_spoken, timeLeftSpoken(end, now, resources))
    val time = clockTime(start, use24Hour)
    val day = start.atZone(zone)
    if (day.toLocalDate() == now.atZone(zone).toLocalDate()) return time
    return resources.getString(R.string.player_guide_day_time, wholeWeekday(day), time)
}

/** "Now", "Tonight", "Sat". */
internal fun GuideJump.label(
    resources: Resources,
    zone: ZoneId = ZoneId.systemDefault(),
): String =
    when (kind) {
        GuideJump.Kind.NOW -> resources.getString(R.string.player_guide_now)
        GuideJump.Kind.TONIGHT -> resources.getString(R.string.player_guide_tonight)
        GuideJump.Kind.DAY -> weekday(target.atZone(zone))
    }

/** "Tonight", or "Saturday" in full. */
internal fun GuideJump.spoken(
    resources: Resources,
    zone: ZoneId = ZoneId.systemDefault(),
): String = if (kind == GuideJump.Kind.DAY) wholeWeekday(target.atZone(zone)) else label(resources, zone)

/** "Sat, Dec 27 · 6:00 PM – 7:37 PM". */
internal fun Programme.times(
    use24Hour: Boolean,
    resources: Resources,
): String = resources.getString(R.string.player_guide_times, shortDay(start), clockTime(start, use24Hour), clockTime(end, use24Hour))

/** [times] for a screen reader: "Saturday, December 27, 6:00 PM to 7:37 PM". */
internal fun Programme.timesSpoken(
    use24Hour: Boolean,
    resources: Resources,
): String = resources.getString(R.string.player_guide_times_spoken, wholeDay(start), clockTime(start, use24Hour), clockTime(end, use24Hour))

/** "Thu, Dec 25 · 2:55 AM". */
internal fun dateAndTime(
    now: Instant,
    use24Hour: Boolean,
    resources: Resources,
): String = resources.getString(R.string.player_guide_date_time, shortDay(now), clockTime(now, use24Hour))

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
        detail?.words(resources.episodeLetters()),
        resources.getString(R.string.player_guide_new_spoken).takeIf { isNew },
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
