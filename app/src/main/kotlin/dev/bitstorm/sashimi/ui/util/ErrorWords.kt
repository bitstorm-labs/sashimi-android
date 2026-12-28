package dev.bitstorm.sashimi.ui.util

import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.network.JellyfinError
import dev.bitstorm.sashimi.core.network.SIGN_IN_TIMEOUT_SECONDS
import dev.bitstorm.sashimi.core.network.SignInFailure
import dev.bitstorm.sashimi.core.playback.PlaybackFailure
import dev.bitstorm.sashimi.core.quickconnect.QuickConnectFailure
import dev.bitstorm.sashimi.core.session.SessionError

/** What the viewer reads for a failed Jellyfin request. */
internal val JellyfinError.words: UiText
    get() =
        uiText(
            when (this) {
                JellyfinError.NotConfigured -> R.string.common_jellyfin_not_configured
                JellyfinError.InvalidResponse -> R.string.common_jellyfin_invalid_response
                JellyfinError.InvalidCredentials -> R.string.common_jellyfin_invalid_credentials
                JellyfinError.SignInRefused -> R.string.common_sign_in_not_allowed
                JellyfinError.SessionExpired -> R.string.common_jellyfin_session_expired
                JellyfinError.Forbidden -> R.string.common_failure_not_allowed_hint
                JellyfinError.DecodingError -> R.string.common_jellyfin_decoding
                is JellyfinError.HttpError ->
                    when (statusCode) {
                        401, 403 -> R.string.common_jellyfin_session_expired
                        404 -> R.string.common_jellyfin_not_found
                        in 500..599 -> R.string.common_jellyfin_server_issues
                        else -> R.string.common_something_went_wrong
                    }
                is JellyfinError.NetworkError -> R.string.common_jellyfin_network
            },
        )

/** The sign-in copy, the same as the other clients'. */
internal val SignInFailure.words: UiText
    get() =
        when (this) {
            SignInFailure.UNREACHABLE -> uiText(R.string.common_sign_in_unreachable)
            SignInFailure.REFUSED -> uiText(R.string.common_sign_in_refused)
            SignInFailure.CERTIFICATE_REJECTED -> uiText(R.string.common_sign_in_certificate)
            SignInFailure.TIMED_OUT -> uiPlural(R.plurals.common_sign_in_timed_out, SIGN_IN_TIMEOUT_SECONDS.toInt())
            SignInFailure.WRONG_CREDENTIALS -> uiText(R.string.common_sign_in_wrong_credentials)
            SignInFailure.NOT_ALLOWED -> uiText(R.string.common_sign_in_not_allowed)
        }

internal val SessionError.words: UiText
    get() =
        uiText(
            when (this) {
                SessionError.CredentialStorageFailed -> R.string.common_session_storage_failed
                SessionError.DuplicateServer -> R.string.common_session_duplicate_server
            },
        )

/** What the viewer reads once the player's recovery ladder is exhausted. */
internal val PlaybackFailure.exhaustedWords: UiText
    get() =
        uiText(
            when (this) {
                PlaybackFailure.STALL, PlaybackFailure.NETWORK -> R.string.player_failure_link
                PlaybackFailure.DECODE, PlaybackFailure.SOURCE -> R.string.player_failure_decode
                PlaybackFailure.OTHER -> R.string.player_failure_other
            },
        )

internal val QuickConnectFailure.words: UiText
    get() =
        when (this) {
            is QuickConnectFailure.SignIn -> reason.words
            is QuickConnectFailure.Server -> error.words
            is QuickConnectFailure.Session -> error.words
            QuickConnectFailure.CodeExpired -> uiText(R.string.auth_quick_connect_code_expired)
            QuickConnectFailure.TurnedOff -> uiText(R.string.auth_quick_connect_turned_off)
            QuickConnectFailure.SignInRefused -> uiText(R.string.auth_quick_connect_sign_in_refused)
            QuickConnectFailure.CodeNotFound -> uiText(R.string.auth_quick_connect_code_not_found)
            QuickConnectFailure.ApprovalRefused -> uiText(R.string.auth_quick_connect_approval_refused)
            QuickConnectFailure.Unknown -> uiText(R.string.common_something_went_wrong)
        }
