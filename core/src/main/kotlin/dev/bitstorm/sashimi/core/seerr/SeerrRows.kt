package dev.bitstorm.sashimi.core.seerr

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.time.Instant
import java.time.ZoneId

/** What a request page is opened for. */
data class SeerrTarget(
    val kind: SeerrMediaKind,
    val tmdbId: Int,
    val title: String,
    val posterPath: String? = null,
    /** From "Request Missing Seasons" on a show's own menu: a season they have in 4K isn't missing to them. */
    val isForMissingSeasons: Boolean = false,
) {
    val id: String get() = "${kind.wire}-$tmdbId"

    companion object {
        fun of(result: SeerrSearchResult) = SeerrTarget(result.kind, result.tmdbId, result.title, result.posterPath)
    }
}

/** A Seerr title on a poster: the result and its pill. */
data class SeerrSearchItem(
    val result: SeerrSearchResult,
    val badge: SeerrBadge,
) {
    val id: String get() = result.id
    val target: SeerrTarget get() = SeerrTarget.of(result)

    /** The poster's pill on Discover, in Seerr web's words: nothing for a title nobody has asked for. */
    val discoverTag: SeerrStatusLabel?
        get() =
            when (result.mediaInfo?.mediaStatus) {
                SeerrMediaStatus.AVAILABLE -> SeerrStatusLabel(SeerrStatusWord.AVAILABLE, SeerrBadge.AVAILABLE)
                SeerrMediaStatus.PARTIALLY_AVAILABLE -> SeerrStatusLabel(SeerrStatusWord.PARTIALLY_AVAILABLE, SeerrBadge.COMING)
                SeerrMediaStatus.PROCESSING -> SeerrStatusLabel(SeerrStatusWord.PROCESSING, SeerrBadge.COMING)
                SeerrMediaStatus.PENDING -> SeerrStatusLabel(SeerrStatusWord.REQUESTED, SeerrBadge.PENDING)
                else -> if (badge == SeerrBadge.DECLINED) SeerrStatusLabel(SeerrStatusWord.DECLINED, SeerrBadge.DECLINED) else null
            }
}

/**
 * Titles, posters and media state for TMDB ids, from Seerr's details route.
 * Seerr's request list and the Plex watchlist carry only the id, so the
 * screens fill in what's missing here, once per title.
 */
class SeerrTitleCache {
    data class Entry(
        val title: String,
        val posterPath: String?,
        val mediaInfo: SeerrMediaInfo?,
    )

    private val entries = java.util.concurrent.ConcurrentHashMap<String, Entry>()

    fun entry(target: SeerrTarget): Entry? = entries[target.id]

    suspend fun fill(
        requests: List<SeerrRequest>,
        client: SeerrClient,
    ) = fillTargets(requests.mapNotNull(::target), client)

    /** Fetches every target not already known, in parallel. A title that fails to load is left out. */
    suspend fun fillTargets(
        targets: List<SeerrTarget>,
        client: SeerrClient,
    ) {
        val missing = targets.map { SeerrTarget(it.kind, it.tmdbId, "") }.distinct().filter { entries[it.id] == null }
        if (missing.isEmpty()) return
        coroutineScope {
            missing
                .map { target ->
                    async {
                        try {
                            val details = client.details(target.kind, target.tmdbId)
                            target.id to Entry(details.title, details.posterPath, details.mediaInfo)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null
                        }
                    }
                }.awaitAll()
                .filterNotNull()
                .forEach { (id, entry) -> entries[id] = entry }
        }
    }

    companion object {
        /** The request's title as a target (title still empty). */
        fun target(request: SeerrRequest): SeerrTarget? {
            val tmdbId = request.media?.tmdbId ?: return null
            val kind = request.kind ?: request.media.kind ?: return null
            return SeerrTarget(kind, tmdbId, "")
        }
    }
}

sealed interface SeerrSeasonSpan {
    data class One(
        val season: Int,
    ) : SeerrSeasonSpan

    data class Range(
        val first: Int,
        val last: Int,
    ) : SeerrSeasonSpan

    /** Seasons with gaps: only how many. */
    data class Count(
        val count: Int,
    ) : SeerrSeasonSpan
}

/** One request, with the title Seerr's request list leaves out. [title] is empty when it couldn't be read. */
data class SeerrRequestRow(
    val id: Int,
    val request: SeerrRequest,
    val kind: SeerrMediaKind,
    val tmdbId: Int,
    val title: String,
    val posterPath: String?,
    val state: SeerrRequestState,
    val subtitle: SeerrRequestSubtitle,
) {
    val target: SeerrTarget get() = SeerrTarget(kind, tmdbId, title, posterPath)

    /** Who asked: their Seerr display name. Null when Seerr gave none. */
    val requesterName: String? get() = request.requestedBy?.name

    /** The seasons a show request asks for, "S1", "S1–3"; null for a movie. */
    val seasonSpan: SeerrSeasonSpan?
        get() {
            if (kind != SeerrMediaKind.TV) return null
            val seasons =
                request.seasons
                    .orEmpty()
                    .map { it.seasonNumber }
                    .sorted()
            if (seasons.isEmpty()) return null
            val first = seasons.first()
            val last = seasons.last()
            return when {
                seasons.size == 1 -> SeerrSeasonSpan.One(first)
                last - first + 1 == seasons.size -> SeerrSeasonSpan.Range(first, last)
                else -> SeerrSeasonSpan.Count(seasons.size)
            }
        }

    /** The request's own state, as Seerr's request list words it. */
    val requestStatus: SeerrStatusLabel
        get() =
            when (request.requestStatus) {
                SeerrRequestStatus.PENDING -> SeerrStatusLabel(SeerrStatusWord.PENDING, SeerrBadge.PENDING)
                SeerrRequestStatus.APPROVED -> SeerrStatusLabel(SeerrStatusWord.APPROVED, SeerrBadge.COMING)
                SeerrRequestStatus.DECLINED -> SeerrStatusLabel(SeerrStatusWord.DECLINED, SeerrBadge.DECLINED)
                SeerrRequestStatus.FAILED -> SeerrStatusLabel(SeerrStatusWord.FAILED, SeerrBadge.DECLINED)
                SeerrRequestStatus.COMPLETED -> SeerrStatusLabel(SeerrStatusWord.COMPLETED, SeerrBadge.AVAILABLE)
                null -> SeerrStatusLabel(SeerrStatusWord.UNKNOWN, SeerrBadge.REQUEST)
            }

    /** Where the title itself stands; null when that adds nothing. */
    val mediaStatus: SeerrStatusLabel?
        get() =
            when (request.media?.mediaStatus) {
                SeerrMediaStatus.AVAILABLE -> SeerrStatusLabel(SeerrStatusWord.AVAILABLE, SeerrBadge.AVAILABLE)
                SeerrMediaStatus.PARTIALLY_AVAILABLE -> SeerrStatusLabel(SeerrStatusWord.PARTIALLY_AVAILABLE, SeerrBadge.COMING)
                SeerrMediaStatus.PROCESSING -> SeerrStatusLabel(SeerrStatusWord.PROCESSING, SeerrBadge.COMING)
                SeerrMediaStatus.DELETED -> SeerrStatusLabel(SeerrStatusWord.DELETED, SeerrBadge.DECLINED)
                SeerrMediaStatus.BLOCKLISTED -> SeerrStatusLabel(SeerrStatusWord.BLOCKLISTED, SeerrBadge.DECLINED)
                else -> null
            }

    /** Download progress (0..1) when Radarr/Sonarr report one. */
    val progress: Double? get() = SeerrRequestState.progress(request.media)

    /** "Requested Tue" / "Requested Nov 2". */
    fun requested(
        now: Instant = Instant.now(),
        zone: ZoneId = ZoneId.systemDefault(),
    ) = SeerrRequestSubtitle.Dated(
        SeerrRequestEvent.REQUESTED,
        SeerrDates.parse(request.createdAt)?.let { SeerrRequestState.day(it, now, zone) },
    )

    /** The same row with the request moved to [status] (an approve or decline, before the reload lands). */
    fun withStatus(status: SeerrRequestStatus): SeerrRequestRow {
        val updated = request.copy(status = status.raw)
        return copy(request = updated, state = SeerrRequestState.of(updated), subtitle = SeerrRequestState.subtitle(updated))
    }

    companion object {
        /** Null when the request names no title (Seerr can return one whose media row is gone). */
        fun of(
            request: SeerrRequest,
            titles: SeerrTitleCache,
            now: Instant = Instant.now(),
        ): SeerrRequestRow? {
            val target = SeerrTitleCache.target(request) ?: return null
            val known = titles.entry(target)
            return SeerrRequestRow(
                id = request.id,
                request = request,
                kind = target.kind,
                tmdbId = target.tmdbId,
                title = known?.title.orEmpty(),
                posterPath = known?.posterPath,
                state = SeerrRequestState.of(request),
                subtitle = SeerrRequestState.subtitle(request, now),
            )
        }
    }
}

/** What the person may do to one request in the list. */
enum class SeerrRequestAction {
    APPROVE,
    DECLINE,

    /** The requester's own pending request. */
    CANCEL,

    /** MANAGE_REQUESTS: any request, whoever made it. */
    DELETE,
    ;

    val isDestructive: Boolean get() = this != APPROVE
}
