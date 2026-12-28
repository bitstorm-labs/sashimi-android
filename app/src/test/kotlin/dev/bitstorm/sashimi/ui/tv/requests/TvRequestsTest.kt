package dev.bitstorm.sashimi.ui.tv.requests

import android.app.Application
import android.content.Context
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.test.core.app.ApplicationProvider
import dev.bitstorm.sashimi.core.home.SideMenuItem
import dev.bitstorm.sashimi.core.seerr.SeerrAuthState
import dev.bitstorm.sashimi.core.seerr.SeerrBadge
import dev.bitstorm.sashimi.core.seerr.SeerrDiscover
import dev.bitstorm.sashimi.core.seerr.SeerrDiscoverRow
import dev.bitstorm.sashimi.core.seerr.SeerrDiscoverSlider
import dev.bitstorm.sashimi.core.seerr.SeerrDownload
import dev.bitstorm.sashimi.core.seerr.SeerrMediaInfo
import dev.bitstorm.sashimi.core.seerr.SeerrMediaKind
import dev.bitstorm.sashimi.core.seerr.SeerrMediaStatus
import dev.bitstorm.sashimi.core.seerr.SeerrMessage
import dev.bitstorm.sashimi.core.seerr.SeerrRequest
import dev.bitstorm.sashimi.core.seerr.SeerrRequestAction
import dev.bitstorm.sashimi.core.seerr.SeerrRequestCount
import dev.bitstorm.sashimi.core.seerr.SeerrRequestEvent
import dev.bitstorm.sashimi.core.seerr.SeerrRequestList
import dev.bitstorm.sashimi.core.seerr.SeerrRequestRow
import dev.bitstorm.sashimi.core.seerr.SeerrRequestScope
import dev.bitstorm.sashimi.core.seerr.SeerrRequestState
import dev.bitstorm.sashimi.core.seerr.SeerrRequestStatus
import dev.bitstorm.sashimi.core.seerr.SeerrRequestSubtitle
import dev.bitstorm.sashimi.core.seerr.SeerrRequestUser
import dev.bitstorm.sashimi.core.seerr.SeerrSearch
import dev.bitstorm.sashimi.core.seerr.SeerrSearchItem
import dev.bitstorm.sashimi.core.seerr.SeerrSearchResult
import dev.bitstorm.sashimi.core.seerr.SeerrUser
import dev.bitstorm.sashimi.ui.nav.DetailRoute
import dev.bitstorm.sashimi.ui.nav.HomeRoute
import dev.bitstorm.sashimi.ui.requests.labelRes
import dev.bitstorm.sashimi.ui.requests.titleRes
import dev.bitstorm.sashimi.ui.tv.TvComposeRule
import dev.bitstorm.sashimi.ui.tv.shell.TvAccount
import dev.bitstorm.sashimi.ui.tv.shell.TvComingSoon
import dev.bitstorm.sashimi.ui.tv.shell.TvSections
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.IOException

/** The Requests page beside the side menu, with a remote. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w960dp-h540dp-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvRequestsTest {
    @get:Rule
    val tv = TvComposeRule()

    private val done = mutableListOf<String>()

    private fun title(
        name: String,
        status: SeerrMediaStatus? = null,
    ) = SeerrSearchItem(
        SeerrSearchResult(
            tmdbId = name.hashCode(),
            kind = SeerrMediaKind.MOVIE,
            title = name,
            posterPath = "/$name.jpg",
            mediaInfo = status?.let { SeerrMediaInfo(status = it.raw) },
        ),
        SeerrBadge.REQUEST,
    )

    private fun row(
        slider: SeerrDiscoverSlider,
        vararg items: SeerrSearchItem,
    ) = SeerrDiscoverRow(slider, items.toList(), page = 1, totalPages = 3)

    private val discover =
        SeerrDiscover.State(
            hasLoaded = true,
            rows =
                listOf(
                    row(
                        SeerrDiscoverSlider.TRENDING,
                        title("Night Desk", SeerrMediaStatus.AVAILABLE),
                        title("The Glass Orchard", SeerrMediaStatus.PENDING),
                        title("Salt and Thunder"),
                    ),
                    row(SeerrDiscoverSlider.POPULAR_MOVIES, title("Eleven Lanterns"), title("Juniper Road", SeerrMediaStatus.PROCESSING)),
                    row(SeerrDiscoverSlider.POPULAR_SERIES, title("Half Acre"), title("Tin Moon Mile")),
                ),
        )

    private fun request(
        id: Int,
        name: String,
        status: SeerrRequestStatus = SeerrRequestStatus.PENDING,
        media: SeerrMediaInfo? = null,
    ): SeerrRequestRow {
        val request =
            SeerrRequest(
                id = id,
                status = status.raw,
                type = "movie",
                createdAt = "2026-11-01T10:00:00.000Z",
                media = media,
                requestedBy = SeerrRequestUser(1, displayName = "Marge"),
            )
        return SeerrRequestRow(
            id,
            request,
            SeerrMediaKind.MOVIE,
            id,
            name,
            "/$name.jpg",
            SeerrRequestState.of(request),
            SeerrRequestSubtitle.Dated(SeerrRequestEvent.REQUESTED, null),
        )
    }

    private val requests =
        listOf(
            request(1, "Copper Hollow"),
            request(
                2,
                "Paper Comets",
                SeerrRequestStatus.APPROVED,
                SeerrMediaInfo(status = SeerrMediaStatus.PROCESSING.raw, downloadStatus = listOf(SeerrDownload(100.0, 38.0))),
            ),
            request(3, "Far From Harbour", SeerrRequestStatus.APPROVED, SeerrMediaInfo(status = SeerrMediaStatus.AVAILABLE.raw)),
        )

    private var state by mutableStateOf(
        TvRequestsState(
            auth = SeerrAuthState.SignedIn(SeerrUser(1, "Alice")),
            appTitle = "Lantern Requests",
            discover = discover,
            list =
                SeerrRequestList.State(
                    rows = requests,
                    hasLoaded = true,
                    count = SeerrRequestCount(total = 3, pending = 1, processing = 1, available = 1),
                ),
            scope = SeerrRequestScope.EVERYONE,
            showsRequester = true,
        ),
    )

    private fun english(id: Int) = ApplicationProvider.getApplicationContext<Context>().getString(id)

    private val actions =
        TvRequestsActions(
            onOpen = { done += "open ${it.title}" },
            onSignIn = { done += "sign in" },
            onRetry = { done += "retry" },
            onFilter = {
                done += "filter ${english(it.labelRes)}"
                state = state.copy(filter = it)
            },
            onScope = {
                done += "scope ${english(it.labelRes)}"
                state = state.copy(scope = it)
            },
            onTitleShown = { slider, item ->
                if (item ==
                    state.discover.rows
                        .first { it.slider == slider }
                        .items
                        .last()
                ) {
                    done += "more ${english(slider.titleRes)}"
                }
            },
            actionsFor = { listOf(SeerrRequestAction.APPROVE, SeerrRequestAction.DELETE) },
            onPerform = { action, row -> done += "${english(action.labelRes)} ${row.title}" },
            onSearch = { done += "search $it" },
        )

    private fun show() =
        tv.show {
            TvSections(listOf(SideMenuItem.Home, SideMenuItem.Settings), TvAccount("Alice", emptyList(), null, {}, {})) { nav ->
                NavHost(nav, HomeRoute) {
                    composable<HomeRoute> {
                        val opening =
                            TvRequestsActions(
                                onOpen = {
                                    actions.onOpen(it)
                                    nav.navigate(DetailRoute(it.title))
                                },
                                onSignIn = actions.onSignIn,
                                onRetry = actions.onRetry,
                                onFilter = actions.onFilter,
                                onScope = actions.onScope,
                                onTitleShown = actions.onTitleShown,
                                actionsFor = actions.actionsFor,
                                onPerform = actions.onPerform,
                                onSearch = actions.onSearch,
                            )
                        TvRequests(state, opening)
                    }
                    composable<DetailRoute> { TvComingSoon("Title page") }
                }
            }
        }

    private fun assertFocused(name: String) = assertTrue("$name should have focus, not ${tv.focusedWords()}", name in tv.focusedWords())

    private fun idle() = tv.compose.waitForIdle()

    private fun openRequests() {
        show()
        tv.press(KEYCODE_DPAD_UP, times = 2)
        assertFocused("Discover")
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_CENTER)
        assertFocused("Requests")
        done.clear()
    }

    @Test
    fun `it starts on the first title, whose row is one long line that fetches more`() {
        show()
        assertFocused("Night Desk")
        assertTrue("Available" in tv.focusedWords())
        assertTrue(tv.focusIsVisible())
        tv.screenshot("requests-discover")
        assertTrue("more Trending" in done)
        tv.press(KEYCODE_DPAD_RIGHT, times = 5)
        assertFocused("Salt and Thunder")
        tv.press(KEYCODE_DPAD_DOWN, times = 2)
        assertFocused("Half Acre")
        assertTrue(tv.focusIsOnScreen())
        tv.press(KEYCODE_DPAD_UP, times = 2)
        assertFocused("Salt and Thunder")
    }

    @Test
    fun `where a title stands fits on its poster, whatever it says`() {
        val titles = SeerrMediaStatus.entries.map { title("Title $it", it) }.toTypedArray()
        state = state.copy(discover = discover.copy(rows = listOf(row(SeerrDiscoverSlider.TRENDING, *titles))))
        show()
        for (words in listOf("Available", "Partially Available", "Processing", "Requested")) {
            val drawn = mutableListOf<TextLayoutResult>()
            tv.compose
                .onNodeWithText(words, useUnmergedTree = true)
                .fetchSemanticsNode()
                .config[SemanticsActions.GetTextLayoutResult]
                .action
                ?.invoke(drawn)
            assertFalse("$words is cut off", drawn.single().hasVisualOverflow)
            assertEquals(words.length, drawn.single().getLineEnd(0))
        }
    }

    @Test
    fun `Back from a title returns to its poster`() {
        show()
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("open Juniper Road", done.last())
        tv.press(KEYCODE_BACK)
        assertFocused("Juniper Road")
    }

    @Test
    fun `from the side menu Right goes back to the poster in use, not the tabs`() {
        show()
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_LEFT)
        assertFocused("Home")
        tv.press(KEYCODE_DPAD_RIGHT)
        assertFocused("Eleven Lanterns")
    }

    @Test
    fun `while it loads focus is on the tabs, and moves to the titles only for a viewer who stayed there`() {
        val loaded = state
        state = state.copy(discover = SeerrDiscover.State(isLoading = true))
        show()
        // Android may have put it in the menu meanwhile: nobody chose that.
        state = loaded
        idle()
        assertFocused("Night Desk")
    }

    @Test
    fun `a viewer who went to the other tab while it loaded isn't taken from it`() {
        val loaded = state
        state = state.copy(discover = SeerrDiscover.State(isLoading = true))
        show()
        tv.press(KEYCODE_DPAD_RIGHT)
        assertFocused("Requests")
        state = loaded
        idle()
        assertFocused("Requests")
    }

    @Test
    fun `the search has its own keyboard, and Back returns to its field`() {
        show()
        tv.press(KEYCODE_DPAD_UP)
        assertFocused("Search Lantern Requests for a movie or show")
        tv.press(KEYCODE_DPAD_CENTER)
        assertFocused("A")
        tv.text("Find movies and shows to request").assertExists()
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("search a", done.last().lowercase())
        state = state.copy(found = listOf(title("Amber Alley"), title("Attic Light")), answer = SeerrSearch.Answer("a", failed = false))
        idle()
        assertFocused("A")
        tv.press(KEYCODE_DPAD_RIGHT, times = 6)
        assertFocused("Amber Alley")
        tv.screenshot("requests-search")
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("open Amber Alley", done.last())
        tv.press(KEYCODE_BACK)
        assertFocused("Amber Alley")
        assertEquals("asked again, for what was requested meanwhile", "search a", done.last().lowercase())
        tv.press(KEYCODE_BACK)
        assertFocused("Search Lantern Requests for a movie or show")
    }

    @Test
    fun `a search that fails says so and can be tried again`() {
        show()
        tv.press(KEYCODE_DPAD_UP)
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_CENTER)
        state = state.copy(answer = SeerrSearch.Answer("a", failed = true))
        idle()
        tv.text("Couldn't reach Lantern Requests.").assertExists()
        done.clear()
        tv.press(KEYCODE_DPAD_RIGHT, times = 6)
        assertFocused("Try Again")
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("search a", done.last().lowercase())
        assertFocused("F")
    }

    @Test
    fun `requests can be filtered, also to the viewer's own, and focus stays on what was pressed`() {
        openRequests()
        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("All")
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_CENTER)
        assertFocused("Pending")
        tv.press(KEYCODE_DPAD_RIGHT, times = 5)
        assertTrue(tv.focusedText(), "Everyone" in tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        assertTrue(tv.focusedText(), "Mine" in tv.focusedText())
        assertEquals(listOf("filter Pending", "scope Mine"), done)
        tv.text("3 requests · 1 pending · 1 processing · 1 available").assertExists()
        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("Copper Hollow")
        tv.press(KEYCODE_DPAD_UP)
        assertFocused("Pending")
    }

    @Test
    fun `OK on a request shows what can be done with it, and approving goes back to the list`() {
        openRequests()
        tv.press(KEYCODE_DPAD_DOWN, times = 2)
        assertFocused("Copper Hollow")
        assertTrue("Marge" in tv.focusedWords())
        tv.screenshot("requests-list")
        tv.press(KEYCODE_DPAD_CENTER)
        assertFocused("Open")
        tv.screenshot("requests-request")
        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("Approve")
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("Approve Copper Hollow", done.last())
        assertFocused("Copper Hollow")
    }

    @Test
    fun `deleting a request asks first, and the focus goes to the one that takes its place`() {
        openRequests()
        tv.press(KEYCODE_DPAD_DOWN, times = 3)
        assertFocused("Paper Comets")
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_DOWN, times = 2)
        assertFocused("Delete Request")
        tv.press(KEYCODE_DPAD_CENTER)
        tv.text("Paper Comets, requested by Marge.").assertExists()
        assertFocused("Keep")
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(emptyList<String>(), done)
        assertFocused("Paper Comets")

        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_DOWN, times = 2)
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("Delete Request Paper Comets"), done)
        state = state.copy(list = state.list.copy(rows = requests.filter { it.id != 2 }))
        idle()
        assertFocused("Far From Harbour")
    }

    @Test
    fun `Back from a request's title is to the request`() {
        openRequests()
        tv.press(KEYCODE_DPAD_DOWN, times = 4)
        tv.press(KEYCODE_DPAD_CENTER, times = 2)
        assertEquals("open Far From Harbour", done.last())
        tv.press(KEYCODE_BACK)
        assertFocused("Far From Harbour")
    }

    @Test
    fun `a page that couldn't load offers Try Again, and none of the requests is not an error`() {
        state =
            state.copy(
                discover =
                    SeerrDiscover.State(
                        hasLoaded = true,
                        errorMessage = SeerrMessage.Failed(IOException("Couldn't reach the server.")),
                    ),
                list = SeerrRequestList.State(hasLoaded = true),
            )
        show()
        tv.text("Couldn't reach the server.").assertExists()
        assertFocused("Try Again")
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("retry"), done)
        state = state.copy(discover = discover)
        idle()
        assertFocused("Night Desk")
        tv.press(KEYCODE_DPAD_UP, times = 2)
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_CENTER)
        tv.text("No requests here.").assertExists()
        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("All")
    }

    @Test
    fun `signed out it leads to the sign-in, and says so when the sign-in has expired`() {
        state = state.copy(auth = SeerrAuthState.Expired)
        show()
        tv.text("Your Lantern Requests sign-in has expired.").assertExists()
        assertFocused("Sign In Again")
        tv.screenshot("requests-expired")
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("sign in"), done)
        state = state.copy(auth = SeerrAuthState.NotConfigured)
        idle()
        assertFocused("Sign In")
    }
}
