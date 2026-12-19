package dev.bitstorm.sashimi.core.wrapped

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The Sashimi Lists plugin's `GET /SashimiLists/Wrapped` body. Every field is defaulted so a stats-less body decodes. */
@Serializable
data class Wrapped(
    val year: Int,
    val window: WrappedWindow = WrappedWindow(),
    val preview: Boolean = false,
    val eligible: Boolean = false,
    val since: String? = null,
    val totalSeconds: Long = 0,
    val episodes: Int = 0,
    val movies: Int = 0,
    val showOfYear: ShowOfYear? = null,
    val topShows: List<TopShow> = emptyList(),
    val movieOfYear: MovieOfYear? = null,
    val topGenre: String? = null,
    val viewerType: String? = null,
    val peakHour: Int? = null,
    val biggestDay: BiggestDay? = null,
    val longestStreakDays: Int = 0,
    /** Earlier years with an eligible Wrapped, newest first (plugin 0.5.0+; older servers omit it). */
    val pastYears: List<Int> = emptyList(),
)

@Serializable
data class WrappedWindow(
    val opens: String = "",
    val closes: String = "",
    val open: Boolean = false,
)

/** `id` is null for a title the server could not match to a library item. */
@Serializable
data class ShowOfYear(
    val id: String? = null,
    val name: String = "",
    val seconds: Long = 0,
    val episodes: Int = 0,
)

@Serializable
data class TopShow(
    val id: String? = null,
    val name: String = "",
    val seconds: Long = 0,
)

@Serializable
data class MovieOfYear(
    val id: String? = null,
    val name: String = "",
    val plays: Int = 0,
)

@Serializable
data class BiggestDay(
    val date: String = "",
    val seconds: Long = 0,
)

/** Entry rule for the Home row and the Settings row. The server already opens the window for admins. */
val Wrapped?.showsEntry: Boolean
    get() = this != null && window.open && eligible

/** The Home Wrapped row's cards: this year first, then [Wrapped.pastYears] (each once). */
val Wrapped.rowYears: List<Int>
    get() = (listOf(year) + pastYears).distinct()

@OptIn(ExperimentalSerializationApi::class)
val WrappedJson: Json =
    Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        // A null where a default exists (a title with no name, say) takes the default
        // instead of failing the whole body.
        coerceInputValues = true
    }

/**
 * Decodes a Wrapped body. A show, movie or biggest day the server sent without its name or
 * date is dropped on its own: one bad entry must not take the whole year (Home row and
 * Settings entry) with it.
 */
fun decodeWrapped(body: String): Wrapped =
    WrappedJson.decodeFromString<Wrapped>(body).let { w ->
        w.copy(
            showOfYear = w.showOfYear?.takeIf { it.name.isNotBlank() },
            topShows = w.topShows.filter { it.name.isNotBlank() },
            movieOfYear = w.movieOfYear?.takeIf { it.name.isNotBlank() },
            biggestDay = w.biggestDay?.takeIf { it.date.isNotBlank() },
        )
    }
