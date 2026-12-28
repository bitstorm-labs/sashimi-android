package dev.bitstorm.sashimi.ui.wrapped

import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.wrapped.BiggestDay
import dev.bitstorm.sashimi.core.wrapped.ViewerType
import dev.bitstorm.sashimi.core.wrapped.Wrapped
import dev.bitstorm.sashimi.core.wrapped.wrappedDate
import dev.bitstorm.sashimi.ui.requests.monthAndDay
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.uiPlural
import dev.bitstorm.sashimi.ui.util.uiText
import java.text.NumberFormat
import java.util.Locale

/** The summary card's headline title: the show of the year, else the movie of the year. */
data class SummaryFavourite(
    val label: UiText,
    val itemId: String?,
    val name: String,
)

/**
 * Wrapped's copy. Sentence case. Short units (`h`, `am`, `pm`) are joined to their number with a
 * no-break space so a wrap never leaves the unit alone on a line.
 */
object WrappedFormat {
    private const val HOUR = 3_600L
    private const val DAY = 86_400L

    private fun grouped(n: Number): String = NumberFormat.getIntegerInstance(Locale.getDefault()).format(n)

    private fun counted(
        id: Int,
        n: Long,
    ): UiText = uiPlural(id, n.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), grouped(n))

    /** Whole hours, floored: `789 hours`. */
    fun hours(seconds: Long): UiText = counted(R.plurals.wrapped_hours, seconds / HOUR)

    /** Days rounded half up; null under one day. */
    fun days(seconds: Long): UiText? {
        if (seconds < DAY) return null
        return counted(R.plurals.wrapped_days_of_watching, (seconds + DAY / 2) / DAY)
    }

    /** Hours rounded half up, at least 1: `70 h`. */
    fun shortHours(seconds: Long): UiText = uiText(R.string.wrapped_short_hours, grouped(maxOf(1L, (seconds + HOUR / 2) / HOUR)))

    /** Hero and optional `plus N movies` secondary. */
    fun count(
        episodes: Int,
        movies: Int,
    ): Pair<UiText, UiText?> {
        val episodeWords = counted(R.plurals.wrapped_episodes, episodes.toLong())
        return when {
            episodes > 0 && movies > 0 -> episodeWords to counted(R.plurals.wrapped_plus_movies, movies.toLong())
            episodes > 0 -> episodeWords to null
            else -> counted(R.plurals.wrapped_movies, movies.toLong()) to null
        }
    }

    fun episodes(n: Int): UiText = UiText.Raw(grouped(n))

    fun plays(n: Int): UiText = if (n == 1) uiText(R.string.wrapped_watched_once) else counted(R.plurals.wrapped_watched_times, n.toLong())

    fun dayCount(n: Int): UiText = counted(R.plurals.wrapped_day_count, n.toLong())

    /** `2026-03-20` to `Mar 20`; null when absent or malformed. */
    fun monthDay(iso: String?): String? = wrappedDate(iso)?.let(::monthAndDay)

    fun hourOfDay(hour: Int?): UiText? {
        if (hour == null || hour !in 0..23) return null
        val h12 = if (hour % 12 == 0) 12 else hour % 12
        // Both clocks are offered: each language takes the one it uses.
        return uiText(if (hour < 12) R.string.wrapped_hour_am else R.string.wrapped_hour_pm, h12, hour)
    }

    /** Lead-in to label; null for an unknown type. */
    fun viewerType(type: String?): Pair<UiText, UiText>? {
        val (lead, label) =
            when (ViewerType.of(type)) {
                ViewerType.EARLY_BIRD -> R.string.wrapped_early_bird_lead to R.string.wrapped_early_bird
                ViewerType.DAYTIME -> R.string.wrapped_daytime_lead to R.string.wrapped_daytime
                ViewerType.PRIME_TIME -> R.string.wrapped_prime_time_lead to R.string.wrapped_prime_time
                ViewerType.NIGHT_OWL -> R.string.wrapped_night_owl_lead to R.string.wrapped_night_owl
                null -> return null
            }
        return uiText(lead) to uiText(label)
    }

    /** `Since Jan 26`; null when [iso] is absent or malformed. */
    fun since(iso: String?): UiText? = monthDay(iso)?.let { uiText(R.string.wrapped_since, it) }

    /** `70 h · 214 episodes`; the episode part is dropped at zero. */
    fun showLine(
        seconds: Long,
        episodes: Int,
    ): UiText =
        if (episodes > 0) {
            uiText(R.string.wrapped_two_facts, shortHours(seconds), counted(R.plurals.wrapped_episodes, episodes.toLong()))
        } else {
            shortHours(seconds)
        }

    fun topShows(n: Int): UiText = uiPlural(R.plurals.wrapped_top_shows, n)

    /** The hour stays on the line with "around" so the time never wraps alone. */
    fun peakHour(hour: Int?): UiText? = hourOfDay(hour)?.let { uiText(R.string.wrapped_peak_hour, it) }

    /** `Mar 20 · 9 h`; null when absent or the date is malformed. */
    fun biggestDay(day: BiggestDay?): UiText? =
        day?.let { d -> monthDay(d.date)?.let { uiText(R.string.wrapped_two_facts, it, shortHours(d.seconds)) } }

    fun summaryFavourite(w: Wrapped): SummaryFavourite? =
        w.showOfYear?.let { SummaryFavourite(uiText(R.string.wrapped_show_of_year), it.id, it.name) }
            ?: w.movieOfYear?.let { SummaryFavourite(uiText(R.string.wrapped_movie_of_year), it.id, it.name) }

    /** The summary grid, label to value, leaving out empty pieces. */
    fun summaryStats(w: Wrapped): List<Pair<UiText, UiText>> =
        buildList {
            add(uiText(R.string.wrapped_stat_watched) to hours(w.totalSeconds))
            if (w.episodes > 0) add(uiText(R.string.wrapped_stat_episodes) to episodes(w.episodes))
            if (w.movies > 0) add(uiText(R.string.wrapped_stat_movies) to UiText.Raw(grouped(w.movies)))
            w.topGenre?.takeIf { it.isNotBlank() }?.let { add(uiText(R.string.wrapped_stat_top_genre) to UiText.Raw(it)) }
            viewerType(w.viewerType)?.let { add(uiText(R.string.wrapped_stat_viewer) to it.second) }
            if (w.longestStreakDays >= 2) add(uiText(R.string.wrapped_longest_streak) to dayCount(w.longestStreakDays))
        }
}
