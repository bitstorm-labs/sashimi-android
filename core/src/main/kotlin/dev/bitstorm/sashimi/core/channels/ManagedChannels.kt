package dev.bitstorm.sashimi.core.channels

import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.network.JellyfinError
import dev.bitstorm.sashimi.core.network.ServerFailure
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** A channel as its administrator sees it: its name, its logo and what was put on it by hand. */
@Serializable
data class ManagedChannel(
    @SerialName("Id") val id: String,
    @SerialName("Name") val name: String,
    @SerialName("Number") val number: Int? = null,
    /** One of the plugin's logos by its key, whichever a season shows today. */
    @SerialName("Logo") val logo: String? = null,
    /** It has parts of the day or of the year, and a title goes on one of those. */
    @SerialName("IsScheduled") val isScheduled: Boolean = false,
    @SerialName("Dayparts") val dayparts: List<ManagedDaypart> = emptyList(),
) {
    fun isSameAs(otherId: String) = channelKey(id) == channelKey(otherId)

    /** Titles put on it by hand, in all of its dayparts. */
    val addedCount: Int get() = dayparts.sumOf { it.added.size }

    /**
     * Whether taking [title] out leaves nothing to air. The server takes a series out of the one daypart
     * that is named, and a film out of the whole channel.
     */
    fun goesOffAirWithout(
        title: String,
        daypart: Int?,
    ): Boolean {
        if (dayparts.any { it.rule != null }) return false
        return dayparts.none { part ->
            part.added.any { !it.isSameAs(title) || (it.isSeries && daypart != null && part.index != daypart) }
        }
    }

    companion object {
        const val LONGEST_NAME = 64
    }
}

/** A part of the day a channel airs its own titles in. Every channel has at least one. */
@Serializable
data class ManagedDaypart(
    @SerialName("Index") val index: Int,
    @SerialName("Name") val name: String = "",
    @SerialName("StartMinutes") val startMinutes: Int = 0,
    @SerialName("EndMinutes") val endMinutes: Int = MINUTES_PER_DAY,
    /** Only for a part of the year. */
    @SerialName("IsSeasonal") val isSeasonal: Boolean = false,
    /** Put there by hand, so these can be taken out again. */
    @SerialName("AddedItems") val added: List<ManagedTitle> = emptyList(),
    @SerialName("RuleSummary") private val ruleSummary: String? = null,
) {
    /** What else it airs, in the server's words ("Science Fiction"). Null when that is nothing. */
    val rule: String? get() = ruleSummary?.ifBlank { null }

    val isAllDay: Boolean get() = startMinutes == 0 && (endMinutes == MINUTES_PER_DAY || endMinutes == 0)

    private companion object {
        const val MINUTES_PER_DAY = 1_440
    }
}

@Serializable
data class ManagedTitle(
    @SerialName("Id") val id: String,
    @SerialName("Name") val name: String,
    @SerialName("Type") val type: String? = null,
    @SerialName("ProductionYear") val year: Int? = null,
) {
    val isSeries: Boolean get() = type == ItemType.SERIES.wireName

    fun isSameAs(otherId: String) = channelKey(id) == channelKey(otherId)
}

/** Whether a title airs in one daypart of a channel, and why. */
@Serializable
data class ChannelMembership(
    @SerialName("ChannelId") val channelId: String,
    @SerialName("DaypartIndex") val daypart: Int = 0,
    @SerialName("State") private val state: String? = null,
    @SerialName("RuleSummary") private val ruleSummary: String? = null,
) {
    val onAir: TitleOnAir
        get() =
            when (state) {
                "Added" -> TitleOnAir.ADDED
                "ViaRule" -> TitleOnAir.BY_RULE
                // Also what a newer plugin calls something else.
                else -> TitleOnAir.NOT
            }

    val rule: String? get() = ruleSummary?.ifBlank { null }
}

enum class TitleOnAir {
    /** By hand: it can be taken out again. */
    ADDED,

    /** Through a genre or a library, which only the server's dashboard changes. */
    BY_RULE,
    NOT,
}

/** What goes on a channel from a title's page: the whole series for an episode or a season. */
data class ChannelTitle(
    val id: String,
    val name: String,
) {
    companion object {
        /** Null for what a channel can't air. */
        fun of(item: BaseItemDto): ChannelTitle? =
            when (item.type) {
                ItemType.MOVIE, ItemType.VIDEO, ItemType.SERIES -> ChannelTitle(item.id, item.name)
                ItemType.EPISODE, ItemType.SEASON -> item.seriesId?.let { ChannelTitle(it, item.seriesName ?: item.name) }
                else -> null
            }
    }
}

/** A channel, or one daypart of it, that a title can be put on or taken off. */
data class ChannelChoice(
    val channelId: String,
    /** Null leaves it to the server. */
    val daypart: Int?,
    val name: String,
    val onAir: TitleOnAir,
    val rule: String? = null,
) {
    val isChecked: Boolean get() = onAir != TitleOnAir.NOT
    val canChange: Boolean get() = onAir != TitleOnAir.BY_RULE
}

/** A channel in Add to Channel. */
data class ChannelChoices(
    val channel: ManagedChannel,
    /** The channel itself when it isn't scheduled, else each of its dayparts. */
    val choices: List<ChannelChoice>,
) {
    /** What to press for the whole channel. Null when a daypart is to be picked first. */
    val single: ChannelChoice? get() = choices.singleOrNull().takeIf { !channel.isScheduled }

    companion object {
        fun of(
            channels: List<ManagedChannel>,
            memberships: List<ChannelMembership>,
        ): List<ChannelChoices> =
            channels.map { channel ->
                val here = memberships.filter { channel.isSameAs(it.channelId) }
                ChannelChoices(channel, if (channel.isScheduled) channel.byDaypart(here) else listOf(channel.asOne(here)))
            }

        private fun ManagedChannel.byDaypart(here: List<ChannelMembership>) =
            dayparts.map { part ->
                val membership = here.firstOrNull { it.daypart == part.index }
                ChannelChoice(id, part.index, part.name, membership?.onAir ?: TitleOnAir.NOT, membership?.rule ?: part.rule)
            }

        private fun ManagedChannel.asOne(here: List<ChannelMembership>): ChannelChoice {
            val added = here.firstOrNull { it.onAir == TitleOnAir.ADDED }
            val byRule = here.firstOrNull { it.onAir == TitleOnAir.BY_RULE }
            val shown = added ?: byRule
            // It is taken out of where it was put. Where it goes is up to the server.
            return ChannelChoice(id, added?.daypart, name, shown?.onAir ?: TitleOnAir.NOT, byRule?.rule)
        }
    }
}

/** Why a change to the channels, or a look at them, came to nothing. */
sealed interface ChannelTrouble {
    /** The server's own words, in whatever language it has them. */
    data class InItsWords(
        val words: String,
    ) : ChannelTrouble

    data object NotAccepted : ChannelTrouble

    data object NotAdmin : ChannelTrouble

    /** The plugin is older than this. */
    data object PluginTooOld : ChannelTrouble

    /** The channel or the title is no longer there, or comes from a rule. */
    data object Gone : ChannelTrouble

    data class Server(
        val failure: ServerFailure,
    ) : ChannelTrouble

    companion object {
        private const val BAD_REQUEST = 400
        private const val NOT_FOUND = 404

        fun of(
            error: Throwable,
            /** The channels were asked for, not changed. */
            isLoading: Boolean,
        ): ChannelTrouble {
            if (error is JellyfinError.Forbidden) return NotAdmin
            val answer = error as? JellyfinError.HttpError
            return when {
                answer?.serverWords != null -> InItsWords(answer.serverWords)
                answer?.statusCode == BAD_REQUEST -> NotAccepted
                answer?.statusCode == NOT_FOUND -> if (isLoading) PluginTooOld else Gone
                else -> Server(ServerFailure.of(error))
            }
        }
    }
}

@Serializable
internal data class NewChannelBody(
    @SerialName("Name") val name: String,
    @SerialName("Logo") val logo: String? = null,
    @SerialName("SeedItemId") val seedItemId: String? = null,
)

/** Only what is to change: the rest is left out, and stays. */
@Serializable
internal data class ChannelChangeBody(
    @SerialName("Name") val name: String? = null,
    @SerialName("Logo") val logo: String? = null,
)

@Serializable
internal data class ChannelItemBody(
    @SerialName("ItemId") val itemId: String,
    @SerialName("DaypartIndex") val daypart: Int? = null,
)

/** How the plugin says no. */
@Serializable
internal data class ProblemBody(
    val detail: String? = null,
)

/** "cozy-autumn" as "Cozy Autumn". */
fun logoName(key: String): String = key.logoWords().joinToString(" ") { word -> word.replaceFirstChar { it.uppercaseChar() } }

/** For a channel without a logo: "Late Films" as "LF". */
fun channelInitials(name: String): String =
    name
        .logoWords()
        .take(2)
        .joinToString("") { it.take(it.offsetByCodePoints(0, 1)) }
        .uppercase()

private fun String.logoWords() = split('-', '_', ' ').filter { it.isNotEmpty() }
