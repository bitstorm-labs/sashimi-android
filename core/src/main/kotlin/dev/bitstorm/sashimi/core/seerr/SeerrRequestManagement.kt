package dev.bitstorm.sashimi.core.seerr

import kotlinx.serialization.Serializable

// The Requests page's shapes, ported from sashimi-apple
// Shared/Models/SeerrRequestManagement.swift (#845), checked against
// seerr-team/seerr 3.5.1 server/lib/permissions.ts and routes.

/** Seerr's permission bits. Only the ones the app reads are named. */
@JvmInline
value class SeerrPermissions(
    val raw: Int,
) {
    /** Seerr's `hasPermission(..., { type: 'or' })`: an administrator has every permission. */
    fun allowsAny(bits: Int): Boolean = raw and ADMIN != 0 || raw and bits != 0

    /** `GET /request` without `requestedBy` lists everyone's only for MANAGE_REQUESTS or REQUEST_VIEW. */
    val canViewAllRequests: Boolean get() = allowsAny(MANAGE_REQUESTS or REQUEST_VIEW)

    /** Approve, decline and delete any request, not just one's own pending one. */
    val canManageRequests: Boolean get() = allowsAny(MANAGE_REQUESTS)

    companion object {
        const val ADMIN = 2
        const val MANAGE_REQUESTS = 16
        const val REQUEST_VIEW = 16_384
        val NONE = SeerrPermissions(0)
    }
}

/**
 * The filter on `GET /request` (`filter=`), as the server reads it. Seerr has
 * no filter for declined requests (they only appear under All), so the list
 * offers Failed instead, as Apple and Seerr web do.
 */
enum class SeerrRequestFilter(
    val wire: String,
) {
    ALL("all"),
    PENDING("pending"),
    APPROVED("approved"),
    PROCESSING("processing"),
    AVAILABLE("available"),
    FAILED("failed"),
}

/** Whose requests the list shows. Everyone first: the default for those who may see them (#855). */
enum class SeerrRequestScope {
    EVERYONE,
    MINE,
}

/** `GET /request/count`: every request on the server, whoever asked. */
@Serializable
data class SeerrRequestCount(
    val total: Int? = null,
    val movie: Int? = null,
    val tv: Int? = null,
    val pending: Int? = null,
    val approved: Int? = null,
    val declined: Int? = null,
    val processing: Int? = null,
    val available: Int? = null,
    val completed: Int? = null,
)

/** One half of `GET /user/{id}/quota`. A `limit` of 0 (or none) is unlimited; TV quotas count seasons. */
@Serializable
data class SeerrQuotaStatus(
    val days: Int? = null,
    val limit: Int? = null,
    val used: Int? = null,
    val remaining: Int? = null,
    val restricted: Boolean? = null,
)

@Serializable
data class SeerrQuota(
    val movie: SeerrQuotaStatus? = null,
    val tv: SeerrQuotaStatus? = null,
) {
    /** The line under the Request button; null without a limit. */
    fun line(kind: SeerrMediaKind): SeerrQuotaLine? {
        val status = (if (kind == SeerrMediaKind.MOVIE) movie else tv) ?: return null
        val limit = status.limit?.takeIf { it > 0 } ?: return null
        val left = maxOf(0, status.remaining ?: (limit - (status.used ?: 0)))
        return SeerrQuotaLine(
            kind = kind,
            left = if (status.restricted == true) 0 else left,
            limit = limit,
            resetDays = status.days?.takeIf { it > 0 },
        )
    }
}

/** "2 of 5 movie requests left · resets over 7 days". [left] is 0 when all are used. */
data class SeerrQuotaLine(
    val kind: SeerrMediaKind,
    val left: Int,
    val limit: Int,
    val resetDays: Int?,
)

/** The Discover page's rows, in Seerr web's order. */
enum class SeerrDiscoverSlider(
    /** The `/api/v1/` path; null for Recent Requests, which is `GET /request`. */
    val path: String?,
) {
    RECENT_REQUESTS(null),
    TRENDING("discover/trending"),
    POPULAR_MOVIES("discover/movies"),
    UPCOMING_MOVIES("discover/movies/upcoming"),
    POPULAR_SERIES("discover/tv"),
    UPCOMING_SERIES("discover/tv/upcoming"),

    /** The Plex Watchlist; empty (and hidden) for local accounts without one. */
    WATCHLIST("discover/watchlist"),
}
