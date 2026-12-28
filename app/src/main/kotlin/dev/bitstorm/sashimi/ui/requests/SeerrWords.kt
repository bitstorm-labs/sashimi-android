package dev.bitstorm.sashimi.ui.requests

import android.text.format.DateFormat
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.seerr.SeerrBadge
import dev.bitstorm.sashimi.core.seerr.SeerrDay
import dev.bitstorm.sashimi.core.seerr.SeerrDiscoverSlider
import dev.bitstorm.sashimi.core.seerr.SeerrError
import dev.bitstorm.sashimi.core.seerr.SeerrHomeRequests
import dev.bitstorm.sashimi.core.seerr.SeerrMediaKind
import dev.bitstorm.sashimi.core.seerr.SeerrMessage
import dev.bitstorm.sashimi.core.seerr.SeerrQuotaLine
import dev.bitstorm.sashimi.core.seerr.SeerrRequestAction
import dev.bitstorm.sashimi.core.seerr.SeerrRequestCount
import dev.bitstorm.sashimi.core.seerr.SeerrRequestEvent
import dev.bitstorm.sashimi.core.seerr.SeerrRequestFilter
import dev.bitstorm.sashimi.core.seerr.SeerrRequestRow
import dev.bitstorm.sashimi.core.seerr.SeerrRequestScope
import dev.bitstorm.sashimi.core.seerr.SeerrRequestSubtitle
import dev.bitstorm.sashimi.core.seerr.SeerrSeasonPlan
import dev.bitstorm.sashimi.core.seerr.SeerrSeasonSpan
import dev.bitstorm.sashimi.core.seerr.SeerrSeriesStatus
import dev.bitstorm.sashimi.core.seerr.SeerrStatusWord
import dev.bitstorm.sashimi.core.seerr.SeerrTitleStatus
import dev.bitstorm.sashimi.core.seerr.SeerrUser
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.uiPlural
import dev.bitstorm.sashimi.ui.util.uiText
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

// Requests' typed values from :core, put into words.

/** "Nov 2", in the viewer's language and order. */
internal fun monthAndDay(date: LocalDate): String {
    val locale = Locale.getDefault()
    return DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "MMMd"), locale).format(date)
}

private fun weekday(date: LocalDate): String = DateTimeFormatter.ofPattern("EEE", Locale.getDefault()).format(date)

@get:StringRes
val SeerrStatusWord.labelRes: Int
    get() =
        when (this) {
            SeerrStatusWord.REQUEST -> R.string.requests_status_request
            SeerrStatusWord.PENDING -> R.string.requests_status_pending
            SeerrStatusWord.APPROVED -> R.string.requests_status_approved
            SeerrStatusWord.COMING -> R.string.requests_status_coming
            SeerrStatusWord.READY -> R.string.requests_status_ready
            SeerrStatusWord.DECLINED -> R.string.requests_status_declined
            SeerrStatusWord.FAILED -> R.string.requests_status_failed
            SeerrStatusWord.COMPLETED -> R.string.requests_status_completed
            SeerrStatusWord.UNKNOWN -> R.string.requests_status_unknown
            SeerrStatusWord.AVAILABLE -> R.string.requests_status_available
            SeerrStatusWord.PARTIALLY_AVAILABLE -> R.string.requests_status_partially_available
            SeerrStatusWord.PROCESSING -> R.string.requests_status_processing
            SeerrStatusWord.REQUESTED -> R.string.requests_status_requested
            SeerrStatusWord.DELETED -> R.string.requests_status_deleted
            SeerrStatusWord.BLOCKLISTED -> R.string.requests_status_blocklisted
            SeerrStatusWord.ON_SERVER -> R.string.requests_status_on_server
        }

/** "Requested today", "Approved Tue · 62% downloaded", "Arrived yesterday". */
fun SeerrRequestSubtitle.words(): UiText =
    when (this) {
        SeerrRequestSubtitle.SendFailed -> uiText(R.string.requests_send_failed)
        is SeerrRequestSubtitle.Dated -> {
            val dated = datedWords(event, day)
            downloadedPercent?.let { uiText(R.string.requests_downloading, dated, it) } ?: dated
        }
    }

/** [words] without how far the download is, where a bar shows that. */
fun SeerrRequestSubtitle.dayWords(): UiText =
    when (this) {
        SeerrRequestSubtitle.SendFailed -> words()
        is SeerrRequestSubtitle.Dated -> datedWords(event, day)
    }

private fun datedWords(
    event: SeerrRequestEvent,
    day: SeerrDay?,
): UiText {
    // Today, yesterday, on a date, and with no date.
    val forms =
        when (event) {
            SeerrRequestEvent.REQUESTED ->
                intArrayOf(
                    R.string.requests_requested_today,
                    R.string.requests_requested_yesterday,
                    R.string.requests_requested_on,
                    R.string.requests_requested,
                )
            SeerrRequestEvent.APPROVED ->
                intArrayOf(
                    R.string.requests_approved_today,
                    R.string.requests_approved_yesterday,
                    R.string.requests_approved_on,
                    R.string.requests_approved,
                )
            SeerrRequestEvent.ARRIVED ->
                intArrayOf(
                    R.string.requests_arrived_today,
                    R.string.requests_arrived_yesterday,
                    R.string.requests_arrived_on,
                    R.string.requests_arrived,
                )
        }
    return when (day) {
        SeerrDay.Today -> uiText(forms[0])
        SeerrDay.Yesterday -> uiText(forms[1])
        is SeerrDay.Weekday -> uiText(forms[2], weekday(day.date))
        is SeerrDay.MonthDay -> uiText(forms[2], monthAndDay(day.date))
        null -> uiText(forms[3])
    }
}

/** "Requested Tue by Marge". */
fun requestedByWords(
    requested: SeerrRequestSubtitle.Dated,
    who: UiText,
): UiText =
    when (val day = requested.day) {
        SeerrDay.Today -> uiText(R.string.requests_requested_today_by, who)
        SeerrDay.Yesterday -> uiText(R.string.requests_requested_yesterday_by, who)
        is SeerrDay.Weekday -> uiText(R.string.requests_requested_on_by, weekday(day.date), who)
        is SeerrDay.MonthDay -> uiText(R.string.requests_requested_on_by, monthAndDay(day.date), who)
        null -> uiText(R.string.requests_requested_by, who)
    }

/** Who asked. */
fun SeerrRequestRow.requesterWords(): UiText {
    val who = request.requestedBy ?: return uiText(R.string.requests_unknown_requester)
    return who.name?.let { UiText.Raw(it) } ?: uiText(R.string.requests_user_numbered, who.id)
}

/** What "Signed in as ..." shows. */
fun SeerrUser.nameWords(): UiText = name?.let { UiText.Raw(it) } ?: uiText(R.string.requests_user_unnamed)

/** A Seerr title, which is empty when it couldn't be read. */
fun seerrTitleWords(title: String): UiText = if (title.isEmpty()) uiText(R.string.requests_unknown_title) else UiText.Raw(title)

private fun SeerrSeasonSpan.words(): UiText =
    when (this) {
        is SeerrSeasonSpan.One -> uiText(R.string.requests_span_one, season)
        is SeerrSeasonSpan.Range -> uiText(R.string.requests_span_range, first, last)
        is SeerrSeasonSpan.Count -> uiPlural(R.plurals.requests_span_count, count)
    }

/** "Dune: Prophecy · S1" for a show request. */
fun SeerrRequestRow.displayTitleWords(): UiText =
    seasonSpan?.let { uiText(R.string.requests_title_seasons, seerrTitleWords(title), it.words()) } ?: seerrTitleWords(title)

/** "Movie", "Series · S1–3". */
fun SeerrRequestRow.kindWords(): UiText =
    when {
        kind != SeerrMediaKind.TV -> uiText(R.string.requests_kind_movie)
        else -> seasonSpan?.let { uiText(R.string.requests_kind_series_seasons, it.words()) } ?: uiText(R.string.requests_kind_series)
    }

@get:StringRes
val SeerrRequestAction.labelRes: Int
    get() =
        when (this) {
            SeerrRequestAction.APPROVE -> R.string.requests_action_approve
            SeerrRequestAction.DECLINE -> R.string.requests_action_decline
            SeerrRequestAction.CANCEL -> R.string.requests_action_cancel
            SeerrRequestAction.DELETE -> R.string.requests_action_delete
        }

@get:StringRes
val SeerrRequestAction.questionRes: Int
    get() =
        when (this) {
            SeerrRequestAction.APPROVE -> R.string.requests_confirm_approve
            SeerrRequestAction.DECLINE -> R.string.requests_confirm_decline
            SeerrRequestAction.CANCEL -> R.string.requests_confirm_cancel
            SeerrRequestAction.DELETE -> R.string.requests_confirm_delete
        }

@get:StringRes
val SeerrRequestFilter.labelRes: Int
    get() =
        when (this) {
            SeerrRequestFilter.ALL -> R.string.requests_filter_all
            SeerrRequestFilter.PENDING -> R.string.requests_filter_pending
            SeerrRequestFilter.APPROVED -> R.string.requests_filter_approved
            SeerrRequestFilter.PROCESSING -> R.string.requests_filter_processing
            SeerrRequestFilter.AVAILABLE -> R.string.requests_filter_available
            SeerrRequestFilter.FAILED -> R.string.requests_filter_failed
        }

@get:StringRes
val SeerrRequestScope.labelRes: Int
    get() =
        when (this) {
            SeerrRequestScope.EVERYONE -> R.string.requests_scope_everyone
            SeerrRequestScope.MINE -> R.string.requests_scope_mine
        }

/** What a screen reader says for the scope's button. */
@get:StringRes
val SeerrRequestScope.describedRes: Int
    get() =
        when (this) {
            SeerrRequestScope.EVERYONE -> R.string.requests_scope_described_everyone
            SeerrRequestScope.MINE -> R.string.requests_scope_described_mine
        }

@get:StringRes
val SeerrDiscoverSlider.titleRes: Int
    get() =
        when (this) {
            SeerrDiscoverSlider.RECENT_REQUESTS -> R.string.requests_row_recent
            SeerrDiscoverSlider.TRENDING -> R.string.requests_row_trending
            SeerrDiscoverSlider.POPULAR_MOVIES -> R.string.requests_row_popular_movies
            SeerrDiscoverSlider.UPCOMING_MOVIES -> R.string.requests_row_upcoming_movies
            SeerrDiscoverSlider.POPULAR_SERIES -> R.string.requests_row_popular_series
            SeerrDiscoverSlider.UPCOMING_SERIES -> R.string.requests_row_upcoming_series
            SeerrDiscoverSlider.WATCHLIST -> R.string.requests_row_watchlist
        }

/** Home's requests row. */
@get:StringRes
val SeerrHomeRequests.titleRes: Int
    get() = if (showsEveryone) R.string.requests_row_recent else R.string.requests_row_yours

/** "493 requests · 0 pending · 78 processing · 56 available", one part each. */
fun SeerrRequestCount.parts(): List<UiText> {
    fun part(
        @PluralsRes id: Int,
        count: Int,
    ) = uiPlural(id, count)
    return listOfNotNull(
        part(R.plurals.requests_count_total, total ?: 0),
        part(R.plurals.requests_count_pending, pending ?: 0),
        processing?.let { part(R.plurals.requests_count_processing, it) },
        available?.let { part(R.plurals.requests_count_available, it) },
    )
}

/** The line under the Request button. */
fun SeerrQuotaLine.words(): UiText {
    val isMovie = kind == SeerrMediaKind.MOVIE
    val line =
        if (left == 0) {
            uiPlural(if (isMovie) R.plurals.requests_quota_movies_used else R.plurals.requests_quota_seasons_used, limit)
        } else {
            val id = if (isMovie) R.plurals.requests_quota_movies_left else R.plurals.requests_quota_seasons_left
            uiPlural(id, limit, left, limit)
        }
    return resetDays?.let { uiText(R.string.requests_quota_with_window, line, uiPlural(R.plurals.requests_quota_resets, it)) } ?: line
}

fun SeerrSeasonPlan.buttonWords(): UiText = uiPlural(R.plurals.requests_request_count, requestSeasons.size)

/** "Season 2", "Seasons 1–9". */
fun SeerrSeasonPlan.Row.titleWords(): UiText =
    if (seasons.size == 1) {
        uiText(R.string.requests_season, seasons.first())
    } else {
        uiText(R.string.requests_season_range, seasons.first(), seasons.last())
    }

/** Null when the line has nothing to say under its season. */
fun SeerrSeasonPlan.Row.detailWords(): UiText? {
    val state =
        when (val it = detail) {
            is SeerrSeasonPlan.Detail.Episodes -> uiPlural(R.plurals.requests_episodes, it.count)
            SeerrSeasonPlan.Detail.NotAired -> uiText(R.string.requests_not_aired)
            SeerrSeasonPlan.Detail.Requested -> uiText(R.string.requests_status_requested)
            SeerrSeasonPlan.Detail.PartlyOnServer -> uiText(R.string.requests_partly_on_server)
            SeerrSeasonPlan.Detail.OnServer -> uiText(R.string.requests_status_on_server)
            null -> null
        }
    if (!isIn4k) return state
    val in4k = uiText(R.string.requests_in_4k)
    return state?.let { uiText(R.string.requests_season_two_notes, it, in4k) } ?: in4k
}

@get:StringRes
val SeerrSeriesStatus.labelRes: Int
    get() =
        when (this) {
            SeerrSeriesStatus.CONTINUING -> R.string.requests_series_continuing
            SeerrSeriesStatus.ENDED -> R.string.requests_series_ended
            SeerrSeriesStatus.UPCOMING -> R.string.requests_series_upcoming
        }

@get:StringRes
val SeerrTitleStatus.labelRes: Int
    get() =
        when (this) {
            SeerrTitleStatus.ON_SERVER -> R.string.requests_title_on_server
            SeerrTitleStatus.COMING_SOON -> R.string.requests_title_coming_soon
            SeerrTitleStatus.WAITING_APPROVAL -> R.string.requests_title_waiting
            SeerrTitleStatus.EVERY_SEASON_COVERED -> R.string.requests_title_covered
        }

private fun SeerrError.words(): UiText =
    when (this) {
        SeerrError.InvalidServerUrl -> uiText(R.string.requests_error_address)
        SeerrError.Unauthorized -> uiText(R.string.requests_error_unauthorized)
        SeerrError.InvalidCredentials -> uiText(R.string.requests_error_credentials)
        SeerrError.NoSession -> uiText(R.string.requests_error_no_session)
        SeerrError.NothingToRequest -> uiText(R.string.requests_error_nothing_picked)
        SeerrError.Decoding -> uiText(R.string.requests_error_decoding)
        is SeerrError.Server ->
            serverMessage?.takeIf { it.isNotEmpty() }?.let { UiText.Raw(it) } ?: uiText(R.string.requests_error_status, status)
        is SeerrError.Network ->
            uiText(
                when (problem) {
                    SeerrError.Problem.UNREACHABLE -> R.string.requests_error_unreachable
                    SeerrError.Problem.REDIRECTED -> R.string.requests_error_redirected
                    SeerrError.Problem.PLEX_UNREACHABLE -> R.string.requests_error_plex_unreachable
                },
            )
    }

private fun failureWords(
    cause: Throwable,
    otherwise: Int,
): UiText = (cause as? SeerrError)?.words() ?: cause.message?.let { UiText.Raw(it) } ?: uiText(otherwise)

fun SeerrMessage.words(): UiText =
    when (this) {
        is SeerrMessage.Failed -> failureWords(cause, R.string.common_something_went_wrong)
        is SeerrMessage.TitleLoadFailed -> failureWords(cause, R.string.requests_title_load_failed)
        is SeerrMessage.SignInFirst -> uiText(R.string.requests_sign_in_first, appTitle)
        is SeerrMessage.BadSavedAddress -> uiText(R.string.requests_bad_saved_address, address)
        SeerrMessage.ConfirmServerFirst -> uiText(R.string.requests_confirm_first)
        SeerrMessage.ServerChanged -> uiText(R.string.requests_server_changed)
        SeerrMessage.CouldNotSave -> uiText(R.string.requests_could_not_save)
        is SeerrMessage.PlexStartFailed ->
            UiText.Sentences(
                listOf(uiText(R.string.requests_plex_start_failed), failureWords(cause, R.string.common_something_went_wrong)),
            )
        SeerrMessage.PlexCodeExpired -> uiText(R.string.requests_plex_code_expired)
        is SeerrMessage.PlexNoAccess -> uiText(R.string.requests_plex_no_access, appTitle)
        SeerrMessage.AddressNeeded -> uiText(R.string.requests_address_needed)
    }

/** The pill's words for a badge. */
@get:StringRes
val SeerrBadge.labelRes: Int
    get() =
        dev.bitstorm.sashimi.core.seerr.SeerrStatusLabel
            .of(this)
            .word.labelRes
