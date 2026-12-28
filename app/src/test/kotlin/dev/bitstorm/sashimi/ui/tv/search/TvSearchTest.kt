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
import dev.bitstorm.sashimi.core.person.ServerMediaGroup
import dev.bitstorm.sashimi.core.person.ServerMediaResult
import dev.bitstorm.sashimi.core.seerr.SeerrBadge
import dev.bitstorm.sashimi.core.seerr.SeerrMediaKind
import dev.bitstorm.sashimi.core.seerr.SeerrSearchItem
import dev.bitstorm.sashimi.core.seerr.SeerrSearchResult
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.ui.nav.DetailRoute
import dev.bitstorm.sashimi.ui.nav.HomeRoute
import dev.bitstorm.sashimi.ui.nav.SeerrTitleRoute
import dev.bitstorm.sashimi.ui.search.SearchUiState
import dev.bitstorm.sashimi.ui.tv.TvComposeRule
import dev.bitstorm.sashimi.ui.tv.focus.TvMenuRow
import dev.bitstorm.sashimi.ui.tv.shell.TvAccount
import dev.bitstorm.sashimi.ui.tv.shell.TvComingSoon
import dev.bitstorm.sashimi.ui.tv.shell.TvSections
import dev.bitstorm.sashimi.ui.util.UiText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
                                onOpen = {
                                    opened += it.id
                                    nav.navigate(DetailRoute(it.item.id, serverId = it.serverId))
                                },
                                onOpenElsewhere = {
                                    nav.navigate(SeerrTitleRoute(it))
                                },
                                menuRows = { listOf(TvMenuRow("Mark as Watched") {}) },
                            ),
                            servers,
                            elsewhere = elsewhere,
                            hasSearchedElsewhere = hasSearchedElsewhere,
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
        state =
            state.copy(
                isSearching = false,
                titles =
                    results.map {
                        it on listOf(house)
                    },
                error = error?.let(UiText::Raw),
                answeredQuery = state.searchText,
                activeServerId = "a",
            )
        tv.compose.waitForIdle()
    }

    private val house = ServerConfig(id = "a", name = "Fable House", url = "http://a.test", username = "Alice", userId = "1")
    private val den = ServerConfig(id = "b", name = "Den", url = "http://b.test", username = "Alice", userId = "2")
    private val cabin = ServerConfig(id = "c", name = "Lake Cabin", url = "http://c.test", username = "Alice", userId = "3")
    private val servers = listOf(house, den, cabin)
    private val opened = mutableListOf<String>()

    private infix fun BaseItemDto.on(servers: List<ServerConfig>) =
        ServerMediaGroup(id, servers.map { ServerMediaResult(copy(id = "$id on ${it.id}"), it.id, it.name) })

    /** Answers from several servers, [house] being the active one. */
    private fun answer(
        vararg titles: ServerMediaGroup,
        waiting: Int = 0,
        failed: Int = 0,
    ) {
        state =
            state.copy(
                titles = titles.toList(),
                severalServers = true,
                activeServerId = "a",
                answeredQuery = state.searchText,
                isSearching = waiting > 0,
                waitingServers = waiting,
                failedServers = failed,
            )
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
        assertTrue("${tv.announced()}", "Couldn't reach your server." in tv.announced())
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
        assertTrue("${tv.announced()}", "4 results for “A”" in tv.announced())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("aa", state.searchText)
        // The posters are still the last search's, and say so.
        tv.text("4 results for “A”").assertExists()
        answer(results = emptyList())
        tv.text("No results found for “AA”").assertExists()
        assertTrue("${tv.announced()}", "No results found for “AA”" in tv.announced())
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
    fun `a title to request that turns out to be on a server goes without taking the focus far`() {
        show()
        tv.press(KEYCODE_DPAD_RIGHT, times = 5)
        tv.press(KEYCODE_DPAD_CENTER)
        val here = title("Tin Moon Mile") on listOf(house)
        answer(here, waiting = 1)
        answerElsewhere(missing("Morrow Street"), missing("Mole Atlas"), missing("Moth and Lantern"))
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_RIGHT)
        assertFocused("Mole Atlas")

        // Another one goes: the focus stays.
        answer(here, title("Morrow Street") on listOf(den), waiting = 1)
        answerElsewhere(missing("Mole Atlas"), missing("Moth and Lantern"))
        assertFocused("Mole Atlas")
        // This one goes: the next one has it.
        answer(here, title("Morrow Street") on listOf(den), title("Mole Atlas") on listOf(cabin))
        answerElsewhere(missing("Moth and Lantern"))
        assertFocused("Moth and Lantern")
        // The last one goes, and its row with it.
        answerElsewhere()
        assertFocused("Tin Moon Mile")
        assertTrue(tv.focusIsOnScreen())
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
    fun `a title says where it is when that isn't here, and one on several servers asks which`() {
        show()
        tv.press(KEYCODE_DPAD_RIGHT, times = 5)
        tv.press(KEYCODE_DPAD_CENTER)
        answer(title("Tin Moon Mile") on listOf(house), title("Moss and Iron") on listOf(house, den), title("Slow Moth") on listOf(cabin))
        tv.press(KEYCODE_DPAD_RIGHT)
        assertFocused("Tin Moon Mile")
        assertFalse("it is where the viewer is", "Fable House" in tv.focusedWords())
        tv.press(KEYCODE_DPAD_RIGHT)
        assertTrue("${tv.focusedWords()}", "2 servers" in tv.focusedWords())
        tv.press(KEYCODE_DPAD_CENTER)
        tv.text("Choose a Server").assertExists()
        assertEquals("Fable House", tv.focusedText())
        tv.press(KEYCODE_BACK)
        assertFocused("Moss and Iron")
        assertEquals(emptyList<String>(), opened)
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("the copy on the server chosen", listOf("b:Moss and Iron on b"), opened)
        tv.press(KEYCODE_BACK)
        tv.compose.onAllNodesWithText("Choose a Server").assertCountEquals(0)
        assertFocused("Moss and Iron")

        tv.press(KEYCODE_DPAD_RIGHT)
        assertTrue("${tv.focusedWords()}", "Lake Cabin" in tv.focusedWords())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("one server is no choice", "c:Slow Moth on c", opened.last())
    }

    @Test
    fun `a title that isn't here has no menu, which would act on this server`() {
        show()
        tv.press(KEYCODE_DPAD_RIGHT, times = 5)
        tv.press(KEYCODE_DPAD_CENTER)
        answer(title("Tin Moon Mile") on listOf(house), title("Slow Moth") on listOf(cabin))
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.hold(KEYCODE_DPAD_CENTER)
        tv.text("Mark as Watched").assertExists()
        tv.release(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_BACK)
        tv.press(KEYCODE_DPAD_RIGHT)
        assertFocused("Slow Moth")
        tv.hold(KEYCODE_DPAD_CENTER)
        tv.compose.onAllNodesWithText("Mark as Watched").assertCountEquals(0)
    }

    @Test
    fun `titles that come in late don't move the focus, and it says who is missing`() {
        show()
        tv.press(KEYCODE_DPAD_DOWN, times = 8)
        tv.press(KEYCODE_DPAD_CENTER)
        val first = title("Marrow Bay Radio", ItemType.SERIES) on listOf(house)
        answer(first, waiting = 1)
        tv.text("1 result for “LANTERN” · 1 server hasn't answered yet").assertExists()
        // A recent search goes on to what it found without waiting for the last server.
        assertFocused("Marrow Bay Radio")
        answer(first, title("Moth") on listOf(den), title("Moor and Tide", ItemType.SERIES) on listOf(den))
        assertFocused("Marrow Bay Radio")
        assertTrue(tv.focusIsOnScreen())
        tv.press(KEYCODE_DPAD_UP)
        assertFocused("Moth")
        answer(first, failed = 1)
        tv.text("1 result for “LANTERN”\n1 server couldn't be reached, so this list may be incomplete.").assertExists()
        answer(failed = 2)
        tv.text("No results found for “LANTERN”\n2 servers couldn't be reached, so this list may be incomplete.").assertExists()
    }

    @Test
    fun `screenshots of several servers`() {
        show()
        state = SearchUiState(searchText = "mo", answeredQuery = "mo")
        tv.press(KEYCODE_DPAD_RIGHT, times = 2)
        val titles =
            arrayOf(
                title("Tin Moon Mile") on listOf(house),
                title("Moss and Iron") on listOf(house, den),
                title("Morning Static") on listOf(den),
                title("Slow Moth") on listOf(cabin),
                title("Marrow Bay Radio", ItemType.SERIES) on servers,
                title("Moor & Tide", ItemType.SERIES) on listOf(den),
            )
        answer(titles[0], titles[1].primary.item on listOf(house), titles[4], waiting = 1)
        tv.screenshot("search-waiting")
        answer(*titles.filter { it != titles[3] }.toTypedArray(), failed = 1)
        tv.screenshot("search-missing")
        answer(*titles)
        tv.press(KEYCODE_DPAD_RIGHT, times = 5)
        tv.screenshot("search-servers")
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
