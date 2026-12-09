package dev.bitstorm.sashimi.core.wrapped

import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

/** Fixed Wrapped copy. Pure strings, US grouping, sentence case. */
object WrappedFormat {
    private const val HOUR = 3_600L
    private const val DAY = 86_400L
    private val monthDayFormat = DateTimeFormatter.ofPattern("MMM d", Locale.US)

    private fun grouped(n: Number): String = NumberFormat.getIntegerInstance(Locale.US).format(n)

    private fun plural(
        n: Int,
        one: String,
        many: String,
    ) = "${grouped(n)} ${if (n == 1) one else many}"

    /** Whole hours, floored: `789 hours`. */
    fun hours(seconds: Long): String {
        val h = seconds / HOUR
        return "${grouped(h)} ${if (h == 1L) "hour" else "hours"}"
    }

    /** Days rounded half up; null under one day. */
    fun days(seconds: Long): String? {
        if (seconds < DAY) return null
        val d = (seconds + DAY / 2) / DAY
        return "That's ${grouped(d)} ${if (d == 1L) "day" else "days"} of watching"
    }

    /** Hours rounded half up, at least 1: `70 h`. */
    fun shortHours(seconds: Long): String = "${maxOf(1L, (seconds + HOUR / 2) / HOUR)} h"

    /** Hero and optional `plus N movies` secondary. */
    fun count(
        episodes: Int,
        movies: Int,
    ): Pair<String, String?> =
        when {
            episodes > 0 && movies > 0 -> plural(episodes, "episode", "episodes") to "plus ${plural(movies, "movie", "movies")}"
            episodes > 0 -> plural(episodes, "episode", "episodes") to null
            else -> plural(movies, "movie", "movies") to null
        }

    fun episodes(n: Int): String = grouped(n)

    fun plays(n: Int): String = if (n == 1) "Watched once" else "Watched ${grouped(n)} times"

    fun dayCount(n: Int): String = plural(n, "day", "days")

    /** `2026-03-20` to `Mar 20`; null when absent or malformed. */
    fun monthDay(iso: String?): String? =
        try {
            iso?.let { LocalDate.parse(it).format(monthDayFormat) }
        } catch (_: DateTimeParseException) {
            null
        }

    fun hourOfDay(hour: Int?): String? {
        if (hour == null || hour !in 0..23) return null
        val h12 = if (hour % 12 == 0) 12 else hour % 12
        return "$h12 ${if (hour < 12) "am" else "pm"}"
    }

    /** Lead-in to label; null for an unknown type. */
    fun viewerType(type: String?): Pair<String, String>? =
        when (type) {
            "early_bird" -> "You're an" to "Early bird"
            "daytime" -> "You're a" to "Daytime viewer"
            "prime_time" -> "You're a" to "Prime-time viewer"
            "night_owl" -> "You're a" to "Night owl"
            else -> null
        }
}
