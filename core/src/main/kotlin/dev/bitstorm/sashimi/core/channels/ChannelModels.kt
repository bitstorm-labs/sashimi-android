package dev.bitstorm.sashimi.core.channels

import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.EpisodeLetters
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.model.cleanedYouTubeTitle
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset

/** What the row and the pages about channels are called. */
const val CHANNELS_TITLE = "SashimiTV"

/** A channel of the server's Channels plugin. */
@Serializable
data class VirtualChannel(
    @SerialName("Id") val id: String,
    @SerialName("Name") val name: String,
    @SerialName("Number") val number: Int = 0,
    /** What the channel is, not what is on it. */
    @SerialName("Description") val description: String? = null,
    /** Names the picture, so that a new one gets a new address. */
    @SerialName("Logo") val logo: String? = null,
) {
    fun isSameAs(otherId: String) = channelKey(id) == channelKey(otherId)
}

/** The plugin writes ids with dashes in some answers and without in others. */
internal fun channelKey(id: String): String = id.replace("-", "").lowercase()

/** What a channel airs, and how far in it is. */
@Serializable
data class ChannelNowPlaying(
    @SerialName("ItemId") val itemId: String,
    /** How far the broadcast is, whoever watches. Never a resume point, and never reported as one. */
    @SerialName("StartPositionSeconds") val startPositionSeconds: Double = 0.0,
    @SerialName("StartUtc") @Serializable(with = UtcSerializer::class) val start: Instant,
    @SerialName("EndUtc") @Serializable(with = UtcSerializer::class) val end: Instant,
    /** Between two programmes: [itemId] is the next, and begins at [start]. */
    @SerialName("IsBreak") val isBreak: Boolean = false,
) {
    /** How long it still runs, by the server's own clock. */
    val left: Duration
        get() = Duration.between(start, end).minusMillis((startPositionSeconds * MS_PER_SECOND).toLong())
}

/** A channel and its programmes, from the guide. */
@Serializable
data class ChannelGuide(
    @SerialName("Id") val id: String,
    @SerialName("Name") val name: String,
    @SerialName("Number") val number: Int = 0,
    @SerialName("Description") val description: String? = null,
    @SerialName("Logo") val logo: String? = null,
    @SerialName("Programs") val programmes: List<Programme> = emptyList(),
) {
    val channel: VirtualChannel get() = VirtualChannel(id, name, number, description, logo)
}

/** One airing in the guide. */
@Serializable
data class Programme(
    @SerialName("ItemId") val itemId: String,
    /** The guide cuts the one on air to the moment it was asked for: see [realStart]. */
    @SerialName("StartUtc") @Serializable(with = UtcSerializer::class) val start: Instant,
    @SerialName("EndUtc") @Serializable(with = UtcSerializer::class) val end: Instant,
    /** How far in it was at [start]. */
    @SerialName("StartPositionSeconds") val startPositionSeconds: Double = 0.0,
    @SerialName("Name") val name: String? = null,
    @SerialName("Type") val type: String? = null,
    @SerialName("SeriesName") val seriesName: String? = null,
    @SerialName("SeasonNumber") val season: Int? = null,
    @SerialName("EpisodeNumber") val episode: Int? = null,
    @SerialName("ProductionYear") val year: Int? = null,
    /** Added to the library within the last week. */
    @SerialName("IsNew") val isNew: Boolean = false,
) {
    val realStart: Instant get() = start.minusMillis((startPositionSeconds * MS_PER_SECOND).toLong())

    fun isOnAt(time: Instant) = time >= start && time < end

    val title: String get() = programmeTitle(type == ItemType.EPISODE.wireName, name, seriesName)
    val detail: ProgrammeLine? get() = programmeDetail(type == ItemType.EPISODE.wireName, name, seriesName, season, episode, year)
}

val BaseItemDto.programmeTitle: String get() = programmeTitle(type == ItemType.EPISODE, name, seriesName)
val BaseItemDto.programmeDetail: ProgrammeLine?
    get() = programmeDetail(type == ItemType.EPISODE, name, seriesName, parentIndexNumber, indexNumber, productionYear)

private fun programmeTitle(
    isEpisode: Boolean,
    name: String?,
    seriesName: String?,
): String = (if (isEpisode) seriesName ?: name else name).orEmpty().cleanedYouTubeTitle()

/** "S2 E5 · The Long Way Down" for an episode, the year for a film. */
data class ProgrammeLine(
    val season: Int?,
    val episode: Int?,
    /** An episode's own name, or a film's year. */
    val rest: String?,
) {
    fun words(letters: EpisodeLetters): String {
        val code = if (season != null && episode != null) letters.code(season, episode, " ") else null
        return listOfNotNull(code, rest).joinToString(" · ")
    }
}

private fun programmeDetail(
    isEpisode: Boolean,
    name: String?,
    seriesName: String?,
    season: Int?,
    episode: Int?,
    year: Int?,
): ProgrammeLine? {
    if (!isEpisode) return year?.let { ProgrammeLine(null, null, it.toString()) }
    // A video channel numbers its uploads by date ("S2025 E102999"), which says nothing.
    val isDated = season != null && episode != null && season >= FIRST_YEAR && episode > LAST_REAL_EPISODE
    val isNumbered = season != null && episode != null && !isDated
    // Many episodes are named after their show.
    val own = name?.takeUnless { it == seriesName || it == seriesName?.replace(Regex(""" \(\d{4}\)$"""), "") }
    if (!isNumbered && own.isNullOrEmpty()) return null
    return ProgrammeLine(season.takeIf { isNumbered }, episode.takeIf { isNumbered }, own)
}

private const val FIRST_YEAR = 1900
private const val LAST_REAL_EPISODE = 999
internal const val MS_PER_SECOND = 1_000L

/** .NET's dates: up to seven digits after the second, and always UTC, said or not. */
internal object UtcSerializer : KSerializer<Instant> {
    override val descriptor = PrimitiveSerialDescriptor("Utc", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): Instant {
        val text = decoder.decodeString()
        return if (text.endsWith("Z")) Instant.parse(text) else LocalDateTime.parse(text).toInstant(ZoneOffset.UTC)
    }

    override fun serialize(
        encoder: Encoder,
        value: Instant,
    ) = encoder.encodeString(value.toString())
}
