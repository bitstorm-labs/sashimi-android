package dev.bitstorm.sashimi.core.wrapped

import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

/** The summary card's headline title: the show of the year, else the movie of the year. */
data class SummaryFavourite(
    val label: String,
    val itemId: String?,
    val name: String,
)

/**
 * Fixed Wrapped copy. Pure strings, US grouping, sentence case. Short units (`h`, `am`, `pm`) are
 * joined to their number with [NBSP] so a wrap never leaves the unit alone on a line.
 */
object WrappedFormat {
    /** No-break space. */
    const val NBSP = '\u00A0'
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

    /** Hours rounded half up, at least 1: `70 h` (no-break space). */
    fun shortHours(seconds: Long): String = "${maxOf(1L, (seconds + HOUR / 2) / HOUR)}${NBSP}h"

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
        return "$h12$NBSP${if (hour < 12) "am" else "pm"}"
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

    /** `Since Jan 26`; null when [iso] is absent or malformed. */
    fun since(iso: String?): String? = monthDay(iso)?.let { "Since $it" }

    /** `70 h · 214 episodes`; the episode part is dropped at zero. */
    fun showLine(
        seconds: Long,
        episodes: Int,
    ): String = if (episodes > 0) "${shortHours(seconds)} · ${plural(episodes, "episode", "episodes")}" else shortHours(seconds)

    fun topShows(n: Int): String = "Your top $n shows"

    /** The hour stays on the line with "around" so the time never wraps alone. */
    fun peakHour(hour: Int?): String? = hourOfDay(hour)?.let { "Most of your watching was around$NBSP$it" }

    /** `Mar 20 · 9 h`; null when absent or the date is malformed. */
    fun biggestDay(day: BiggestDay?): String? = day?.let { d -> monthDay(d.date)?.let { "$it · ${shortHours(d.seconds)}" } }

    fun summaryFavourite(w: Wrapped): SummaryFavourite? =
        w.showOfYear?.let { SummaryFavourite("Show of the year", it.id, it.name) }
            ?: w.movieOfYear?.let { SummaryFavourite("Movie of the year", it.id, it.name) }

    /** The summary grid, label to value, leaving out empty pieces. */
    fun summaryStats(w: Wrapped): List<Pair<String, String>> =
        buildList {
            add("Watched" to hours(w.totalSeconds))
            if (w.episodes > 0) add("Episodes" to episodes(w.episodes))
            if (w.movies > 0) add("Movies" to grouped(w.movies))
            w.topGenre?.takeIf { it.isNotBlank() }?.let { add("Top genre" to it) }
            viewerType(w.viewerType)?.let { add("Viewer" to it.second) }
            if (w.longestStreakDays >= 2) add("Longest streak" to dayCount(w.longestStreakDays))
        }
}
