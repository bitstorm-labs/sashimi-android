package dev.bitstorm.sashimi.ui.tv.search

import android.app.Application
import android.view.KeyEvent
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DEL
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import android.view.KeyEvent.KEYCODE_ENTER
import android.view.KeyEvent.KEYCODE_M
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import dev.bitstorm.sashimi.core.home.SideMenuItem
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.seerr.SeerrBadge
import dev.bitstorm.sashimi.core.seerr.SeerrMediaKind
import dev.bitstorm.sashimi.core.seerr.SeerrSearchItem
import dev.bitstorm.sashimi.core.seerr.SeerrSearchResult
import dev.bitstorm.sashimi.ui.nav.DetailRoute
import dev.bitstorm.sashimi.ui.nav.HomeRoute
import dev.bitstorm.sashimi.ui.nav.SeerrTitleRoute
import dev.bitstorm.sashimi.ui.search.SearchUiState
import dev.bitstorm.sashimi.ui.tv.TvComposeRule
import dev.bitstorm.sashimi.ui.tv.focus.TvMenuRow
import dev.bitstorm.sashimi.ui.tv.shell.TvAccount
import dev.bitstorm.sashimi.ui.tv.shell.TvComingSoon
import dev.bitstorm.sashimi.ui.tv.shell.TvSections
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Search beside the side menu, with a remote. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w960dp-h540dp-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvSearchTest {
    @get:Rule
    val tv = TvComposeRule()

    private var state by mutableStateOf(SearchUiState())
    private var recent by mutableStateOf(listOf("lantern", "marrow bay"))
    private var retries = 0
    private var hasSearchedElsewhere by mutableStateOf(true)
    private var elsewhere by mutableStateOf<TvResultRow?>(null)

    private fun title(
        name: String,
        type: ItemType = ItemType.MOVIE,
    ) = BaseItemDto(id = name, name = name, type = type, communityRating = 7.1)

    private val found =
        listOf(title("Kettle", ItemType.SERIES), title("Tin Moon Mile"), title("Moss and Iron"), title("Outer Post", ItemType.SERIES))

    private fun missing(
        name: String,
        badge: SeerrBadge = SeerrBadge.REQUEST,
    ) = SeerrSearchItem(
        SeerrSearchResult(tmdbId = name.hashCode(), kind = SeerrMediaKind.MOVIE, title = name, posterPath = null),
        badge,
    )

    /** Seerr answers after the library. */
    private fun answerElsewhere(vararg items: SeerrSearchItem) {
        elsewhere = tvElsewhereRow("Not in your library · from Seerr", items.toList())
        tv.compose.waitForIdle()
    }

    private fun show() =
        tv.show {
            TvSections(listOf(SideMenuItem.Home, SideMenuItem.Settings), TvAccount("Alice", emptyList(), null, {}, {})) { nav ->
                NavHost(nav, HomeRoute) {
                    composable<HomeRoute> {
                        TvSearch(
                            state,
                            recent,
                            TvSearchActions(
                                // As the view model does: the last answer stays until the next one.
                                onEdit = { edit ->
                                    state =
                                        state.copy(searchText = edit(state.searchText), isSearching = false, error = null)
                                },
                                onClearRecent = { recent = emptyList() },
                                onRetry = {
                                    retries++
                                    state = state.copy(isSearching = true, error = null)
                                },
                                onOpen = { nav.navigate(DetailRoute(it.id)) },
                                onOpenElsewhere = {
                                    nav.navigate(SeerrTitleRoute(it.kind.wire, it.tmdbId, it.title, it.posterPath))
                                },
                                menuRows = { listOf(TvMenuRow("Mark as Watched") {}) },
                            ),
                            elsewhere,
                            hasSearchedElsewhere,
                        )
                    }
                    composable<DetailRoute> { TvComingSoon("Title page") }
                    composable<SeerrTitleRoute> { TvComingSoon("Request page") }
                }
            }
        }

    private fun answer(
        results: List<BaseItemDto> = found,
        error: String? = null,
    ) {
        state = state.copy(isSearching = false, results = results, error = error, answeredQuery = state.searchText)
        tv.compose.waitForIdle()
    }

    private fun assertFocused(name: String) = assertTrue("$name should have focus, not ${tv.focusedWords()}", name in tv.focusedWords())

    @Test
    fun `typing keeps focus on the keyboard, whatever the results do`() {
        show()
        assertEquals("A", tv.focusedText())
        tv.press(KEYCODE_DPAD_DOWN, times = 2)
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_RIGHT, times = 2)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("mo", state.searchText)
        answer()
        assertEquals("O", tv.focusedText())
        tv.text("4 results for “MO”").assertExists()
        tv.press(KEYCODE_DPAD_CENTER)
        answer(results = emptyList())
        assertEquals("O", tv.focusedText())
        tv.text("No results found for “MOO”").assertExists()
    }

    @Test
    fun `Space and Delete, and holding Delete clears it`() {
        show()
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_DOWN, times = 7)
        assertEquals("Space", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER, times = 2)
        assertEquals("a ", state.searchText)
        tv.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Delete", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("a", state.searchText)
        state = SearchUiState(searchText = "lantern")
        tv.hold(KEYCODE_DPAD_CENTER)
        tv.release(KEYCODE_DPAD_CENTER)
        assertEquals("", state.searchText)
    }

    @Test
    fun `a real keyboard types too, and its Enter is OK`() {
        show()
        tv.press(KEYCODE_M)
        assertEquals("m", state.searchText)
        tv.press(KEYCODE_ENTER)
        assertEquals("the focused key", "ma", state.searchText)
        tv.press(KEYCODE_DEL, times = 3)
        assertEquals("", state.searchText)
    }

    @Test
    fun `Right reaches the results by kind, and Back from a title returns to it`() {
        show()
        tv.press(KEYCODE_DPAD_RIGHT, times = 5)
        tv.press(KEYCODE_DPAD_CENTER)
        answer()
        tv.press(KEYCODE_DPAD_RIGHT)
        assertFocused("Tin Moon Mile")
        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("Kettle")
        tv.press(KEYCODE_DPAD_RIGHT)
        assertFocused("Outer Post")
        assertTrue(tv.focusIsOnScreen())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("Title page: coming soon", tv.focusedText())
        tv.press(KEYCODE_BACK)
        assertFocused("Outer Post")
        tv.press(KEYCODE_DPAD_LEFT, times = 2)
        assertEquals("the key it left", "F", tv.focusedText())
    }

    @Test
    fun `the side menu and back returns to the same key`() {
        show()
        tv.press(KEYCODE_DPAD_DOWN, times = 3)
        assertEquals("S", tv.focusedText())
        tv.press(KEYCODE_DPAD_LEFT)
        assertEquals("Home", tv.focusedText())
        tv.press(KEYCODE_DPAD_RIGHT)
        assertEquals("S", tv.focusedText())
    }

    @Test
    fun `a recent search runs and goes on to what it found`() {
        show()
        tv.press(KEYCODE_DPAD_DOWN, times = 8)
        assertFocused("lantern")
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("lantern", state.searchText)
        assertTrue("something has focus while it searches", tv.hasFocus())
        answer()
        assertFocused("Tin Moon Mile")
    }

    @Test
    fun `moving on while a recent search runs keeps focus where the viewer went`() {
        show()
        tv.press(KEYCODE_DPAD_DOWN, times = 8)
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_UP)
        val key = tv.focusedText()
        answer()
        assertEquals(key, tv.focusedText())
    }

    @Test
    fun `Clear empties the recent searches and focus stays on the keyboard`() {
        show()
        tv.press(KEYCODE_DPAD_DOWN, times = 7)
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_DOWN)
        assertEquals("Clear", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(emptyList<String>(), recent)
        assertEquals("Delete", tv.focusedText())
    }

    @Test
    fun `a search the server doesn't answer offers Try Again`() {
        show()
        tv.press(KEYCODE_DPAD_RIGHT, times = 5)
        tv.press(KEYCODE_DPAD_CENTER)
        answer(results = emptyList(), error = "Couldn't reach your server.")
        tv.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Try Again", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(1, retries)
        assertEquals("the button went away", "F", tv.focusedText())
        answer()
        assertEquals("F", tv.focusedText())
    }

    @Test
    fun `a refresh that fails while the viewer is on a poster sends focus to the keyboard`() {
        show()
        tv.press(KEYCODE_DPAD_CENTER)
        answer()
        tv.press(KEYCODE_DPAD_RIGHT, times = 6)
        assertFocused("Tin Moon Mile")
        answer(results = emptyList(), error = "Couldn't reach your server.")
        assertEquals("F", tv.focusedText())
    }

    @Test
    fun `typing on a real keyboard while on a poster sends focus to the keyboard when the posters change`() {
        show()
        tv.press(KEYCODE_DPAD_CENTER)
        answer()
        tv.press(KEYCODE_DPAD_RIGHT, times = 6)
        assertFocused("Tin Moon Mile")
        tv.press(KEYCODE_M)
        assertEquals("am", state.searchText)
        assertEquals("the key it left", "F", tv.focusedText())
        answer(results = listOf(title("Amber")))
        assertEquals("F", tv.focusedText())
    }

    @Test
    fun `nothing is said about a search before it is answered`() {
        show()
        tv.press(KEYCODE_DPAD_CENTER)
        tv.compose.onAllNodesWithText("No results found", substring = true).assertCountEquals(0)
        answer()
        tv.text("4 results for “A”").assertExists()
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("aa", state.searchText)
        // The posters are still the last search's, and say so.
        tv.text("4 results for “A”").assertExists()
        answer(results = emptyList())
        tv.text("No results found for “AA”").assertExists()
    }

    @Test
    fun `another search's results start at the top again`() {
        show()
        tv.press(KEYCODE_DPAD_RIGHT, times = 5)
        tv.press(KEYCODE_DPAD_CENTER)
        answer()
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_RIGHT)
        assertFocused("Outer Post")
        tv.press(KEYCODE_DPAD_LEFT, times = 2)
        tv.press(KEYCODE_DPAD_CENTER)
        answer()
        tv.press(KEYCODE_DPAD_RIGHT)
        assertFocused("Tin Moon Mile")
        assertTrue(tv.focusIsOnScreen())
    }

    @Test
    fun `two keys in one frame both count`() {
        show()
        tv.compose.runOnUiThread {
            repeat(2) {
                tv.compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KEYCODE_M))
                tv.compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KEYCODE_M))
                tv.compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KEYCODE_DPAD_CENTER))
                tv.compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KEYCODE_DPAD_CENTER))
            }
        }
        tv.compose.waitForIdle()
        assertEquals("mama", state.searchText)
    }

    @Test
    fun `what the library doesn't have is under what it has, and opens its request page`() {
        show()
        tv.press(KEYCODE_DPAD_RIGHT, times = 5)
        tv.press(KEYCODE_DPAD_CENTER)
        answer()
        tv.press(KEYCODE_DPAD_RIGHT)
        assertFocused("Tin Moon Mile")
        answerElsewhere(missing("Morrow Street"), missing("Mole Atlas", SeerrBadge.COMING))
        assertFocused("Tin Moon Mile")
        tv.press(KEYCODE_DPAD_DOWN, times = 2)
        assertFocused("Morrow Street")
        assertFocused("Request")
        tv.press(KEYCODE_DPAD_RIGHT)
        assertFocused("Mole Atlas")
        assertFocused("Coming")
        assertTrue(tv.focusIsOnScreen())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("Request page: coming soon", tv.focusedText())
        tv.press(KEYCODE_BACK)
        assertFocused("Mole Atlas")
    }

    @Test
    fun `with nothing in the library, what could be requested is there alone`() {
        show()
        tv.press(KEYCODE_DPAD_RIGHT, times = 5)
        tv.press(KEYCODE_DPAD_CENTER)
        hasSearchedElsewhere = false
        answer(results = emptyList())
        tv.text("Nothing in your library for “F”").assertExists()
        tv.compose.onAllNodesWithText("No results found", substring = true).assertCountEquals(0)
        hasSearchedElsewhere = true
        tv.compose.waitForIdle()
        tv.text("No results found for “F”").assertExists()
        answerElsewhere(missing("Morrow Street"))
        assertEquals("F", tv.focusedText())
        tv.text("Nothing in your library for “F”").assertExists()
        tv.compose.onAllNodesWithText("No results found", substring = true).assertCountEquals(0)
        tv.press(KEYCODE_DPAD_RIGHT)
        assertFocused("Morrow Street")
        // Requested on another device, say, and on the server by now.
        answerElsewhere()
        assertEquals("on a key of the keyboard", 1, tv.focusedText().length)
    }

    @Test
    fun `a recent search that only finds something to request goes on to it`() {
        show()
        tv.press(KEYCODE_DPAD_DOWN, times = 8)
        tv.press(KEYCODE_DPAD_CENTER)
        answer(results = emptyList())
        answerElsewhere(missing("The Lantern Bearers"))
        assertFocused("The Lantern Bearers")
    }

    @Test
    fun screenshots() {
        show()
        tv.press(KEYCODE_DPAD_DOWN, times = 8)
        tv.screenshot("search-recent")
        state = SearchUiState(searchText = "mo", answeredQuery = "mo")
        tv.press(KEYCODE_DPAD_UP)
        answer()
        tv.press(KEYCODE_DPAD_UP, times = 5)
        tv.screenshot("search")
        answer(results = found.filter { it.type == ItemType.MOVIE })
        answerElsewhere(
            missing("The Monday Mapmaker"),
            missing("Morrow Street", SeerrBadge.PENDING),
            missing("Mole Atlas", SeerrBadge.COMING),
            missing("Moth and Lantern"),
        )
        tv.screenshot("search-elsewhere")
        tv.press(KEYCODE_DPAD_RIGHT, times = 6)
        tv.press(KEYCODE_DPAD_DOWN)
        tv.screenshot("search-elsewhere-focused")
    }
}
