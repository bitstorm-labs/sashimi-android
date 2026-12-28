package dev.bitstorm.sashimi.core.lists

import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.shuffle.TvShuffle
import dev.bitstorm.sashimi.core.shuffle.TvShuffleSource
import dev.bitstorm.sashimi.core.time.Ticks
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import java.util.concurrent.ConcurrentHashMap

/**
 * One poster of a [ListCover.Stack], in units of the front poster: [offsetX]
 * is a fraction of its width, [offsetY] of its height. [depth] 0 is the front.
 */
data class StackLayer(
    val depth: Int,
    val offsetX: Float,
    val offsetY: Float,
    val scale: Float,
    val rotation: Float,
    val alpha: Float,
)

/**
 * The poster-stack cover (watchlist v2 §6, list-covers mockup option A): the
 * first poster full size and sharp, the next two fanned behind it, smaller,
 * further right and turned about 3° and 7°, the back one slightly faded.
 * Focus fans the stack out a little. Pure, so Apple, Android and Roku draw
 * the same stack.
 */
object PosterStack {
    const val MAX = 3

    /** The cover's width in front-poster widths; every layer, fanned or not, fits in it. */
    const val WIDTH_IN_POSTERS = 1.7f

    private val rest =
        listOf(
            StackLayer(depth = 0, offsetX = 0f, offsetY = 0f, scale = 1f, rotation = 0f, alpha = 1f),
            StackLayer(depth = 1, offsetX = 0.27f, offsetY = 0.03f, scale = 0.92f, rotation = 3f, alpha = 1f),
            StackLayer(depth = 2, offsetX = 0.5f, offsetY = 0.06f, scale = 0.88f, rotation = 7f, alpha = 0.85f),
        )

    private const val FAN_SPREAD = 1.3f
    private const val FAN_TURN = 2f

    /** Back to front, so drawing them in order puts the first poster on top. An empty list draws one placeholder. */
    fun layers(
        count: Int,
        fanned: Boolean,
    ): List<StackLayer> =
        rest
            .take(count.coerceIn(1, MAX))
            .map { layer ->
                if (!fanned || layer.depth == 0) {
                    layer
                } else {
                    layer.copy(offsetX = layer.offsetX * FAN_SPREAD, rotation = layer.rotation + FAN_TURN)
                }
            }.reversed()
}

/** One piece of the line under a title; the app words the ones that aren't the server's own text. */
sealed interface SpotlightFact {
    /** A year, a rating, genres, an episode's name: shown as it is. */
    data class Text(
        val value: String,
    ) : SpotlightFact

    /** A numbered episode: the screen writes the code in its language. */
    data class Episode(
        val season: Int,
        val number: Int,
        val name: String,
    ) : SpotlightFact

    data class Seasons(
        val count: Int,
    ) : SpotlightFact

    data class Runtime(
        val minutes: Long,
    ) : SpotlightFact

    /** The provider's score out of ten. */
    data class Score(
        val value: Double,
    ) : SpotlightFact

    data object Show : SpotlightFact

    data object Movie : SpotlightFact
}

/** What the Spotlight says about the selected title. */
data class SpotlightInfo(
    val title: String,
    /** "1983", "3h 13m", "PG", "Drama, History": only what the server has. */
    val facts: List<SpotlightFact>,
    val overview: String?,
)

/** The Spotlight for a Watchlist title the server doesn't have ([ListSpotlight.missing]). */
data class MissingSpotlight(
    val info: SpotlightInfo,
    /** The provider's backdrop; null: [poster] stands in. */
    val backdrop: String?,
    val poster: String?,
) {
    /** A poster standing in for a backdrop is drawn dimmed. */
    val dimmed: Boolean get() = backdrop == null
}

/**
 * The Spotlight list page (watchlist v2 §6, list-layouts mockup option A):
 * the selected title fills the top with its backdrop, details and actions;
 * the list's posters run below it.
 */
object ListSpotlight {
    private const val GENRES = 2

    fun info(item: BaseItemDto): SpotlightInfo {
        val facts =
            buildList {
                if (item.type == ItemType.EPISODE) {
                    val s = item.parentIndexNumber
                    val e = item.indexNumber
                    add(if (s != null && e != null) SpotlightFact.Episode(s, e, item.name) else SpotlightFact.Text(item.name))
                } else {
                    item.displayYear?.let { add(SpotlightFact.Text(it.toString())) }
                }
                if (item.type == ItemType.SERIES) {
                    item.childCount?.takeIf { it > 0 }?.let { add(SpotlightFact.Seasons(it)) }
                } else {
                    item.runTimeTicks?.takeIf { it > 0 }?.let { add(runtime(it)) }
                }
                item.officialRating?.takeIf { it.isNotBlank() }?.let { add(SpotlightFact.Text(it)) }
                item.genres
                    ?.filter { it.isNotBlank() }
                    ?.take(GENRES)
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { add(SpotlightFact.Text(it.joinToString(", "))) }
            }.filterNot { it is SpotlightFact.Text && it.value.isBlank() }
        val title = if (item.type == ItemType.EPISODE) item.seriesName ?: item.name else item.name
        return SpotlightInfo(title, facts, item.overview?.takeIf { it.isNotBlank() })
    }

    /** A Watchlist title the server doesn't have: what its entry knows. */
    fun info(entry: WatchlistEntry): SpotlightInfo =
        SpotlightInfo(
            title = entry.title,
            facts = listOfNotNull(entry.year?.let { SpotlightFact.Text(it.toString()) }, kind(entry.isSeries)),
            overview = null,
        )

    /**
     * A Watchlist title the server doesn't have, once `/Watchlist/Details`
     * answers (watchlist v2 §3): the provider's backdrop, line and overview.
     * No backdrop (or no answer yet): its poster stands in, dimmed.
     */
    fun missing(
        entry: WatchlistEntry,
        details: WatchlistTitleDetails?,
    ): MissingSpotlight {
        val poster = entry.posterUrl?.takeIf { it.isNotBlank() } ?: details?.posterUrl?.takeIf { it.isNotBlank() }
        val backdrop = details?.backdropUrl?.takeIf { it.isNotBlank() }
        val info = details?.let { info(entry, it) } ?: info(entry)
        return MissingSpotlight(info, backdrop, poster)
    }

    private fun info(
        entry: WatchlistEntry,
        details: WatchlistTitleDetails,
    ): SpotlightInfo {
        val facts =
            buildList {
                (details.year ?: entry.year)?.let { add(SpotlightFact.Text(it.toString())) }
                if (entry.isSeries) {
                    details.seasonCount?.takeIf { it > 0 }?.let { add(SpotlightFact.Seasons(it)) }
                } else {
                    details.runtimeMinutes?.takeIf { it > 0 }?.let { add(SpotlightFact.Runtime(it.toLong())) }
                }
                details.officialRating?.takeIf { it.isNotBlank() }?.let { add(SpotlightFact.Text(it)) }
                details.genres
                    ?.filter { it.isNotBlank() }
                    ?.take(GENRES)
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { add(SpotlightFact.Text(it.joinToString(", "))) }
            }
        return SpotlightInfo(entry.title, facts, details.overview?.takeIf { it.isNotBlank() })
    }

    fun runtime(ticks: Long): SpotlightFact = SpotlightFact.Runtime(ticks / Ticks.PER_MINUTE)

    fun kind(isSeries: Boolean): SpotlightFact = if (isSeries) SpotlightFact.Show else SpotlightFact.Movie

    /**
     * The title in the spotlight: [current] while it's still on the list. When it was
     * taken off, the one that took its place in [before], the list as it was: the next
     * title, or the previous one at the end. Else the first.
     */
    fun selected(
        keys: List<String>,
        current: String?,
        before: List<String> = emptyList(),
    ): String? {
        if (current in keys) return current
        val place = before.indexOf(current)
        val neighbours = if (place < 0) emptyList() else before.drop(place + 1) + before.take(place).reversed()
        return neighbours.firstOrNull { it in keys } ?: keys.firstOrNull()
    }

    /** What Play starts: a movie or episode itself, a show at its next episode. Null: nothing to play. */
    suspend fun playTarget(
        item: BaseItemDto,
        source: TvShuffleSource,
    ): String? =
        when (item.type) {
            ItemType.SERIES -> TvShuffle.nextEpisode(item.id, source)?.id
            else -> item.id
        }
}

/**
 * The full item behind each spotlighted title (a list's own entries carry no
 * overview, and a series card is built from its first episode). Fetched once
 * per title; a failure isn't kept, so the next look tries again.
 */
class SpotlightDetails(
    private val fetch: suspend (String) -> BaseItemDto?,
) {
    private val cache = ConcurrentHashMap<String, BaseItemDto>()

    fun cached(id: String): BaseItemDto? = cache[id]

    suspend fun load(id: String): BaseItemDto? {
        cache[id]?.let { return it }
        val item = runCatchingCancellable { fetch(id) }.getOrNull() ?: return null
        cache[id] = item
        return item
    }
}

/**
 * `/Watchlist/Details` for each Watchlist title the server doesn't have, by
 * entry id, asked once: an answer, or a 404 (no provider knows it, or the
 * plugin is older than 0.3.0), is kept so moving focus never asks again; a
 * failure isn't, so the next look tries again.
 */
class MissingTitleDetails(
    private val fetch: suspend (WatchlistTitleRef) -> WatchlistTitleDetails?,
) {
    private class Known(
        val details: WatchlistTitleDetails?,
    )

    private val cache = ConcurrentHashMap<String, Known>()

    fun isKnown(entryId: String): Boolean = cache.containsKey(entryId)

    fun cached(entryId: String): WatchlistTitleDetails? = cache[entryId]?.details

    suspend fun load(entry: WatchlistEntry): WatchlistTitleDetails? {
        cache[entry.id]?.let { return it.details }
        val result = runCatchingCancellable { fetch(WatchlistTitleRef.of(entry)) }
        val details = result.getOrElse { return null }
        cache[entry.id] = Known(details)
        return details
    }
}
