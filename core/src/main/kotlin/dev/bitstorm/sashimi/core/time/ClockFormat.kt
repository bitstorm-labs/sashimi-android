package dev.bitstorm.sashimi.core.time

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAccessor
import java.util.Locale

/**
 * The one wall-clock formatter for every user-visible time of day (detail
 * "Ends at", and any future player clock / "Finishes at" / guide times).
 * Honours the 24-Hour Time setting ([dev.bitstorm.sashimi.core.settings.AppSettings.use24HourTime]),
 * matching the other clients exactly: 12h -> "9:45 PM", 24h -> "21:45"
 * (zero-padded hour, "HH:mm", like sashimi-apple and sashimi-roku's TimeFormat).
 */
object ClockFormat {
    private const val TWELVE_HOUR = "h:mm a"
    private const val TWENTY_FOUR_HOUR = "HH:mm"

    /** Japanese puts "午後" before the hour. */
    private const val TWELVE_HOUR_JAPANESE = "ah:mm"

    /** Time of day for [time] (anything carrying hour + minute), written as [locale] writes it. */
    fun time(
        time: TemporalAccessor,
        use24Hour: Boolean,
        locale: Locale = Locale.getDefault(),
    ): String {
        val pattern =
            when {
                use24Hour -> TWENTY_FOUR_HOUR
                locale.language == Locale.JAPANESE.language -> TWELVE_HOUR_JAPANESE
                else -> TWELVE_HOUR
            }
        return DateTimeFormatter.ofPattern(pattern, locale).format(time)
    }

    /** A position or a length: "0:09", "12:04", "1:02:03"; "0:00" for anything below a second. */
    fun elapsed(
        seconds: Long,
        locale: Locale = Locale.US,
    ): String {
        val total = seconds.coerceAtLeast(0)
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) String.format(locale, "%d:%02d:%02d", h, m, s) else String.format(locale, "%d:%02d", m, s)
    }

    /**
     * Wall-clock time [durationTicks] after [now], or null for a non-positive
     * duration. Used for "Ends at" / "Finishes at".
     */
    fun endTime(
        durationTicks: Long,
        use24Hour: Boolean,
        now: Instant = Instant.now(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): String? {
        if (durationTicks <= 0) return null
        val end = now.plusSeconds(durationTicks / Ticks.PER_SECOND).atZone(zone)
        return time(end, use24Hour)
    }
}
