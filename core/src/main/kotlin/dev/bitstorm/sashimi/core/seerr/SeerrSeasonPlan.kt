package dev.bitstorm.sashimi.core.seerr

import java.time.Instant

/**
 * The season picker. Every season not already on the server or asked for
 * starts ticked; seasons on the server are listed but can't be picked;
 * season 0 (specials) never appears. Port of sashimi-apple SeerrSeasonPlan.
 */
data class SeerrSeasonPlan(
    val seasons: List<Season>,
    val selected: Set<Int>,
    /** Off on the server: a show is requested whole, every missing season. */
    val partialRequestsEnabled: Boolean,
    /** Missing ones that start unticked because the server has them in 4K: their row says so. */
    val leftOutIn4k: Set<Int> = emptySet(),
) {
    enum class State {
        /** Aired, not on the server, nobody's asked: ticked by default. */
        REQUESTABLE,

        /** Pickable, but not ticked by default. */
        NOT_AIRED,

        /** Someone already asked (pending, on its way, or failed: that one is for an admin to retry). */
        REQUESTED,

        /** Some episodes are on the server. */
        PARTIALLY_AVAILABLE,
        ON_SERVER,
        ;

        val isPickable: Boolean get() = this == REQUESTABLE || this == NOT_AIRED
    }

    data class Season(
        val number: Int,
        val episodeCount: Int?,
        val state: State,
        /** The server has all of it in 4K. Seerr still takes a request for the other copy. */
        val isOnServerIn4k: Boolean = false,
    )

    /** One line of the sheet: a season, or a run of seasons on the server ("Seasons 1–9 · On server"). */
    data class Row(
        val id: String,
        val title: String,
        val detail: String,
        val seasons: List<Int>,
        val isPickable: Boolean,
    )

    /** Aired seasons nobody has asked for and the server doesn't have. */
    val missing: List<Int> get() = seasons.filter { it.state == State.REQUESTABLE }.map { it.number }

    val hasMissingSeasons: Boolean get() = missing.isNotEmpty()

    /** Whether there is a missing season that the server doesn't have in 4K either. */
    val lacksSeasons: Boolean get() = seasons.any { it.state == State.REQUESTABLE && !it.isOnServerIn4k }

    val allMissingSelected: Boolean get() = missing.isNotEmpty() && selected.containsAll(missing)

    /** What `POST /request` gets: sorted, never 0. */
    val requestSeasons: List<Int> get() = selected.filter { it > 0 }.sorted()

    val buttonTitle: String
        get() = requestSeasons.size.let { if (it == 1) "Request 1 season" else "Request $it seasons" }

    val rows: List<Row>
        get() {
            val rows = mutableListOf<Row>()
            val run = mutableListOf<Season>()

            fun flushRun() {
                val first = run.firstOrNull() ?: return
                val last = run.last()
                val title = if (run.size == 1) "Season ${first.number}" else "Seasons ${first.number}–${last.number}"
                rows += Row("server-${first.number}", title, "On server", run.map { it.number }, isPickable = false)
                run.clear()
            }
            for (season in seasons) {
                if (season.state == State.ON_SERVER) {
                    run += season
                    continue
                }
                flushRun()
                rows +=
                    Row(
                        id = "season-${season.number}",
                        title = "Season ${season.number}",
                        detail =
                            listOfNotNull(
                                detail(season).ifEmpty { null },
                                "In 4K".takeIf { season.number in leftOutIn4k },
                            ).joinToString(" · "),
                        seasons = listOf(season.number),
                        isPickable = partialRequestsEnabled && season.state.isPickable,
                    )
            }
            flushRun()
            return rows
        }

    fun toggle(number: Int): SeerrSeasonPlan {
        val season = seasons.firstOrNull { it.number == number } ?: return this
        if (!season.state.isPickable) return this
        if (!partialRequestsEnabled) return copy(selected = missing.toSet())
        return copy(selected = if (number in selected) selected - number else selected + number)
    }

    fun setAllMissing(on: Boolean): SeerrSeasonPlan = copy(selected = if (on) selected + missing else emptySet())

    /** Seasons the server has in 4K start unticked, and can still be picked. Where a show is requested whole they stay in. */
    fun withoutThoseIn4k(): SeerrSeasonPlan {
        if (!partialRequestsEnabled) return this
        val in4k = selected intersect seasons.filter { it.isOnServerIn4k }.map { it.number }.toSet()
        return copy(selected = selected - in4k, leftOutIn4k = in4k)
    }

    companion object {
        fun of(
            details: SeerrTitleDetails,
            now: Instant = Instant.now(),
            partialRequestsEnabled: Boolean = true,
        ): SeerrSeasonPlan {
            val statuses = HashMap<Int, Int?>()
            details.mediaInfo
                ?.seasons
                .orEmpty()
                .forEach { statuses.putIfAbsent(it.seasonNumber, it.status) }
            val in4k =
                details.mediaInfo
                    ?.seasons
                    .orEmpty()
                    .filter { SeerrMediaStatus.from(it.status4k) == SeerrMediaStatus.AVAILABLE }
                    .map { it.seasonNumber }
                    .toSet()
            // As Seerr itself decides: only a declined or completed request is over. A failed one still
            // holds its seasons, and Seerr takes no other for them. After a completed one the season's own
            // status counts, as it may have been deleted since. A 4K request is for the other copy.
            val over = setOf(SeerrRequestStatus.DECLINED, SeerrRequestStatus.COMPLETED)
            val active =
                details.mediaInfo
                    ?.requests
                    .orEmpty()
                    .filter { it.is4k != true && it.requestStatus !in over }
            val requested = active.flatMap { it.seasons.orEmpty() }.map { it.seasonNumber }.toSet()
            val seasons =
                details.seasons
                    .filter { it.seasonNumber > 0 }
                    .sortedBy { it.seasonNumber }
                    .map { season ->
                        val state =
                            when (SeerrMediaStatus.from(statuses[season.seasonNumber])) {
                                SeerrMediaStatus.AVAILABLE -> State.ON_SERVER
                                SeerrMediaStatus.PARTIALLY_AVAILABLE -> State.PARTIALLY_AVAILABLE
                                SeerrMediaStatus.PENDING, SeerrMediaStatus.PROCESSING -> State.REQUESTED
                                else -> {
                                    val aired = SeerrDates.parse(season.airDate)
                                    when {
                                        season.seasonNumber in requested -> State.REQUESTED
                                        aired != null && !aired.isAfter(now) -> State.REQUESTABLE
                                        else -> State.NOT_AIRED
                                    }
                                }
                            }
                        Season(season.seasonNumber, season.episodeCount, state, season.seasonNumber in in4k)
                    }
            val missing = seasons.filter { it.state == State.REQUESTABLE }.map { it.number }.toSet()
            return SeerrSeasonPlan(seasons, missing, partialRequestsEnabled)
        }

        private fun detail(season: Season): String =
            when (season.state) {
                State.REQUESTABLE -> season.episodeCount?.takeIf { it > 0 }?.let { if (it == 1) "1 episode" else "$it episodes" } ?: ""
                State.NOT_AIRED -> "Not aired"
                State.REQUESTED -> "Requested"
                State.PARTIALLY_AVAILABLE -> "Partly on server"
                State.ON_SERVER -> "On server"
            }
    }
}
