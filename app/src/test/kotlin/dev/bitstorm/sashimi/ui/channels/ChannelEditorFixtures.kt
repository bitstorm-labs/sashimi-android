package dev.bitstorm.sashimi.ui.channels

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.bitstorm.sashimi.core.channels.ChannelChoice
import dev.bitstorm.sashimi.core.channels.ChannelEditorState
import dev.bitstorm.sashimi.core.channels.ChannelMembership
import dev.bitstorm.sashimi.core.channels.ChannelTitle
import dev.bitstorm.sashimi.core.channels.ManagedChannel
import dev.bitstorm.sashimi.core.channels.ManagedDaypart
import dev.bitstorm.sashimi.core.channels.ManagedTitle
import dev.bitstorm.sashimi.core.channels.TitleOnAir

internal val LanternHouse = ManagedTitle("s1", "Lantern House", "Series", 2018)
private val LowTide = ManagedTitle("f1", "Low Tide", "Movie", 1999)
private val NightDesk = ManagedTitle("s2", "Night Desk", "Series", 2021)
private val Regatta = ManagedTitle("f2", "The Paper Regatta", "Movie", 2007)

internal val TheTitle = ChannelTitle("s1", "Lantern House")

/** A server's channels in memory, which the pages change. */
internal class SomeChannels {
    var state by mutableStateOf(
        ChannelEditorState(
            channels =
                listOf(
                    ManagedChannel(
                        "late",
                        "Late Films",
                        1,
                        "late-films",
                        dayparts = listOf(ManagedDaypart(0, added = listOf(LowTide, Regatta))),
                    ),
                    ManagedChannel("lamp", "Lantern Nights", 2, dayparts = listOf(ManagedDaypart(0, added = listOf(LanternHouse)))),
                    ManagedChannel(
                        "space",
                        "Deep Space",
                        3,
                        "deep-space",
                        dayparts = listOf(ManagedDaypart(0, ruleSummary = "Science Fiction")),
                    ),
                    ManagedChannel(
                        "day",
                        "All Day Long",
                        4,
                        "all-day-long",
                        isScheduled = true,
                        dayparts =
                            listOf(
                                ManagedDaypart(0, "Morning", 360, 720, added = listOf(NightDesk)),
                                ManagedDaypart(1, "Evening", 1_080, 1_440, ruleSummary = "Drama, Comedy"),
                                ManagedDaypart(2, "December", isSeasonal = true),
                            ),
                    ),
                ),
            memberships =
                listOf(
                    member("lamp", 0, "Added"),
                    member("space", 0, "ViaRule", "Science Fiction"),
                    member("day", 1, "ViaRule", "Drama"),
                ),
            logos = listOf("late-films", "deep-space", "all-day-long", "cozy-autumn", "kids", "kitchen"),
            isLoading = false,
        ),
    )
    val done = mutableListOf<String>()

    val actions =
        ChannelEditorActions(
            onRetry = { done += "retry" },
            onToggle = ::toggle,
            onCreate = { name, logo, onMade ->
                done += "create $name $logo"
                state = state.copy(channels = state.channels + ManagedChannel("fresh", name, 5, logo, dayparts = listOf(ManagedDaypart(0))))
                onMade()
            },
            onRename = { id, name ->
                done += "rename $id $name"
                change(id) { it.copy(name = name) }
            },
            onLogo = { id, logo ->
                done += "logo $id $logo"
                change(id) { it.copy(logo = logo) }
            },
            onRemove = { id, title, daypart ->
                done += "remove $id ${title.id} $daypart"
                change(id) { channel ->
                    channel.copy(
                        dayparts = channel.dayparts.map { if (it.index == daypart) it.copy(added = it.added - title) else it },
                    )
                }
            },
            onDelete = { id ->
                done += "delete $id"
                state = state.copy(channels = state.channels.filterNot { it.id == id })
            },
            onFailureSeen = { state = state.copy(failure = null) },
        )

    private fun toggle(choice: ChannelChoice) {
        done += "toggle ${choice.channelId} ${choice.daypart}"
        val part = choice.daypart ?: 0
        val others = state.memberships.filterNot { it.channelId == choice.channelId && it.daypart == part }
        val now = member(choice.channelId, part, if (choice.onAir == TitleOnAir.ADDED) "None" else "Added")
        state = state.copy(memberships = others + now)
    }

    private fun change(
        id: String,
        change: (ManagedChannel) -> ManagedChannel,
    ) {
        state = state.copy(channels = state.channels.map { if (it.id == id) change(it) else it })
    }
}

private fun member(
    channel: String,
    daypart: Int,
    state: String,
    rule: String? = null,
) = ChannelMembership(channel, daypart, state, rule)
