package dev.bitstorm.sashimi.ui.channels

import dev.bitstorm.sashimi.core.channels.ChannelGuide
import dev.bitstorm.sashimi.core.channels.ChannelReminder
import dev.bitstorm.sashimi.core.channels.ChannelReminders
import dev.bitstorm.sashimi.core.channels.GuideState
import dev.bitstorm.sashimi.core.channels.Programme
import dev.bitstorm.sashimi.core.channels.ReminderAlarm
import dev.bitstorm.sashimi.core.channels.ReminderStore
import dev.bitstorm.sashimi.core.channels.ServerClock
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** Eight at night, wherever the test runs. */
internal val Evening: Instant = LocalDateTime.of(2026, 12, 24, 20, 0).atZone(ZoneId.systemDefault()).toInstant()

private val Titles =
    listOf(
        "Marrow Bay Radio",
        "The Paper Regatta",
        "Low Tide",
        "Night Desk",
        "A Very Long Way Down the Winding River",
        "Salt Road",
        "Amber Signal",
    )

/** [count] programmes of 40 minutes. The first began a while ago, as the guide says it. */
internal fun week(
    channel: String,
    count: Int = 40,
): List<Programme> =
    List(count) {
        val start = Evening.plusSeconds(it * 2_400L)
        Programme(
            itemId = "$channel-$it",
            start = start,
            end = start.plusSeconds(2_400),
            startPositionSeconds = if (it == 0) 600.0 else 0.0,
            name = Titles[(it + channel.length) % Titles.size],
            type = "Movie",
            year = 1980 + it % 45,
            isNew = it % 5 == 2,
        )
    }

internal fun guideChannel(
    name: String,
    programmes: List<Programme> = week(name),
) = ChannelGuide(name.lowercase(), name, 7, "What $name is about, in a line that can be long", logo = "x", programmes = programmes)

internal val Channels = listOf("Late Films", "Deep Space", "Kids", "The Reel", "Night Shift", "Kitchen", "Trains", "Quiet Hours")

internal fun aGuide() = GuideState(Channels.map { guideChannel(it, if (it == "Kids") emptyList() else week(it)) }, isLoading = false)

internal fun aFilm(id: String) =
    BaseItemDto(
        id = id,
        name = "Film",
        type = ItemType.MOVIE,
        overview = "The tide stops coming in one winter, and only the lighthouse keeper seems to notice.",
    )

/** Reminders nobody keeps, at [Evening] until [clock] says otherwise. */
internal fun someReminders(clock: () -> Instant = { Evening }): ChannelReminders {
    val store =
        object : ReminderStore {
            override fun load() = emptyList<ChannelReminder>()

            override fun save(reminders: List<ChannelReminder>) = Unit
        }
    val phone =
        object : ReminderAlarm {
            override fun canNotify() = true

            override fun set(at: Instant?) = Unit
        }
    return ChannelReminders(store, phone, ServerClock(device = clock)).also { it.useAccount("alice") }
}

internal fun ChannelReminders.set(
    title: String,
    start: Instant,
    channel: String = "Late Films",
) = toggle(guideChannel(channel).channel, Programme("x", start, start.plusSeconds(2_400), name = title, type = "Movie"))
