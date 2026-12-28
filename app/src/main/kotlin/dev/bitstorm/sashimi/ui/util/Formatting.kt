package dev.bitstorm.sashimi.ui.util

import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.time.ClockFormat
import dev.bitstorm.sashimi.core.time.Ticks
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * Formatting helpers ported from the Swift detail/card views (PhoneDetailView,
 * MobileContinueWatchingCard). Kept UI-agnostic so they read the same across
 * every surface. What holds words comes back as [UiText]; dates follow the app's language.
 */
object Formatting {
    /** "1h 23m" / "45 min". Port of formatRuntime. */
    fun runtime(ticks: Long): UiText {
        val seconds = ticks / Ticks.PER_SECOND
        val hours = (seconds / 3600).toInt()
        val minutes = ((seconds % 3600) / 60).toInt()
        return if (hours > 0) {
            uiText(R.string.common_runtime_hours_minutes, hours, minutes)
        } else {
            uiText(R.string.common_runtime_minutes, minutes)
        }
    }

    /** Short "42 min" runtime used in episode rows. */
    fun runtimeMinutes(ticks: Long): UiText = uiText(R.string.common_runtime_minutes, (ticks / Ticks.PER_SECOND / 60).toInt())

    /** "1h 5m left" / "23m left" from total + played ticks. Port of remainingTimeText. */
    fun remaining(
        totalTicks: Long,
        playedTicks: Long,
    ): UiText {
        // Played past the runtime (a longer cut, or a server runtime that is short): nothing left, never negative.
        val seconds = ((totalTicks - playedTicks) / Ticks.PER_SECOND).coerceAtLeast(0)
        val hours = (seconds / 3600).toInt()
        val minutes = ((seconds % 3600) / 60).toInt()
        return if (hours > 0) {
            uiText(R.string.common_remaining_hours_minutes, hours, minutes)
        } else {
            uiText(R.string.common_remaining_minutes, minutes)
        }
    }

    /** [remaining] for a screen reader, which takes "23m" for metres: "1 hour 5 minutes left". */
    fun remainingSpoken(
        totalTicks: Long,
        playedTicks: Long,
    ): UiText = leftSpoken(((totalTicks - playedTicks) / Ticks.PER_SECOND).coerceAtLeast(0) / 60)

    /** "23 minutes left", "1 hour 5 minutes left", read out. */
    fun leftSpoken(total: Long): UiText {
        val hours = (total / 60).toInt()
        val minutes = (total % 60).toInt()
        return when {
            total <= 0L -> uiText(R.string.common_remaining_under_a_minute)
            hours == 0 -> uiPlural(R.plurals.common_spoken_left_minutes, minutes)
            minutes == 0 -> uiPlural(R.plurals.common_spoken_left_hours, hours)
            else ->
                uiText(
                    R.string.common_spoken_left_hours_minutes,
                    uiPlural(R.plurals.common_spoken_hours, hours),
                    uiPlural(R.plurals.common_spoken_minutes, minutes),
                )
        }
    }

    /** A position or a length in words: "1 hour 5 minutes", "20 minutes 52 seconds". */
    fun spoken(seconds: Long): UiText {
        val total = seconds.coerceAtLeast(0)
        val words =
            listOf(
                total / 3600 to R.plurals.common_spoken_hours,
                (total % 3600) / 60 to R.plurals.common_spoken_minutes,
                total % 60 to R.plurals.common_spoken_seconds,
            ).filter { (count, _) -> count > 0 }.map { (count, unit) -> uiPlural(unit, count.toInt()) }
        return when (words.size) {
            0 -> uiPlural(R.plurals.common_spoken_seconds, 0)
            1 -> words[0]
            2 -> uiText(R.string.common_spoken_two, words[0], words[1])
            else -> uiText(R.string.common_spoken_three, words[0], words[1], words[2])
        }
    }

    /**
     * "Ends at 9:41 PM" (or "Ends at 21:41" with 24-Hour Time) from now +
     * runtime. Port of endsAtText (accent-colored in UI).
     */
    fun endsAt(
        ticks: Long,
        use24Hour: Boolean,
    ): UiText? = ClockFormat.endTime(ticks, use24Hour)?.let { uiText(R.string.common_ends_at, it) }

    /** "November 8, 2024" (long premiere date). Port of premiereDateLongText. */
    fun premiereDateLong(raw: String?): String? = parse(raw)?.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG))

    /** "Nov 8, 2024" (short air date for episode rows). Port of shortAirDateText. */
    fun shortAirDate(raw: String?): String? = parse(raw)?.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))

    /**
     * The detail metadata line before "Ends at": "2023 • 3h 0m" for a movie
     * (release year, then runtime), "November 8, 2024 • 45 min" for an episode.
     * A movie whose library carries only PremiereDate still gets its year
     * (displayYear), rather than nothing. Port of PhoneDetailView.metadataParts.
     */
    fun detailMetadata(item: BaseItemDto): List<UiText> =
        buildList {
            if (item.type == ItemType.MOVIE) {
                item.displayYear?.let { add(UiText.Raw(it.toString())) }
            } else {
                (premiereDateLong(item.premiereDate) ?: item.productionYear?.toString())?.let { add(UiText.Raw(it)) }
            }
            item.runTimeTicks?.let { add(runtime(it)) }
        }

    /** Codec wordmark used on media badges. Port of PhoneDetailView.formatCodec. */
    fun codec(codec: String): String =
        when (codec.uppercase(Locale.US)) {
            "HEVC", "H265" -> "HEVC"
            "H264", "AVC" -> "H.264"
            "AV1" -> "AV1"
            "AAC" -> "AAC"
            "AC3" -> "Dolby Digital"
            "EAC3" -> "Dolby Digital+"
            "TRUEHD" -> "Dolby TrueHD"
            "DTS" -> "DTS"
            "FLAC" -> "FLAC"
            else -> codec.uppercase(Locale.US)
        }

    /** "Stereo" / "5.1" / "7.1". Port of formatChannels. */
    fun channels(channels: Int): UiText =
        when (channels) {
            1 -> uiText(R.string.player_sound_mono)
            2 -> uiText(R.string.player_sound_stereo)
            6 -> UiText.Raw("5.1")
            8 -> UiText.Raw("7.1")
            else -> uiText(R.string.common_sound_channels, channels)
        }

    /**
     * Strips http(s) URLs from overview text (YouTube descriptions are full of
     * them). Port of PhoneDetailView.stripURLs.
     */
    fun stripUrls(text: String): String = URL_REGEX.replace(text, "").replace("  ", " ").trim()

    private fun parse(raw: String?): java.time.ZonedDateTime? {
        if (raw.isNullOrEmpty()) return null
        return runCatching { OffsetDateTime.parse(raw).atZoneSameInstant(ZoneId.systemDefault()) }
            .recoverCatching { Instant.parse(raw).atZone(ZoneId.systemDefault()) }
            .getOrNull()
    }

    private val URL_REGEX = Regex("https?://\\S+")
}
