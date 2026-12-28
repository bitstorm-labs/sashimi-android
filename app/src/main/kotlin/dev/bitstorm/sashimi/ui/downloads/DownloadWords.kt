package dev.bitstorm.sashimi.ui.downloads

import android.content.Context
import androidx.annotation.StringRes
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.downloads.ActiveDownloadText
import dev.bitstorm.sashimi.core.downloads.BulkDownloadAction
import dev.bitstorm.sashimi.core.downloads.DownloadError
import dev.bitstorm.sashimi.core.downloads.DownloadNotificationWords
import dev.bitstorm.sashimi.core.downloads.DownloadPhase
import dev.bitstorm.sashimi.core.downloads.DownloadProgress
import dev.bitstorm.sashimi.core.downloads.DownloadQuality
import dev.bitstorm.sashimi.core.downloads.DownloadWait
import dev.bitstorm.sashimi.core.network.JellyfinError
import dev.bitstorm.sashimi.core.plex.PlexDownloadRefusal
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.uiPlural
import dev.bitstorm.sashimi.ui.util.uiText
import dev.bitstorm.sashimi.ui.util.words

/** The words for what :core's downloads tell. */
internal val DownloadQuality.nameRes: Int
    @StringRes get() =
        when (this) {
            DownloadQuality.ORIGINAL -> R.string.downloads_quality_original
            DownloadQuality.HIGH -> R.string.downloads_quality_high
            DownloadQuality.MEDIUM -> R.string.downloads_quality_medium
            DownloadQuality.LOW -> R.string.downloads_quality_low
        }

internal val DownloadQuality.detailRes: Int
    @StringRes get() =
        when (this) {
            DownloadQuality.ORIGINAL -> R.string.downloads_quality_original_detail
            DownloadQuality.HIGH -> R.string.downloads_quality_high_detail
            DownloadQuality.MEDIUM -> R.string.downloads_quality_medium_detail
            DownloadQuality.LOW -> R.string.downloads_quality_low_detail
        }

internal val BulkDownloadAction.labelRes: Int
    @StringRes get() =
        when (this) {
            BulkDownloadAction.SEASON -> R.string.downloads_bulk_season
            BulkDownloadAction.SEASON_UNWATCHED -> R.string.downloads_bulk_season_unwatched
            BulkDownloadAction.SERIES_UNWATCHED -> R.string.downloads_bulk_series_unwatched
            BulkDownloadAction.SERIES -> R.string.downloads_bulk_series
        }

/** A choice of how many next episodes. */
internal fun nextEpisodesTitle(count: Int): UiText =
    if (count == 1) uiText(R.string.downloads_next_one) else uiPlural(R.plurals.downloads_next_count, count)

internal fun keepNextTitle(count: Int): UiText =
    if (count > 0) uiText(R.string.downloads_keep_next_count, count) else uiText(R.string.downloads_keep_next)

internal fun keepNextConfirmation(count: Int): UiText =
    if (count == 1) uiText(R.string.downloads_keeping_one) else uiPlural(R.plurals.downloads_keeping_count, count)

internal fun deletedAfterWatching(names: List<String>): UiText =
    names.singleOrNull()?.let { uiText(R.string.downloads_deleted_one, it) }
        ?: uiPlural(R.plurals.downloads_deleted_count, names.size)

internal val DownloadError.words: UiText
    get() =
        when (this) {
            is DownloadError.Said -> UiText.Raw(text)
            is DownloadError.ServerError -> uiText(R.string.downloads_error_server, code)
            is DownloadError.PlexStatus -> uiText(R.string.downloads_error_plex_status, code)
            is DownloadError.PlexRefused -> uiText(refusal.wordsRes)
            is DownloadError.JellyfinStatus -> JellyfinError.HttpError(code).words
            is DownloadError.PlexDecision -> uiText(R.string.downloads_error_plex_decision, code?.toString() ?: "?")
            is DownloadError.Reason -> uiText(wordsRes)
        }

private val DownloadError.Reason.wordsRes: Int
    @StringRes get() =
        when (this) {
            DownloadError.Reason.SIGNED_OUT -> R.string.downloads_error_signed_out
            DownloadError.Reason.FORBIDDEN -> R.string.downloads_error_forbidden
            DownloadError.Reason.NOT_SAVED -> R.string.downloads_error_not_saved
            DownloadError.Reason.EMPTY_FILE -> R.string.downloads_error_empty_file
            DownloadError.Reason.UNUSABLE_ID -> R.string.downloads_error_unusable_id
            DownloadError.Reason.MISSING_FILE -> R.string.downloads_error_missing_file
            DownloadError.Reason.NOT_ENOUGH_SPACE -> R.string.downloads_error_no_space
            DownloadError.Reason.EMPTY_RESPONSE -> R.string.downloads_error_empty_response
            DownloadError.Reason.NO_URL -> R.string.downloads_error_no_url
            DownloadError.Reason.NOT_SIGNED_IN -> R.string.downloads_error_not_signed_in
            DownloadError.Reason.FAILED -> R.string.downloads_error_failed
            DownloadError.Reason.NOT_READY_UNREACHABLE -> R.string.downloads_error_not_ready_unreachable
            DownloadError.Reason.PLEX_NOT_SIGNED_IN -> R.string.downloads_error_plex_not_signed_in
            DownloadError.Reason.PLEX_UNREACHABLE -> R.string.downloads_error_plex_unreachable
            DownloadError.Reason.PLEX_UNREADABLE -> R.string.downloads_error_plex_unreadable
            DownloadError.Reason.PLEX_UNSUPPORTED -> R.string.downloads_error_plex_unsupported
            DownloadError.Reason.PLEX_UNAUTHORIZED -> R.string.downloads_error_plex_unauthorized
            DownloadError.Reason.PLEX_NOT_SHARED -> R.string.downloads_error_plex_not_shared
            DownloadError.Reason.PLEX_ACCOUNT_FORBIDDEN -> R.string.common_failure_not_allowed_hint
            DownloadError.Reason.JELLYFIN_NOT_CONFIGURED -> R.string.common_jellyfin_not_configured
            DownloadError.Reason.JELLYFIN_INVALID_RESPONSE -> R.string.common_jellyfin_invalid_response
            DownloadError.Reason.JELLYFIN_SESSION_EXPIRED -> R.string.common_jellyfin_session_expired
            DownloadError.Reason.JELLYFIN_FORBIDDEN -> R.string.common_failure_not_allowed_hint
            DownloadError.Reason.JELLYFIN_DECODING -> R.string.common_jellyfin_decoding
            DownloadError.Reason.JELLYFIN_NETWORK -> R.string.common_jellyfin_network
        }

private val PlexDownloadRefusal.wordsRes: Int
    @StringRes get() =
        when (this) {
            PlexDownloadRefusal.OWNER_FORBIDS -> R.string.downloads_error_plex_owner_forbids
            PlexDownloadRefusal.NEEDS_PLEX_PASS -> R.string.downloads_error_plex_needs_pass
            PlexDownloadRefusal.UNCLEAR -> R.string.downloads_error_plex_unclear
            PlexDownloadRefusal.SEVERAL_FILES -> R.string.downloads_error_plex_several_files
            PlexDownloadRefusal.SENT_ELSEWHERE -> R.string.downloads_error_plex_sent_elsewhere
            PlexDownloadRefusal.NOT_SECURE -> R.string.downloads_error_plex_not_secure
            PlexDownloadRefusal.TOOK_TOO_LONG -> R.string.downloads_error_plex_too_long
            PlexDownloadRefusal.NOT_PREPARED -> R.string.downloads_error_plex_not_prepared
            PlexDownloadRefusal.NO_VIDEO -> R.string.downloads_error_plex_no_video
        }

private val DownloadWait.wordsRes: Int
    @StringRes get() =
        when (this) {
            DownloadWait.NETWORK -> R.string.downloads_waiting_network
            DownloadWait.WIFI -> R.string.downloads_waiting_wifi
        }

/** The second line of a running download. */
internal val DownloadPhase.noteWords: UiText?
    get() =
        when (this) {
            DownloadPhase.RESTARTING -> uiText(R.string.downloads_note_restarting)
            DownloadPhase.RETRYING -> uiText(R.string.downloads_note_retrying)
            DownloadPhase.PREPARING_ON_SERVER, DownloadPhase.PREPARING_AGAIN -> null
        }

private fun joined(parts: List<UiText>): UiText = parts.reduce { line, part -> uiText(R.string.downloads_joined, line, part) }

internal val ActiveDownloadText.Status.words: UiText
    get() =
        when (this) {
            ActiveDownloadText.Status.Queued -> uiText(R.string.downloads_queued)
            ActiveDownloadText.Status.PreparingOnServer -> uiText(R.string.downloads_preparing_on_server)
            ActiveDownloadText.Status.PreparingAgain -> uiText(R.string.downloads_preparing_again)
            ActiveDownloadText.Status.Retrying -> uiText(R.string.downloads_retrying)
            ActiveDownloadText.Status.Preparing -> uiText(R.string.downloads_preparing)
            is ActiveDownloadText.Status.Waiting ->
                joined(
                    listOfNotNull(
                        uiText(wait.wordsRes),
                        downloadedBytes?.let { UiText.Raw(DownloadProgress.formatBytes(it)) },
                    ),
                )
            is ActiveDownloadText.Status.Transfer -> line.words
        }

/** "43% · 182 MB of ~420 MB · 3.1 MB/s · about 1 min left". */
internal val DownloadProgress.Line.words: UiText
    get() {
        val received = DownloadProgress.formatBytes(receivedBytes)
        return joined(
            listOfNotNull(
                percent?.let { uiText(R.string.downloads_percent, it) },
                totalBytes?.let {
                    val words = if (isEstimate) R.string.downloads_of_estimate else R.string.downloads_of_total
                    uiText(words, received, DownloadProgress.formatBytes(it))
                } ?: UiText.Raw(received),
                bytesPerSecond?.let { uiText(R.string.downloads_rate, DownloadProgress.formatBytes(it)) },
                timeLeft?.words,
            ),
        )
    }

internal val DownloadProgress.TimeLeft.words: UiText
    get() =
        when (this) {
            DownloadProgress.TimeLeft.UnderAMinute -> uiText(R.string.downloads_left_under_a_minute)
            is DownloadProgress.TimeLeft.Minutes -> uiText(R.string.downloads_left_minutes, minutes.toInt())
            is DownloadProgress.TimeLeft.Hours ->
                if (minutes == 0L) {
                    uiText(R.string.downloads_left_hours, hours.toInt())
                } else {
                    uiText(R.string.downloads_left_hours_minutes, hours.toInt(), minutes.toInt())
                }
        }

/** The download notification's words, read as it is posted. */
class AppDownloadNotificationWords(
    private val context: Context,
) : DownloadNotificationWords {
    override fun channelName(): String = context.getString(R.string.downloads_channel_name)

    override fun preparing(): String = context.getString(R.string.downloads_notification_preparing)

    override fun percent(percent: Int): String = context.getString(R.string.downloads_percent, percent)
}
