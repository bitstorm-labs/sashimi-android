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
    val name: String,
    val seconds: Long = 0,
    val episodes: Int = 0,
)

@Serializable
data class TopShow(
    val id: String? = null,
    val name: String,
    val seconds: Long = 0,
)

@Serializable
data class MovieOfYear(
    val id: String? = null,
    val name: String,
    val plays: Int = 0,
)

@Serializable
data class BiggestDay(
    val date: String,
    val seconds: Long = 0,
)

/** Entry rule for the Home banner and the Settings row. The server already opens the window for admins. */
val Wrapped?.showsEntry: Boolean
    get() = this != null && window.open && eligible

@OptIn(ExperimentalSerializationApi::class)
val WrappedJson: Json =
    Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }
