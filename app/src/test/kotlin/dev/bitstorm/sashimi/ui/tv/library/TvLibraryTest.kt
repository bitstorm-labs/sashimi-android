package dev.bitstorm.sashimi.ui.tv.library

import android.app.Application
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import dev.bitstorm.sashimi.core.browse.LibraryFilter
import dev.bitstorm.sashimi.core.browse.LibraryGrouping
import dev.bitstorm.sashimi.core.browse.LibraryLook
import dev.bitstorm.sashimi.core.browse.LibraryPictureSize
import dev.bitstorm.sashimi.core.browse.LibrarySort
import dev.bitstorm.sashimi.core.browse.LibraryViewMode
import dev.bitstorm.sashimi.core.browse.SortDirection
import dev.bitstorm.sashimi.core.home.SideMenuItem
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.model.MediaStream
import dev.bitstorm.sashimi.core.model.UserItemDataDto
import dev.bitstorm.sashimi.core.network.ServerFailure
import dev.bitstorm.sashimi.core.server.ServerCapabilities
import dev.bitstorm.sashimi.english
import dev.bitstorm.sashimi.ui.library.LibraryBrowseUiState
import dev.bitstorm.sashimi.ui.library.filterLabel
import dev.bitstorm.sashimi.ui.library.labelRes
import dev.bitstorm.sashimi.ui.library.title
import dev.bitstorm.sashimi.ui.nav.DetailRoute
import dev.bitstorm.sashimi.ui.nav.HomeRoute
import dev.bitstorm.sashimi.ui.tv.TvComposeRule
import dev.bitstorm.sashimi.ui.tv.focus.TvMenuRow
import dev.bitstorm.sashimi.ui.tv.shell.TvAccount
import dev.bitstorm.sashimi.ui.tv.shell.TvComingSoon
import dev.bitstorm.sashimi.ui.tv.shell.TvSections
import dev.bitstorm.sashimi.ui.util.uiText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A library beside the side menu, with a remote. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w960dp-h540dp-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvLibraryTest {
    @get:Rule
    val tv = TvComposeRule()

    private val done = mutableListOf<String>()

    /** Four titles to a letter: "Aa", "Ab", "Ac", "Ad", "Ba" and so on. */
    private val films =
        ('A'..'Z').flatMap { letter -> listOf('a', 'b', 'c', 'd').map { "$letter$it" } }.mapIndexed { index, name ->
            BaseItemDto(
                id = name,
                name = name,
                type = ItemType.MOVIE,
                communityRating = 7.1,
                mediaStreams = listOf(MediaStream(type = "Video", width = 3840, height = 2160)),
                userData = UserItemDataDto(played = index % 7 == 3),
            )
        }

    private var state by mutableStateOf(LibraryBrowseUiState())
    private val loaded =
        LibraryBrowseUiState(isLoading = false, items = films, totalCount = films.size, genres = listOf("Drama", "Mystery"))

    private fun show(state: LibraryBrowseUiState = loaded) {
        this.state = state
        tv.show {
            // In Home's place, so that the menu has something to stand beside.
            TvSections(listOf(SideMenuItem.Home, SideMenuItem.Settings), TvAccount("Alice", emptyList(), null, {}, {})) { nav ->
                NavHost(nav, HomeRoute) {
                    composable<HomeRoute> { TvLibrary(this@TvLibraryTest.state, "Movies", actions { nav.navigate(DetailRoute(it.id)) }) }
                    composable<DetailRoute> { TvComingSoon("Title page") }
                }
            }
        }
    }

    private fun actions(onOpen: (BaseItemDto) -> Unit) =
        TvLibraryActions(
            onSort = {
                done += "sort ${uiText(it.labelRes).english()}"
                state = LibraryBrowseUiState(sort = it)
            },
            onToggleDirection = { done += "toggle" },
            onFilter = {
                done += "filter ${uiText(it.labelRes).english()}"
                state = state.copy(filter = it, isLoading = true, items = emptyList())
            },
            onGenre = { done += "genre $it" },
            onLook = { state = state.copy(look = it) },
            onOpenGroup = { state = state.copy(openGroup = it) },
            onShuffle = { done += "shuffle" },
            onRetry = {
                done += "retry"
                state = state.copy(isLoading = true, failure = null)
            },
            onOpen = onOpen,
            indexForLetter = { letter ->
                // As the view model does: the page with that letter is loaded first.
                state = loaded
                films.indexOfFirst { it.name.first() == letter }.takeIf { it >= 0 }
            },
            menuRows = { listOf(TvMenuRow("Mark as Watched") { done += "watched ${it.name}" }) },
        )

    private fun assertFocused(name: String) = assertTrue("$name should have focus, not ${tv.focusedWords()}", name in tv.focusedWords())

    private fun idle() = tv.compose.waitForIdle()

    @Test
    fun `it starts on the first title once they load, and Up reaches the buttons`() {
        show(LibraryBrowseUiState())
        state = loaded
        idle()
        assertFocused("Aa")
        tv.press(KEYCODE_DPAD_UP)
        val seen = mutableListOf(tv.focusedText())
        repeat(4) {
            tv.press(KEYCODE_DPAD_RIGHT)
            seen += tv.focusedText()
        }
        assertEquals(listOf("Sort: Name", "Ascending", "Filter: All", "View: Poster", "Shuffle"), seen)
        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("Aa")
    }

    @Test
    fun `Up from any column lands on the sort button, not on Shuffle`() {
        show()
        for (column in 1..5) {
            tv.press(KEYCODE_DPAD_RIGHT, times = column)
            tv.press(KEYCODE_DPAD_UP)
            assertEquals("from column ${column + 1}", "Sort: Name", tv.focusedText())
            tv.press(KEYCODE_DPAD_DOWN)
            tv.press(KEYCODE_DPAD_LEFT, times = 5)
            // Past the first column is the side menu.
            if ("Aa" !in tv.focusedWords()) tv.press(KEYCODE_DPAD_RIGHT)
        }
    }

    @Test
    fun `the side menu and back returns to the same title`() {
        show()
        tv.press(KEYCODE_DPAD_DOWN, times = 4)
        assertFocused("Ga")
        tv.press(KEYCODE_DPAD_LEFT)
        assertEquals("Home", tv.focusedText())
        tv.press(KEYCODE_DPAD_RIGHT)
        assertFocused("Ga")
    }

    @Test
    fun `Back from a title returns to its poster`() {
        show()
        tv.press(KEYCODE_DPAD_DOWN, times = 3)
        tv.press(KEYCODE_DPAD_RIGHT, times = 2)
        assertFocused("Fa")
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("Title page: coming soon", tv.focusedText())
        tv.press(KEYCODE_BACK)
        assertFocused("Fa")
        assertTrue(tv.focusIsOnScreen())
    }

    @Test
    fun `Right reaches the letters at the viewer's own, and OK jumps to a letter's first title`() {
        show()
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_RIGHT, times = 5)
        assertFocused("Cd")
        tv.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Letter C", tv.focusedText())
        tv.press(KEYCODE_DPAD_DOWN, times = 10)
        assertEquals("Letter M", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        assertFocused("Ma")
        assertTrue(tv.focusIsOnScreen())
    }

    @Test
    fun `a letter whose title is already on screen takes focus there too`() {
        show()
        tv.press(KEYCODE_DPAD_RIGHT, times = 6)
        assertEquals("Letter B", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        assertFocused("Ba")
    }

    @Test
    fun `Back and Left leave the letters for the same title, and the ends stop`() {
        show()
        tv.press(KEYCODE_DPAD_RIGHT, times = 6)
        for (key in listOf(KEYCODE_BACK, KEYCODE_DPAD_LEFT)) {
            assertEquals("Letter B", tv.focusedText())
            tv.press(KEYCODE_DPAD_UP, times = 5)
            assertEquals("Numbers and symbols", tv.focusedText())
            tv.press(key)
            assertFocused("Bb")
            tv.press(KEYCODE_DPAD_RIGHT)
        }
        assertEquals(emptyList<String>(), done)
    }

    @Test
    fun `picking a sort keeps focus on its button while the titles load again`() {
        show()
        tv.press(KEYCODE_DPAD_UP)
        assertEquals("Sort: Name", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("Name", tv.focusedText())
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("sort Date Added"), done)
        assertEquals("Sort: Date Added", tv.focusedText())
        state = loaded.copy(sort = LibrarySort.DATE_ADDED)
        idle()
        assertEquals("Sort: Date Added", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_BACK)
        assertEquals("Sort: Date Added", tv.focusedText())
    }

    @Test
    fun `a filter with no matches can be cleared, and focus ends on the titles`() {
        show(loaded.copy(items = emptyList(), totalCount = 0, filter = LibraryFilter.FAVORITES, genre = "Drama"))
        tv.text("Nothing matches the Favorites + Drama filter.").assertExists()
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_DOWN)
        assertEquals("Clear Filter", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("filter All", "genre null"), done)
        assertTrue("something has focus while it loads", tv.hasFocus())
        state = loaded
        idle()
        assertFocused("Aa")
    }

    private val unreachable = loaded.copy(items = emptyList(), totalCount = 0, failure = ServerFailure.UNREACHABLE)

    @Test
    fun `a library that can't be reached says so, with the focus on Try Again until it answers`() {
        show(LibraryBrowseUiState())
        state = unreachable
        idle()
        assertEquals("Try Again", tv.focusedText())
        assertTrue("${tv.announced()}", tv.announced().any { it.startsWith("Can't reach your server. Check that") })
        tv.screenshot("library-unreachable")
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("Trying…", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("once is enough", listOf("retry"), done)
        state = unreachable
        idle()
        assertEquals("Try Again", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        state = loaded
        idle()
        assertFocused("Aa")
    }

    @Test
    fun `an open menu keeps the focus when the library fails or loads behind it`() {
        for (answer in listOf(unreachable, loaded)) {
            show()
            tv.press(KEYCODE_DPAD_LEFT)
            assertEquals("Home", tv.focusedText())
            state = LibraryBrowseUiState()
            idle()
            tv.press(KEYCODE_DPAD_RIGHT)
            assertEquals("Sort: Name", tv.focusedText())
            tv.press(KEYCODE_DPAD_CENTER)
            val choice = tv.focusedText()
            assertNotEquals("the menu is open", "Sort: Name", choice)
            state = answer
            idle()
            assertEquals(choice, tv.focusedText())
            tv.press(KEYCODE_BACK)
            assertEquals("Sort: Name", tv.focusedText())
        }
    }

    @Test
    fun `a server without favorites has no filter for them`() {
        show(loaded.copy(filterOptions = LibraryFilter.optionsFor(ServerCapabilities.PLEX)))
        tv.press(KEYCODE_DPAD_UP)
        tv.press(KEYCODE_DPAD_RIGHT, times = 2)
        assertEquals("Filter: All", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        tv.compose.onAllNodesWithText("Watched").assertCountEquals(1)
        tv.compose.onAllNodesWithText("Favorites").assertCountEquals(0)
    }

    @Test
    fun `an answer without titles to show leaves the focus on a button`() {
        show(unreachable)
        tv.press(KEYCODE_DPAD_CENTER)
        state = loaded.copy(items = emptyList(), totalCount = 0, filter = LibraryFilter.FAVORITES)
        idle()
        assertEquals("Filter: Favorites", tv.focusedText())
    }

    @Test
    fun `groups that are still loading leave the focus on a button, and take it when they are there`() {
        val grouped = loaded.copy(look = LibraryLook(grouping = LibraryGrouping.DECADE))
        show(grouped.copy(items = emptyList(), totalCount = 0, failure = ServerFailure.UNREACHABLE))
        tv.press(KEYCODE_DPAD_CENTER)
        state = grouped.copy(items = films.take(6), isLoading = true)
        idle()
        assertEquals("Filter: All", tv.focusedText())
        state = grouped
        idle()
        assertTrue(tv.focusedText(), "title" in tv.focusedWords().joinToString(" "))
    }

    @Test
    fun `from the side menu, a library that can't be reached is entered at Try Again`() {
        show(unreachable)
        tv.press(KEYCODE_DPAD_LEFT)
        assertEquals("Sort: Name", tv.focusedText())
        tv.press(KEYCODE_DPAD_LEFT)
        assertEquals("Home", tv.focusedText())
        tv.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Try Again", tv.focusedText())
        tv.press(KEYCODE_DPAD_UP)
        assertEquals("the buttons stay in reach", "Sort: Name", tv.focusedText())
        tv.press(KEYCODE_DPAD_DOWN)
        assertEquals("Try Again", tv.focusedText())
    }

    @Test
    fun `an empty library, and one that a filter leaves empty, are read out`() {
        show(loaded.copy(items = emptyList(), totalCount = 0))
        assertEquals(listOf("This library is empty."), tv.announced())
        state = loaded.copy(items = emptyList(), totalCount = 0, filter = LibraryFilter.FAVORITES)
        idle()
        assertEquals(listOf("Nothing matches the Favorites filter."), tv.announced())
    }

    @Test
    fun `a library that fails to load offers Try Again, also when only the rest failed`() {
        show(unreachable)
        assertEquals("Try Again", tv.focusedText())
        state = loaded.copy(items = films.take(6), failure = ServerFailure.UNREACHABLE)
        idle()
        tv.press(KEYCODE_DPAD_DOWN, times = 2)
        assertEquals("Try Again", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("retry"), done)
        assertFocused("Aa")
        state = loaded
        idle()
        assertFocused("Aa")
    }

    @Test
    fun `a letter further on than what has loaded is reached once it has`() {
        show(loaded.copy(items = films.take(30), isLoading = true))
        tv.press(KEYCODE_DPAD_RIGHT, times = 6)
        tv.press(KEYCODE_DPAD_DOWN, times = 18)
        assertEquals("Letter T", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        assertFocused("Ta")
        assertTrue(tv.focusIsOnScreen())
    }

    @Test
    fun `deleting the only title moves focus to the filter`() {
        show(loaded.copy(items = films.take(1), totalCount = 1, filter = LibraryFilter.FAVORITES))
        assertFocused("Aa")
        state = state.copy(items = emptyList(), totalCount = 0)
        idle()
        assertEquals("Filter: Favorites", tv.focusedText())
    }

    @Test
    fun `holding OK opens the menu and choosing returns to the poster`() {
        show()
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.hold(KEYCODE_DPAD_CENTER)
        tv.release(KEYCODE_DPAD_CENTER)
        assertEquals("Mark as Watched", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("watched Ab"), done)
        assertFocused("Ab")
    }

    @Test
    fun `a title that a refresh moves stays in view with focus`() {
        show()
        tv.press(KEYCODE_DPAD_DOWN, times = 6)
        val name = films[36].name
        assertFocused(name)
        state = loaded.copy(items = listOf(films[36]) + films.filterNot { it.name == name })
        idle()
        assertFocused(name)
        assertTrue(tv.focusIsOnScreen())
    }

    /** From a title to the View button's menu. */
    private fun openViewMenu() {
        tv.press(KEYCODE_DPAD_UP)
        while (tv.focusedText()?.startsWith("Sort") != true) tv.press(KEYCODE_DPAD_UP)
        while (tv.focusedText()?.startsWith("View") != true) tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_CENTER)
    }

    private fun choose(label: String) {
        while (tv.focusedText() != label) tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_CENTER)
    }

    @Test
    fun `another layout keeps the title the viewer was on, and in view`() {
        for (look in LibraryViewMode.entries.map { LibraryLook(it) } + LibraryLook(size = LibraryPictureSize.LARGE)) {
            show(loaded.copy(look = LibraryLook(size = LibraryPictureSize.SMALL)))
            tv.press(KEYCODE_DPAD_DOWN, times = 4)
            tv.press(KEYCODE_DPAD_RIGHT, times = 7)
            assertFocused("Jd")
            state = state.copy(look = look)
            idle()
            assertFocused("Jd")
            assertTrue("$look", tv.focusIsOnScreen())
        }
    }

    @Test
    fun `the View menu ends on its button, and offers sizes for pictures only`() {
        show()
        openViewMenu()
        assertEquals("Poster", tv.focusedText())
        choose("Large")
        assertEquals(LibraryLook(size = LibraryPictureSize.LARGE), state.look)
        assertEquals("View: Poster", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        choose("List")
        assertEquals("View: List", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        tv.text("Large").assertDoesNotExist()
    }

    @Test
    fun `in a list, Down goes title by title, Right to the letters, and holding OK opens the menu`() {
        show(loaded.copy(look = LibraryLook(LibraryViewMode.LIST)))
        tv.press(KEYCODE_DPAD_DOWN, times = 5)
        assertFocused("Bb")
        tv.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Letter B", tv.focusedText())
        tv.press(KEYCODE_DPAD_LEFT)
        assertFocused("Bb")
        tv.hold(KEYCODE_DPAD_CENTER)
        tv.release(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("watched Bb"), done)
        assertFocused("Bb")
    }

    private val decades =
        loaded.copy(
            items = films.mapIndexed { index, film -> film.copy(productionYear = 2029 - 10 * (index % 10)) },
            look = LibraryLook(grouping = LibraryGrouping.DECADE),
        )

    @Test
    fun `OK opens a group on its first title, and Back returns to the group`() {
        for (mode in LibraryViewMode.entries) {
            show(decades.copy(look = decades.look.copy(mode = mode)))
            assertFocused("2020s")
            assertEquals("no letters over groups", 0, count("Letter M"))
            tv.press(if (mode.isRows) KEYCODE_DPAD_DOWN else KEYCODE_DPAD_RIGHT)
            assertFocused("2010s")
            tv.press(KEYCODE_DPAD_CENTER)
            assertFocused("Ab")
            tv.text("2010s").assertExists()
            tv.text("11 items").assertExists()
            assertEquals("it says which one opened", listOf("2010s"), tv.announced())
            tv.press(KEYCODE_BACK)
            assertFocused("2010s")
        }
    }

    @Test
    fun `Back from the buttons of an open group closes it too`() {
        show(decades)
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_UP)
        assertEquals("Sort: Name", tv.focusedText())
        tv.press(KEYCODE_BACK)
        assertTrue(state.showsGroups)
        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("2020s")
    }

    @Test
    fun `an open group whose last title went leaves the viewer among the groups`() {
        show(decades)
        tv.press(KEYCODE_DPAD_CENTER)
        // As the view model does.
        state = state.copy(items = state.items.filterNot { it.productionYear == 2029 }, openGroup = null)
        idle()
        assertFocused("2010s")
    }

    @Test
    fun `a group that closes leaves a viewer in the side menu there`() {
        val close =
            listOf(
                { tv.press(KEYCODE_BACK) },
                // What it held went with a filter.
                { state = state.copy(items = state.items.filterNot { it.productionYear == 2029 }, openGroup = null) },
            )
        for (act in close) {
            show(decades)
            tv.press(KEYCODE_DPAD_CENTER)
            tv.press(KEYCODE_DPAD_LEFT)
            assertEquals("Home", tv.focusedText())
            act()
            idle()
            assertTrue(state.showsGroups)
            assertEquals("Home", tv.focusedText())
            tv.press(KEYCODE_DPAD_RIGHT)
            assertFocused(
                state.groups
                    .first()
                    .title
                    .english(),
            )
        }
    }

    @Test
    fun `the groups wait for the last title, and then take focus`() {
        show(decades.copy(items = decades.items.take(30), isLoading = true))
        tv.text("2020s").assertDoesNotExist()
        state = decades
        idle()
        assertFocused("2020s")
    }

    @Test
    fun `the View menu reads out what a set of its choices is about`() {
        show()
        openViewMenu()
        val heard = mutableListOf(tv.focusedText())
        repeat(8) {
            tv.press(KEYCODE_DPAD_DOWN)
            heard += tv.focusedText()
        }
        assertEquals(
            listOf("Poster", "Thumbnails", "Info List", "List", "Size: Small", "Medium", "Large", "Group by: None", "Decade"),
            heard,
        )
    }

    @Test
    fun `a grouping is picked in the View menu`() {
        show(loaded.copy(look = LibraryLook(LibraryViewMode.LIST)))
        openViewMenu()
        choose("Studio")
        assertEquals("View: List, grouped by studio", tv.focusedText())
        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("No studio")
    }

    @Test
    fun `screenshots of the groups`() {
        show(decades)
        tv.screenshot("library-groups")
        state = state.copy(look = state.look.copy(mode = LibraryViewMode.THUMBNAILS))
        idle()
        tv.screenshot("library-groups-wide")
        state = state.copy(look = state.look.copy(mode = LibraryViewMode.INFO_LIST))
        idle()
        tv.screenshot("library-groups-rows")
        tv.press(KEYCODE_DPAD_CENTER)
        tv.screenshot("library-group-open")
        val genres =
            listOf("Action", "Adventure", "Animation", "Comedy", "Documentary", "Science Fiction", "TV Movie", "Action & Adventure")
        val items = films.mapIndexed { index, film -> film.copy(genres = listOf(genres[index % genres.size])) }
        state = loaded.copy(items = items, look = LibraryLook(size = LibraryPictureSize.SMALL, grouping = LibraryGrouping.GENRE))
        idle()
        tv.screenshot("library-groups-small")
    }

    @Test
    fun `the menu of a title is on screen in every layout`() {
        val looks = LibraryViewMode.entries.flatMap { mode -> LibraryPictureSize.entries.map { LibraryLook(mode, it) } }
        for (look in looks) {
            show(loaded.copy(look = look))
            // Along the first line, up to the letters.
            var title = tv.focusedWords()
            while (title.none { it.startsWith("Letter") }) {
                tv.hold(KEYCODE_DPAD_CENTER)
                tv.release(KEYCODE_DPAD_CENTER)
                assertTrue("$look, on $title: ${tv.focusedWords()}", tv.focusedText().startsWith("Mark as"))
                assertTrue("$look, on $title", tv.focusIsOnScreen())
                tv.press(KEYCODE_BACK)
                tv.press(KEYCODE_DPAD_RIGHT)
                title = tv.focusedWords()
            }
        }
    }

    @Test
    fun `the longest choices leave room for the number of titles`() {
        val longest = LibrarySort.entries.maxBy { uiText(it.labelRes).english().length }
        show(
            loaded.copy(
                totalCount = 12345,
                sort = longest,
                direction = SortDirection.DESCENDING,
                filter = LibraryFilter.UNWATCHED,
                genre = "Science Fiction",
                look = LibraryLook(LibraryViewMode.THUMBNAILS),
            ),
        )
        tv.screenshot("library-longest-choices")
        val shuffle =
            tv.compose
                .onNodeWithContentDescription("Shuffle")
                .fetchSemanticsNode()
                .boundsInRoot
        val count = tv.text("12345 items").fetchSemanticsNode().boundsInRoot
        assertTrue("$shuffle, $count", count.left > shuffle.right)
    }

    @Test
    fun `a row of the info list is read out with its facts and whether it was watched`() {
        val told =
            films.first().copy(
                productionYear = 2016,
                runTimeTicks = 116 * 600_000_000L,
                overview = "The tide has stopped coming in.",
                userData = UserItemDataDto(played = true),
            )
        show(loaded.copy(items = listOf(told), totalCount = 1, look = LibraryLook(LibraryViewMode.INFO_LIST)))
        assertEquals(
            listOf("Aa", "2016, 1 hour 56 minutes, rated 7.1", "The tide has stopped coming in.", "Watched"),
            tv.focusedSpeech(),
        )
    }

    @Test
    fun `the button says what is filtered`() {
        assertEquals("All", filterLabel(LibraryFilter.ALL, null).english())
        assertEquals("Drama", filterLabel(LibraryFilter.ALL, "Drama").english())
        assertEquals("Unwatched · Drama", filterLabel(LibraryFilter.UNWATCHED, "Drama").english())
    }

    @Test
    fun `Random has no direction, and a short library no letters`() {
        show(loaded.copy(sort = LibrarySort.RANDOM, direction = SortDirection.DESCENDING))
        assertEquals(0, count("Descending"))
        assertEquals(0, count("Letter M"))
        state = loaded.copy(items = films.take(20), totalCount = 20)
        idle()
        assertEquals(0, count("Letter M"))
    }

    private fun count(description: String) =
        tv.compose
            .onAllNodesWithContentDescription(description)
            .fetchSemanticsNodes()
            .size

    @Test
    fun `screenshots of the layouts`() {
        val told =
            films.mapIndexed { index, film ->
                film.copy(
                    productionYear = 1990 + index % 30,
                    runTimeTicks = (80L + index) * 600_000_000,
                    overview =
                        "A lighthouse keeper finds that the tide has stopped coming in, and that nobody else in the village has noticed. " +
                            "She writes to the harbour office, and the answer comes back in her own handwriting.",
                )
            }
        show(loaded.copy(items = told))
        for (look in listOf(
            LibraryLook(size = LibraryPictureSize.SMALL),
            LibraryLook(size = LibraryPictureSize.LARGE),
            LibraryLook(LibraryViewMode.THUMBNAILS),
            LibraryLook(LibraryViewMode.INFO_LIST),
            LibraryLook(LibraryViewMode.LIST),
        )) {
            state = state.copy(look = look)
            idle()
            tv.screenshot("library-${look.mode.wire}-${look.size.wire}")
        }
        state = state.copy(look = LibraryLook())
        openViewMenu()
        tv.screenshot("library-view-menu")
    }

    @Test
    fun screenshots() {
        show()
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.screenshot("library")
        tv.press(KEYCODE_DPAD_RIGHT, times = 5)
        tv.press(KEYCODE_DPAD_DOWN, times = 11)
        tv.screenshot("library-letter")
        tv.press(KEYCODE_BACK)
        tv.press(KEYCODE_DPAD_UP)
        while (tv.focusedText() != "Sort: Name") tv.press(KEYCODE_DPAD_LEFT)
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_DOWN)
        tv.screenshot("library-sort")
        tv.press(KEYCODE_BACK)
        tv.press(KEYCODE_DPAD_RIGHT, times = 2)
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_DOWN)
        tv.screenshot("library-filter")
    }
}
