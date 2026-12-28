package dev.bitstorm.sashimi.ui.tv.requests

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.test.core.app.ApplicationProvider
import dev.bitstorm.sashimi.core.lists.WatchlistTitleRef
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.seerr.SeerrCastMember
import dev.bitstorm.sashimi.core.seerr.SeerrMediaKind
import dev.bitstorm.sashimi.core.seerr.SeerrMessage
import dev.bitstorm.sashimi.core.seerr.SeerrQuotaLine
import dev.bitstorm.sashimi.core.seerr.SeerrSeasonPlan
import dev.bitstorm.sashimi.core.seerr.SeerrTarget
import dev.bitstorm.sashimi.core.seerr.SeerrTitle
import dev.bitstorm.sashimi.core.seerr.SeerrTitleDetails
import dev.bitstorm.sashimi.core.seerr.SeerrTitleStatus
import dev.bitstorm.sashimi.ui.lists.TitleDetailsState
import dev.bitstorm.sashimi.ui.lists.WatchlistTitleUiState
import dev.bitstorm.sashimi.ui.tv.TvComposeRule
import dev.bitstorm.sashimi.ui.tv.lists.TvWatchlistTitle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.IOException

/** A title that can be requested, and which of its seasons, with a remote. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w960dp-h540dp-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvRequestTitleTest {
    @get:Rule
    val tv = TvComposeRule()

    private val done = mutableListOf<String>()
    private val target = SeerrTarget(SeerrMediaKind.TV, 1, "Night Desk", "/p.jpg")

    private val details =
        SeerrTitleDetails(
            tmdbId = 1,
            kind = SeerrMediaKind.TV,
            title = "Night Desk",
            date = "2021-03-04",
            overview = "A newsroom that only works nights finds out why.",
            backdropPath = "/b.jpg",
            genres = listOf("Drama"),
            cast = listOf(SeerrCastMember(1, "Ada Finch"), SeerrCastMember(2, "Ben Orr")),
            tmdbStatus = "Ended",
        )

    private fun season(
        number: Int,
        state: SeerrSeasonPlan.State,
    ) = SeerrSeasonPlan.Season(number, 10, state)

    private var plan =
        SeerrSeasonPlan(
            listOf(
                season(1, SeerrSeasonPlan.State.ON_SERVER),
                season(2, SeerrSeasonPlan.State.ON_SERVER),
                season(3, SeerrSeasonPlan.State.REQUESTABLE),
                season(4, SeerrSeasonPlan.State.REQUESTED),
                season(5, SeerrSeasonPlan.State.REQUESTABLE),
            ),
            selected = setOf(3, 5),
            partialRequestsEnabled = true,
        )

    private var state by mutableStateOf(
        SeerrTitle.State(
            details,
            SeerrTitle.Action.ChooseSeasons,
            quotaNote = SeerrQuotaLine(SeerrMediaKind.MOVIE, left = 2, limit = 5, resetDays = null),
        ),
    )

    private fun actions(onTrailer: (() -> Unit)? = null) =
        TvRequestTitleActions(
            onOpenLibraryItem = { done += "library $it" },
            onRequestMovie = { done += "request" },
            seasonPlan = { plan },
            onRequestSeasons = { done += "seasons ${it.requestSeasons}" },
            onRetry = { done += "retry" },
            onTrailer = onTrailer,
        )

    private fun show(onTrailer: (() -> Unit)? = null) = tv.show { TvRequestTitle(target, state, actions(onTrailer)) }

    private fun assertFocused(name: String) = assertTrue("$name should have focus, not ${tv.focusedWords()}", name in tv.focusedWords())

    @Test
    fun `seasons are picked by remote, and the ones on the server can't be`() {
        show()
        assertFocused("Request Seasons")
        tv.screenshot("request-title")
        tv.press(KEYCODE_DPAD_CENTER)
        assertFocused("All missing seasons")
        tv.screenshot("request-seasons")
        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("Seasons 1–2")
        tv.press(KEYCODE_DPAD_CENTER)
        tv.text("Request 2 seasons").assertExists()
        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("Season 3")
        tv.press(KEYCODE_DPAD_CENTER)
        tv.text("Request 1 season").assertExists()
        tv.press(KEYCODE_DPAD_DOWN, times = 3)
        assertFocused("Request 1 season")
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("seasons [5]"), done)
        assertFocused("Request Seasons")
    }

    @Test
    fun `without a season ticked nothing is requested, and all of them can be ticked at once`() {
        show()
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_DOWN, times = 5)
        assertFocused("Request 0 seasons")
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(emptyList<String>(), done)
        tv.press(KEYCODE_DPAD_UP, times = 5)
        tv.press(KEYCODE_DPAD_CENTER)
        tv.text("Request 2 seasons").assertExists()
        tv.press(KEYCODE_BACK)
        assertEquals(emptyList<String>(), done)
        assertFocused("Request Seasons")
    }

    @Test
    fun `a show that is only requested whole starts on its button`() {
        plan =
            SeerrSeasonPlan(listOf(season(1, SeerrSeasonPlan.State.REQUESTED)), selected = emptySet(), partialRequestsEnabled = false)
        show()
        tv.press(KEYCODE_DPAD_CENTER)
        assertFocused("Request 0 seasons")
    }

    @Test
    fun `the button says where the request stands, and keeps the focus meanwhile`() {
        state = SeerrTitle.State()
        show()
        assertFocused("Checking…")
        tv.press(KEYCODE_DPAD_CENTER)
        state = state.copy(action = SeerrTitle.Action.Failed(SeerrMessage.TitleLoadFailed(IOException())))
        tv.compose.waitForIdle()
        tv.text("Couldn't load this title.").assertExists()
        assertFocused("Try Again")
        tv.press(KEYCODE_DPAD_CENTER)
        state = SeerrTitle.State(details, SeerrTitle.Action.Request)
        tv.compose.waitForIdle()
        assertFocused("Request")
        tv.press(KEYCODE_DPAD_CENTER)
        state = state.copy(isSubmitting = true)
        tv.compose.waitForIdle()
        assertFocused("Requesting…")
        tv.press(KEYCODE_DPAD_CENTER)
        state = SeerrTitle.State(details, SeerrTitle.Action.Status(SeerrTitleStatus.WAITING_APPROVAL))
        tv.compose.waitForIdle()
        assertFocused("Requested · waiting for approval")
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("retry", "request"), done)
    }

    @Test
    fun `a title that has arrived opens in the library`() {
        state =
            SeerrTitle.State(
                details,
                SeerrTitle.Action.Status(SeerrTitleStatus.ON_SERVER),
                libraryItem = BaseItemDto(id = "7", name = "Night Desk"),
            )
        show()
        assertFocused("Open in Library")
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("library 7"), done)
    }

    @Test
    fun `a trailer is offered only when something other than a browser can open it`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val url = "https://www.youtube.com/watch?v=abc"
        assertNull("nothing can", trailerIntent(app, url))
        install("some.browser", hosts = emptyList())
        assertNull("only a browser can", trailerIntent(app, url))
        install("some.tube", hosts = listOf("www.youtube.com"))
        assertEquals("some.tube", trailerIntent(app, url)?.`package`)
        assertEquals(url, trailerIntent(app, url)?.dataString)

        show(onTrailer = { done += "trailer" })
        tv.press(KEYCODE_DPAD_RIGHT)
        assertFocused("Trailer")
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("trailer"), done)
    }

    /** An app that opens https links: all of them, as a browser does, or those of [hosts]. */
    private fun install(
        name: String,
        hosts: List<String>,
    ) {
        val packages = shadowOf(ApplicationProvider.getApplicationContext<Application>().packageManager)
        val activity = ComponentName(name, "$name.Main")
        packages.addActivityIfNotPresent(activity)
        packages.addIntentFilterForActivity(
            activity,
            IntentFilter(Intent.ACTION_VIEW).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
                addCategory(Intent.CATEGORY_DEFAULT)
                addDataScheme("https")
                hosts.forEach { addDataAuthority(it, null) }
            },
        )
    }

    @Test
    fun `a title the server doesn't have can be requested from its page, or leads to the sign-in`() {
        val ref = WatchlistTitleRef("Series", "Night Desk", 2021, null, tmdbId = "1")
        val page = WatchlistTitleUiState(details = TitleDetailsState.Unavailable, watchlistKnown = true)
        var request by mutableStateOf<SeerrTitle.State?>(null)
        tv.show {
            TvWatchlistTitle(
                ref,
                page,
                onToggle = {},
                onRetry = {},
                request = request,
                requestActions = actions(),
                onSignIn = { done += "sign in" },
            )
        }
        assertFocused("Add to Watchlist")
        tv.press(KEYCODE_DPAD_RIGHT)
        assertFocused("Sign in to Requests")
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("sign in"), done)
        request = state
        tv.compose.waitForIdle()
        assertFocused("Request Seasons")
        tv.screenshot("watchlist-title-request")
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_DOWN, times = 5)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("sign in", "seasons [3, 5]"), done)
        assertFocused("Request Seasons")
    }
}
