package dev.bitstorm.sashimi.ui.tv.lists

import android.app.Application
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import dev.bitstorm.sashimi.core.home.SideMenuItem
import dev.bitstorm.sashimi.core.lists.LinkPrompt
import dev.bitstorm.sashimi.core.lists.ListSpotlight
import dev.bitstorm.sashimi.core.lists.PlexLink
import dev.bitstorm.sashimi.core.lists.SharedLists
import dev.bitstorm.sashimi.core.lists.Watchlist
import dev.bitstorm.sashimi.core.lists.WatchlistEntry
import dev.bitstorm.sashimi.core.lists.WatchlistView
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.ui.lists.WatchlistUiState
import dev.bitstorm.sashimi.ui.nav.DetailRoute
import dev.bitstorm.sashimi.ui.nav.HomeRoute
import dev.bitstorm.sashimi.ui.tv.TvComposeRule
import dev.bitstorm.sashimi.ui.tv.focus.TvButton
import dev.bitstorm.sashimi.ui.tv.focus.TvFirstFocus
import dev.bitstorm.sashimi.ui.tv.focus.TvMenuRow
import dev.bitstorm.sashimi.ui.tv.shell.TvAccount
import dev.bitstorm.sashimi.ui.tv.shell.TvComingSoon
import dev.bitstorm.sashimi.ui.tv.shell.TvSections
import dev.bitstorm.sashimi.ui.util.UiText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Watchlist with a remote. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w960dp-h540dp-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvWatchlistTest {
    @get:Rule
    val tv = TvComposeRule()

    private val titles =
        listOf(
            "Night Desk",
            "The Glass Orchard",
            "Salt and Thunder",
            "Eleven Lanterns",
            "Juniper Road",
            "Half Acre",
            "Kestrel Point",
            "Lowlight",
        )

    private fun entry(
        name: String,
        isOnServer: Boolean = true,
    ) = WatchlistEntry(
        id = name,
        type = if (name == "Night Desk") Watchlist.SERIES else "Movie",
        title = name,
        year = 2024,
        posterUrl = "http://pictures.test/$name.jpg",
        tmdbId = "7",
        addedAt = "2026-01-01",
        itemId = "item-$name".takeIf { isOnServer },
    )

    private fun item(name: String) =
        BaseItemDto(
            id = "item-$name",
            name = name,
            type = if (name == "Night Desk") ItemType.SERIES else ItemType.MOVIE,
            productionYear = 2024,
            overview = "What $name is about, told in a sentence long enough to take up more than one line of the page above the posters.",
            communityRating = 7.1,
        )

    private fun stateOf(
        entries: List<WatchlistEntry>,
        plex: PlexLink? = PlexLink("alice"),
    ) = WatchlistUiState(
        isLoading = false,
        view = WatchlistView(plex = plex, entries = entries),
        items = entries.mapNotNull { it.itemId }.associate { SharedLists.normalizeId(it) to item(it.removePrefix("item-")) },
    )

    private var state by mutableStateOf(WatchlistUiState())
    private var selected by mutableStateOf<String?>(null)
    private var question by mutableStateOf<LinkPrompt?>(null)
    private val done = mutableListOf<String>()

    private fun show(state: WatchlistUiState) {
        this.state = state
        selected =
            state.filter.shown
                .firstOrNull()
                ?.id
        tv.show {
            TvSections(listOf(SideMenuItem.Home, SideMenuItem.Settings), TvAccount("Alice", emptyList(), null, {}, {})) { nav ->
                NavHost(nav, HomeRoute) {
                    composable<HomeRoute> {
                        TvWatchlistPrompts(question, onAnswer = {
                            done += "answer $it"
                            question = null
                        }) {
                            TvWatchlist(
                                state = this@TvWatchlistTest.state,
                                spotlit = TvSpotlit(selected),
                                canAdd = true,
                                actions =
                                    TvWatchlistActions(
                                        onSelect = { selected = it.id },
                                        onOpen = {
                                            done += "open ${it.title}"
                                            nav.navigate(DetailRoute(it.id))
                                        },
                                        onPlay = { done += "play ${it.name}" },
                                        onAdd = {
                                            done += "add"
                                            nav.navigate(DetailRoute("add"))
                                        },
                                        onAvailableOnly = ::showOnlyAvailable,
                                        onShuffle = { done += "shuffle" },
                                        onRemove = ::remove,
                                        onRetry = { done += "retry" },
                                        onDismissCard = { done += "not now" },
                                        onDisconnect = { done += "disconnect" },
                                        itemRows = { listOf(TvMenuRow("Play") { done += "menu play ${it.name}" }) },
                                    ),
                                plexCode = { close ->
                                    val button = remember { FocusRequester() }
                                    TvFirstFocus(button)
                                    TvButton("Plex code", close, Modifier.focusRequester(button))
                                },
                            )
                        }
                    }
                    composable<DetailRoute> { TvComingSoon("Title page") }
                }
            }
        }
    }

    /** As the view model does it: gone at once, and the spotlight with it to the one that took its place. */
    private fun remove(entry: WatchlistEntry) {
        done += "remove ${entry.title}"
        val before = state.filter.shown.map { it.id }
        val left =
            state.view
                ?.entries
                .orEmpty()
                .filterNot { it.id == entry.id }
        state = state.copy(view = state.view?.copy(entries = left))
        selected = ListSpotlight.selected(state.filter.shown.map { it.id }, selected, before)
    }

    private fun showOnlyAvailable(value: Boolean) {
        done += "available $value"
        state = state.copy(availableOnly = value)
        selected = ListSpotlight.selected(state.filter.shown.map { it.id }, selected)
    }

    private fun mixed(vararg missing: String) = stateOf(titles.map { entry(it, isOnServer = it !in missing) })

    private fun assertFocused(name: String) = assertTrue("$name should have focus, not ${tv.focusedWords()}", name in tv.focusedWords())

    /** The page above is about [name]: its words are nowhere else. */
    private fun assertSpotlit(name: String) =
        tv.compose.onAllNodesWithText("What $name is about", substring = true, useUnmergedTree = true).assertCountEquals(1)

    @Test
    fun `moving along the posters changes the page above, one OK opens, and Back returns`() {
        show(stateOf(titles.map { entry(it) }))
        assertFocused("Night Desk")
        assertSpotlit("Night Desk")
        tv.press(KEYCODE_DPAD_RIGHT, times = 2)
        assertFocused("Salt and Thunder")
        assertSpotlit("Salt and Thunder")
        assertTrue(tv.focusIsOnScreen())
        assertTrue(tv.focusIsVisible())
        tv.screenshot("watchlist")

        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("open Salt and Thunder"), done)
        tv.press(KEYCODE_BACK)
        assertFocused("Salt and Thunder")
        assertSpotlit("Salt and Thunder")
    }

    @Test
    fun `from the side menu, the page takes the viewer to the posters, or back to the button in use`() {
        show(WatchlistUiState())
        tv.press(KEYCODE_DPAD_LEFT)
        state = stateOf(titles.map { entry(it) }, plex = null)
        selected = titles.first()
        tv.press(KEYCODE_DPAD_RIGHT)
        assertFocused("Night Desk")
        tv.press(KEYCODE_DPAD_LEFT)
        assertEquals("Home", tv.focusedText())
        tv.press(KEYCODE_DPAD_RIGHT)
        assertFocused("Night Desk")

        tv.press(KEYCODE_DPAD_UP)
        tv.press(KEYCODE_DPAD_LEFT)
        assertEquals("Home", tv.focusedText())
        tv.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Play", tv.focusedText())
    }

    @Test
    fun `Up reaches the buttons, which are for the title that was in use`() {
        show(stateOf(titles.map { entry(it) }))
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_UP)
        assertEquals("Play", tv.focusedText())
        assertSpotlit("The Glass Orchard")
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Details", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("play The Glass Orchard", "open The Glass Orchard"), done)
        tv.press(KEYCODE_BACK)
        assertEquals("Back goes to the button that was pressed", "Details", tv.focusedText())
        tv.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Add", tv.focusedText())
        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("The Glass Orchard")
    }

    @Test
    fun `a title the server doesn't have says so and has nothing to play`() {
        show(stateOf(listOf(entry("Lowlight", isOnServer = false), entry("Half Acre"))))
        assertFocused("Lowlight")
        assertTrue("${tv.focusedWords()}", "Not on server" in tv.focusedWords())
        tv.compose.onAllNodesWithText("Play").assertCountEquals(0)
        tv.screenshot("watchlist-missing")
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("open Lowlight"), done)
    }

    @Test
    fun `removing a title goes on to its neighbour, above and below`() {
        show(stateOf(titles.map { entry(it) }))
        tv.press(KEYCODE_DPAD_RIGHT, times = 2)
        tv.hold(KEYCODE_DPAD_CENTER)
        tv.release(KEYCODE_DPAD_CENTER)
        assertEquals("Play", tv.focusedText())
        tv.press(KEYCODE_DPAD_DOWN)
        assertEquals("Remove from Watchlist", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        assertFocused("Eleven Lanterns")
        assertSpotlit("Eleven Lanterns")

        // The same from the buttons.
        tv.press(KEYCODE_DPAD_UP)
        tv.press(KEYCODE_DPAD_RIGHT, times = 4)
        assertEquals("More", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("Disconnect Plex", tv.focusedText())
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("remove Salt and Thunder", "remove Eleven Lanterns"), done)
        assertEquals("More", tv.focusedText())
        assertSpotlit("Juniper Road")
        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("Juniper Road")
    }

    @Test
    fun `removing the only title leaves the remote on a button`() {
        show(stateOf(listOf(entry("Half Acre"))))
        tv.hold(KEYCODE_DPAD_CENTER)
        tv.release(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("remove Half Acre"), done)
        assertEquals("Add", tv.focusedText())
        tv.text("Nothing here yet. Add finds movies and shows to put here.").assertExists()
    }

    @Test
    fun `the question about Plex is above the buttons, and can be turned down`() {
        show(stateOf(titles.map { entry(it) }, plex = null))
        assertFocused("Night Desk")
        tv.press(KEYCODE_DPAD_UP, times = 2)
        assertEquals("Connect Plex", tv.focusedText())
        tv.screenshot("watchlist-plex-card")
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("Plex code", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("Connect Plex", tv.focusedText())
        tv.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Not Now", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("not now"), done)
        state = state.copy(view = state.view?.copy(cardDismissed = true))
        tv.compose.waitForIdle()
        assertEquals("Play", tv.focusedText())
    }

    @Test
    fun `the Plex panel opened from the menu closes on the button that opened it`() {
        show(stateOf(titles.map { entry(it) }, plex = null))
        tv.press(KEYCODE_DPAD_UP)
        tv.press(KEYCODE_DPAD_RIGHT, times = 4)
        tv.press(KEYCODE_DPAD_CENTER, times = 2)
        assertEquals("Plex code", tv.focusedText())
        // Cancelled: the question about Plex is still at the top of the page, and doesn't take the focus.
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("More", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER, times = 2)
        state = stateOf(titles.map { entry(it) })
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("More", tv.focusedText())
    }

    @Test
    fun `a question over the page has the remote until it is answered`() {
        show(stateOf(titles.map { entry(it) }))
        tv.press(KEYCODE_DPAD_RIGHT)
        assertFocused("The Glass Orchard")
        question = LinkPrompt.Replace("bob")
        tv.compose.waitForIdle()
        assertEquals("Keep", tv.focusedText())
        tv.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Switch", tv.focusedText())
        // The page has its own reasons to take the focus: none of them count now.
        state = stateOf(titles.drop(2).map { entry(it) })
        tv.compose.waitForIdle()
        assertEquals("Switch", tv.focusedText())
        state = stateOf(titles.map { entry(it) })
        tv.press(KEYCODE_DPAD_LEFT)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("answer false"), done)
        assertFocused("The Glass Orchard")
    }

    @Test
    fun `disconnecting Plex asks first`() {
        show(stateOf(listOf(entry("Half Acre"))))
        tv.press(KEYCODE_DPAD_UP)
        tv.press(KEYCODE_DPAD_RIGHT, times = 4)
        tv.press(KEYCODE_DPAD_CENTER, times = 2)
        assertEquals("Cancel", tv.focusedText())
        tv.press(KEYCODE_BACK)
        assertEquals("More", tv.focusedText())
        assertEquals(emptyList<String>(), done)
        tv.press(KEYCODE_DPAD_CENTER, times = 2)
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("disconnect"), done)
        assertEquals("More", tv.focusedText())
    }

    @Test
    fun `a failure can be tried again, and ends on the first title`() {
        show(WatchlistUiState(isLoading = false, error = UiText.Raw("Couldn't reach your server. Try again.")))
        assertEquals("Try Again", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("retry"), done)
        selected = "Half Acre"
        state = stateOf(listOf(entry("Half Acre")))
        tv.compose.waitForIdle()
        assertFocused("Half Acre")
    }

    // MARK: - All or Available

    @Test
    fun `Available Only comes before Add, keeps the focus, and Down goes to the title in the spotlight`() {
        show(mixed("Night Desk", "Salt and Thunder", "Juniper Road", "Lowlight"))
        tv.press(KEYCODE_DPAD_RIGHT, times = 4)
        assertFocused("Juniper Road")
        tv.press(KEYCODE_DPAD_UP)
        assertEquals("Details", tv.focusedText())
        tv.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Available Only", tv.focusedText())
        tv.screenshot("watchlist-filter-all")
        tv.text("WATCHLIST · 8 TITLES").assertExists()

        // Play comes in before it, now that the spotlight is on a title there is to play.
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("Show All", tv.focusedText())
        assertTrue(tv.focusIsOnScreen())
        assertTrue(tv.focusIsVisible())
        tv.text("Play").assertIsDisplayed()
        assertSpotlit("The Glass Orchard")
        tv.text("WATCHLIST · 4 OF 8 TITLES").assertExists()
        tv.compose.onAllNodesWithText("Juniper Road").assertCountEquals(0)
        tv.screenshot("watchlist-filter-available")

        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("The Glass Orchard")
        tv.press(KEYCODE_DPAD_RIGHT)
        assertFocused("Eleven Lanterns")
        tv.press(KEYCODE_DPAD_UP)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("Available Only", tv.focusedText())
        assertSpotlit("Eleven Lanterns")
        tv.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Add", tv.focusedText())
        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("Eleven Lanterns")
        assertEquals(listOf("available true", "available false"), done)
    }

    @Test
    fun `with nothing available the button has the focus and brings the titles back`() {
        show(mixed(*titles.toTypedArray()).copy(availableOnly = true))
        assertEquals("Show All", tv.focusedText())
        tv.text("Nothing on your Watchlist is on this server yet.").assertExists()
        tv.text("WATCHLIST · 0 OF 8 TITLES").assertExists()
        tv.screenshot("watchlist-filter-nothing")
        tv.press(KEYCODE_DPAD_DOWN)
        assertEquals("nowhere to go", "Show All", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        // With one kind of title there is nothing to choose any more: the remote goes to the button that took its place.
        assertTrue(tv.hasFocus())
        tv.compose.onAllNodesWithText("Available Only").assertCountEquals(0)
        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("Night Desk")
    }

    @Test
    fun `removing the last available title goes to the button that shows the rest, but not from another page`() {
        show(mixed(*titles.drop(1).toTypedArray()).copy(availableOnly = true))
        assertFocused("Night Desk")
        // Add was used before: that is where the row of buttons would have put the viewer.
        tv.press(KEYCODE_DPAD_UP)
        tv.press(KEYCODE_DPAD_RIGHT, times = 3)
        assertEquals("Add", tv.focusedText())
        tv.press(KEYCODE_DPAD_DOWN)
        tv.hold(KEYCODE_DPAD_CENTER)
        tv.release(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("remove Night Desk"), done)
        assertEquals("Show All", tv.focusedText())

        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_BACK)
        assertEquals("Back goes to the button that was pressed", "Add", tv.focusedText())
    }

    @Test
    fun `More takes off the title shown, not the one at its place on the whole list`() {
        show(mixed("Night Desk").copy(availableOnly = true))
        assertFocused("The Glass Orchard")
        tv.press(KEYCODE_DPAD_UP)
        tv.press(KEYCODE_DPAD_RIGHT, times = 5)
        assertEquals("More", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_DOWN)
        assertEquals("Remove The Glass Orchard", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("remove The Glass Orchard"), done)
        assertSpotlit("Salt and Thunder")
    }

    @Test
    fun `the button is there only when it can change something, and to be turned off`() {
        fun buttons(state: WatchlistUiState): List<String> {
            this.state = state
            tv.compose.waitForIdle()
            return listOf("Available Only", "Show All").filter {
                tv.compose
                    .onAllNodesWithText(it)
                    .fetchSemanticsNodes()
                    .isNotEmpty()
            }
        }
        show(mixed())
        assertEquals(emptyList<String>(), buttons(mixed()))
        assertEquals(listOf("Available Only"), buttons(mixed("Lowlight")))
        assertEquals(listOf("Show All"), buttons(mixed().copy(availableOnly = true)))
        assertEquals(emptyList<String>(), buttons(stateOf(emptyList()).copy(availableOnly = true)))
        tv.text("Nothing here yet. Add finds movies and shows to put here.").assertExists()
        tv.text("WATCHLIST · 0 TITLES").assertExists()
    }
}
