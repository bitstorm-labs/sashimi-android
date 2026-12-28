package dev.bitstorm.sashimi.core.seerr

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * The pill on a "Not in your library" poster, and the request page's state
 * before anyone presses anything. Port of sashimi-apple SeerrBadge.
 */
enum class SeerrBadge {
    /** Nobody has asked for it, or only some seasons are on the server. */
    REQUEST,

    /** Asked for, waiting for approval. */
    PENDING,

    /** Approved and on its way. */
    COMING,

    /** The person's own request was turned down. */
    DECLINED,

    /** On the server. Search never shows these; the library row does. */
    AVAILABLE,
    ;

    companion object {
        /** [userId] is the signed-in person: only their own declined request reads "Declined". */
        fun of(
            mediaInfo: SeerrMediaInfo?,
            userId: Int?,
        ): SeerrBadge =
            when (mediaInfo?.mediaStatus) {
                SeerrMediaStatus.AVAILABLE -> AVAILABLE
                SeerrMediaStatus.PROCESSING -> COMING
                SeerrMediaStatus.PENDING -> PENDING
                SeerrMediaStatus.PARTIALLY_AVAILABLE -> REQUEST
                else -> {
                    val mine = mediaInfo?.requests.orEmpty().filter { userId == null || it.requestedBy?.id == userId }
                    val latest = mine.maxByOrNull { it.createdAt ?: "" }
                    if (latest?.requestStatus == SeerrRequestStatus.DECLINED) DECLINED else REQUEST
                }
            }
    }
}

/** The words a status can take; the app puts them into the viewer's language. */
enum class SeerrStatusWord {
    REQUEST,
    PENDING,
    APPROVED,
    COMING,
    READY,
    DECLINED,
    FAILED,
    COMPLETED,
    UNKNOWN,
    AVAILABLE,
    PARTIALLY_AVAILABLE,
    PROCESSING,
    REQUESTED,
    DELETED,
    BLOCKLISTED,
    ON_SERVER,
}

/** A status word and the colour family it takes. */
data class SeerrStatusLabel(
    val word: SeerrStatusWord,
    val tone: SeerrBadge,
) {
    companion object {
        /** A badge as a pill, in its own words. */
        fun of(badge: SeerrBadge) =
            SeerrStatusLabel(
                when (badge) {
                    SeerrBadge.REQUEST -> SeerrStatusWord.REQUEST
                    SeerrBadge.PENDING -> SeerrStatusWord.PENDING
                    SeerrBadge.COMING -> SeerrStatusWord.COMING
                    SeerrBadge.DECLINED -> SeerrStatusWord.DECLINED
                    SeerrBadge.AVAILABLE -> SeerrStatusWord.ON_SERVER
                },
                badge,
            )
    }
}

/** The day something happened, as the viewer would name it. */
sealed interface SeerrDay {
    data object Today : SeerrDay

    data object Yesterday : SeerrDay

    /** Within the week: named by its weekday. */
    data class Weekday(
        val date: LocalDate,
    ) : SeerrDay

    /** Longer ago: month and day. */
    data class MonthDay(
        val date: LocalDate,
    ) : SeerrDay
}

enum class SeerrRequestEvent { REQUESTED, APPROVED, ARRIVED }

/** The line under a request's poster. */
sealed interface SeerrRequestSubtitle {
    /** "Requested today", "Approved Tue · 62% downloaded". [day] is null when Seerr gave no date. */
    data class Dated(
        val event: SeerrRequestEvent,
        val day: SeerrDay?,
        val downloadedPercent: Int? = null,
    ) : SeerrRequestSubtitle

    /** Approved, but it couldn't be sent for download. */
    data object SendFailed : SeerrRequestSubtitle
}

/** Where one request stands. Port of sashimi-apple SeerrRequestState. */
sealed interface SeerrRequestState {
    val word: SeerrStatusWord

    data object Pending : SeerrRequestState {
        override val word = SeerrStatusWord.PENDING
    }

    /** Approved and downloading; [progress] (0..1) when Radarr/Sonarr report a download. */
    data class Coming(
        val progress: Double?,
    ) : SeerrRequestState {
        override val word = SeerrStatusWord.COMING
    }

    /** On the server: opens the library title. */
    data object Ready : SeerrRequestState {
        override val word = SeerrStatusWord.READY
    }

    data object Declined : SeerrRequestState {
        override val word = SeerrStatusWord.DECLINED
    }

    /** Approved but sending it to Radarr/Sonarr failed. */
    data object Failed : SeerrRequestState {
        override val word = SeerrStatusWord.FAILED
    }

    companion object {
        fun of(request: SeerrRequest): SeerrRequestState =
            when (request.requestStatus) {
                SeerrRequestStatus.DECLINED -> Declined
                SeerrRequestStatus.PENDING -> Pending
                SeerrRequestStatus.FAILED -> if (isOnServer(request)) Ready else Failed
                else -> if (isOnServer(request)) Ready else Coming(progress(request.media))
            }

        /** A movie is ready when it's on the server; a show when every season it asked for is. */
        private fun isOnServer(request: SeerrRequest): Boolean {
            val media = request.media ?: return false
            if (media.mediaStatus == SeerrMediaStatus.AVAILABLE) return true
            if (request.kind != SeerrMediaKind.TV || media.mediaStatus != SeerrMediaStatus.PARTIALLY_AVAILABLE) return false
            val asked = request.seasons?.map { it.seasonNumber }.orEmpty()
            if (asked.isEmpty()) return false
            val onServer =
                media.seasons
                    .orEmpty()
                    .filter { it.status == SeerrMediaStatus.AVAILABLE.raw }
                    .map { it.seasonNumber }
                    .toSet()
            return asked.all { it in onServer }
        }

        fun progress(media: SeerrMediaInfo?): Double? {
            val downloads = media?.downloadStatus.orEmpty().filter { (it.size ?: 0.0) > 0 }
            if (downloads.isEmpty()) return null
            val size = downloads.sumOf { it.size ?: 0.0 }
            val left = downloads.sumOf { minOf(it.sizeLeft ?: 0.0, it.size ?: 0.0) }
            return ((size - left) / size).coerceIn(0.0, 1.0)
        }

        /** When the title landed on the server. */
        fun arrival(request: SeerrRequest): Instant? =
            SeerrDates.parse(request.media?.mediaAddedAt) ?: SeerrDates.parse(request.media?.updatedAt)

        /** "Requested today", "Approved Tue · 62% downloaded", "Arrived yesterday". */
        fun subtitle(
            request: SeerrRequest,
            now: Instant = Instant.now(),
            zone: ZoneId = ZoneId.systemDefault(),
        ): SeerrRequestSubtitle =
            when (val state = of(request)) {
                Pending, Declined -> dated(SeerrRequestEvent.REQUESTED, SeerrDates.parse(request.createdAt), now, zone)
                is Coming ->
                    dated(SeerrRequestEvent.APPROVED, SeerrDates.parse(request.updatedAt), now, zone)
                        .copy(downloadedPercent = state.progress?.let { Math.round(it * 100).toInt() })
                Ready -> dated(SeerrRequestEvent.ARRIVED, arrival(request), now, zone)
                Failed -> SeerrRequestSubtitle.SendFailed
            }

        /** The Home row: while something waits, or for a week after it arrives. */
        fun showsOnHome(
            request: SeerrRequest,
            now: Instant = Instant.now(),
        ): Boolean =
            when (of(request)) {
                Pending, is Coming -> true
                Ready -> arrival(request)?.let { Duration.between(it, now) < Duration.ofDays(7) } ?: false
                Declined, Failed -> false
            }

        private fun dated(
            event: SeerrRequestEvent,
            date: Instant?,
            now: Instant,
            zone: ZoneId,
        ) = SeerrRequestSubtitle.Dated(event, date?.let { day(it, now, zone) })

        /** Today, yesterday, a weekday within the week, else month and day. */
        fun day(
            date: Instant,
            now: Instant,
            zone: ZoneId,
        ): SeerrDay {
            val day = date.atZone(zone).toLocalDate()
            val days = ChronoUnit.DAYS.between(day, now.atZone(zone).toLocalDate())
            return when {
                days < 1 -> SeerrDay.Today
                days == 1L -> SeerrDay.Yesterday
                days < 7 -> SeerrDay.Weekday(day)
                else -> SeerrDay.MonthDay(day)
            }
        }
    }
}
