package dev.bitstorm.sashimi.ui.util

import android.app.Application
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.detail.ItemActionFailure
import dev.bitstorm.sashimi.core.detail.ItemContextAction
import dev.bitstorm.sashimi.core.detail.PlayProblem
import dev.bitstorm.sashimi.core.network.JellyfinError
import dev.bitstorm.sashimi.core.network.ServerFailure
import dev.bitstorm.sashimi.core.network.SignInFailure
import dev.bitstorm.sashimi.core.playback.PlaybackFailure
import dev.bitstorm.sashimi.core.quickconnect.QuickConnectFailure
import dev.bitstorm.sashimi.core.quickconnect.QuickConnectSignIn
import dev.bitstorm.sashimi.core.session.SessionError
import dev.bitstorm.sashimi.english
import dev.bitstorm.sashimi.ui.components.words
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The English for what :core reports as typed values. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ErrorWordsTest {
    // The copy is shared verbatim with sashimi-apple and sashimi-roku.
    @Test
    fun `sign-in copy matches the cross-client spec`() {
        val notAllowed =
            "The server didn't allow this sign-in. The account may be restricted or disabled. Ask the server's administrator."
        assertEquals(
            mapOf(
                SignInFailure.UNREACHABLE to
                    "Can't reach a server at that address. Check the address and that you're on the same network.",
                SignInFailure.REFUSED to "The server refused the connection. Check the port, and that Jellyfin is running.",
                SignInFailure.CERTIFICATE_REJECTED to
                    "The server's security certificate was rejected. " +
                    "Check whether the address should start with http:// or https://.",
                SignInFailure.TIMED_OUT to "The server didn't answer within 12 seconds. It may be down or busy. Try again.",
                SignInFailure.WRONG_CREDENTIALS to "Wrong username or password.",
                SignInFailure.NOT_ALLOWED to notAllowed,
            ),
            SignInFailure.entries.associateWith { it.words.english() },
        )
        assertEquals(notAllowed, JellyfinError.SignInRefused.words.english())
    }

    @Test
    fun `quick connect failures`() {
        assertEquals("Quick Connect is turned off on this server.", QuickConnectFailure.TurnedOff.words.english())
        assertEquals("Code not found or expired", QuickConnectFailure.CodeNotFound.words.english())
        assertEquals(
            "The server refused the approval. Quick Connect may be turned off.",
            QuickConnectFailure.ApprovalRefused.words.english(),
        )
        assertEquals("Something went wrong. Please try again.", QuickConnectFailure.Unknown.words.english())
        assertEquals(
            "That server and user are already added.",
            QuickConnectFailure.Session(SessionError.DuplicateServer).words.english(),
        )
    }

    @Test
    fun `an unknown error never puts its own text on screen`() {
        val leaky = IllegalStateException("GET /QuickConnect/Connect?secret=abc123")
        for (error in listOf(leaky, JellyfinError.NetworkError(leaky))) {
            assertFalse(
                QuickConnectSignIn
                    .failure(error)
                    .words
                    .english()
                    .contains("abc123"),
            )
        }
    }

    @Test
    fun `an exhausted recovery never shows an error code`() {
        PlaybackFailure.entries.forEach { assertFalse(it.exhaustedWords.english().contains("ERROR_CODE")) }
    }

    @Test
    fun `Play says why nothing starts`() {
        assertEquals(
            listOf(
                "Couldn't start playing. It's no longer on your server.",
                "Couldn't start playing. Your server had a problem. Try again later.",
                "Couldn't start playing. Check your server and try again.",
                "Couldn't find an episode to play.",
            ),
            listOf(
                PlayProblem.Server(ServerFailure.GONE),
                PlayProblem.Server(ServerFailure.ERROR),
                PlayProblem.Server(ServerFailure.UNREACHABLE),
                PlayProblem.NoEpisode,
            ).map { it.words.english() },
        )
    }

    @Test
    fun `a menu entry that failed says what did not happen`() {
        val failure = ItemActionFailure(ItemContextAction.MARK_WATCHED, "i1", ServerFailure.ERROR)

        assertEquals("Couldn't mark i1 as watched. Your server had a problem. Try again later.", failure.words.english())
    }

    @Test
    fun `the first automatic link to Plex is said`() {
        assertEquals("Your Watchlist now syncs with Plex", uiText(R.string.plex_watchlist_linked).english())
    }
}
