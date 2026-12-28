package dev.bitstorm.sashimi.ui.tv.lists

import android.app.Application
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performTextReplacement
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import dev.bitstorm.sashimi.core.home.SideMenuItem
import dev.bitstorm.sashimi.core.lists.AddToListError
import dev.bitstorm.sashimi.core.lists.AddToListUiState
import dev.bitstorm.sashimi.core.lists.DisplayEntry
import dev.bitstorm.sashimi.core.lists.ListItem
import dev.bitstorm.sashimi.core.lists.ListSpotlight
import dev.bitstorm.sashimi.core.lists.PickerRow
import dev.bitstorm.sashimi.core.lists.SharedList
import dev.bitstorm.sashimi.core.lists.WatchlistRow
import dev.bitstorm.sashimi.core.lists.WatchlistView
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.model.UserItemDataDto
import dev.bitstorm.sashimi.core.network.ServerFailure
import dev.bitstorm.sashimi.ui.lists.ListDetailUiState
import dev.bitstorm.sashimi.ui.lists.ListsUiState
import dev.bitstorm.sashimi.ui.lists.WatchlistSlot
import dev.bitstorm.sashimi.ui.lists.onlyWhileShown
import dev.bitstorm.sashimi.ui.nav.DetailRoute
import dev.bitstorm.sashimi.ui.nav.HomeRoute
import dev.bitstorm.sashimi.ui.nav.ListDetailRoute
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
import java.io.IOException

/** Your lists, a list, and Add to List, with a remote. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w960dp-h540dp-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvListsTest {
    @get:Rule
    val tv = TvComposeRule()

    private val done = mutableListOf<String>()

    private val titles = listOf("Night Desk", "The Glass Orchard", "Salt and Thunder", "Eleven Lanterns", "Juniper Road", "Half Acre")

    private fun card(name: String) =
        ListItem(
            display = DisplayEntry(name, isSeries = false),
            item =
                BaseItemDto(
                    id = name,
                    name = name,
                    type = ItemType.MOVIE,
                    productionYear = 2024,
                    overview = "What $name is about.",
                ),
            entryIds = listOf("entry-$name"),
            itemIds = listOf(name),
            firstEntryIndex = titles.indexOf(name),
        )

    private fun list(
        name: String,
        isMine: Boolean = true,
        isPublic: Boolean = false,
        cards: List<String> = titles,
    ) = SharedList(
        id = name,
        name = name,
        isPublic = isPublic,
        ownerId = "owner",
        ownerName = if (isMine) "Alice" else "Marge",
        isMine = isMine,
        items = cards.map(::card),
    )

    private fun assertFocused(name: String) = assertTrue("$name should have focus, not ${tv.focusedWords()}", name in tv.focusedWords())

    /** OK opens the keyboard, and the letters come from it. */
    private fun type(text: String) {
        tv.press(KEYCODE_DPAD_CENTER)
        tv.compose.onNode(isFocused()).performTextReplacement(text)
    }

    private fun hold() {
        tv.hold(KEYCODE_DPAD_CENTER)
        tv.release(KEYCODE_DPAD_CENTER)
    }

    // Lists

    private var lists by mutableStateOf(ListsUiState())

    private val someLists =
        ListsUiState(
            isLoading = false,
            mine = listOf(list("Rainy Days"), list("Date Night", isPublic = true)),
            others = listOf(list("Christmas Films", isMine = false, isPublic = true), list("Short Ones", isMine = false, isPublic = true)),
            subscribed = setOf("Short Ones"),
            watchlist = WatchlistSlot.Ready(WatchlistView(plex = null, entries = emptyList())),
        )

    private fun showLists(state: ListsUiState) {
        lists = state
        tv.show {
            TvSections(listOf(SideMenuItem.Home, SideMenuItem.Settings), TvAccount("Alice", emptyList(), null, {}, {})) { nav ->
                NavHost(nav, HomeRoute) {
                    composable<HomeRoute> {
                        TvLists(
                            state = lists,
                            onOpenList = {
                                done += "open $it"
                                nav.navigate(ListDetailRoute(it))
                            },
                            onOpenWatchlist = { done += "watchlist" },
                            onCreate = { name, isPublic -> done += "create $name $isPublic" },
                            onRetry = { done += "retry" },
                        )
                    }
                    composable<ListDetailRoute> { TvComingSoon("A list") }
                    composable<DetailRoute> { TvComingSoon("Title page") }
                }
            }
        }
    }

    @Test
    fun `the lists are in two rows, and Back from a list returns to its card`() {
        showLists(someLists)
        assertFocused("Watchlist")
        tv.screenshot("lists")
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_RIGHT)
        assertFocused("Rainy Days")
        tv.press(KEYCODE_DPAD_RIGHT, times = 2)
        assertFocused("New List")
        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("Christmas Films")
        tv.press(KEYCODE_DPAD_RIGHT)
        assertFocused("Short Ones")
        assertTrue(tv.focusIsOnScreen())
        tv.screenshot("lists-others")
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("watchlist", "open Short Ones"), done)
        tv.press(KEYCODE_BACK)
        assertFocused("Short Ones")
        tv.press(KEYCODE_DPAD_UP)
        assertFocused("New List")
        assertTrue(tv.focusIsOnScreen())
    }

    @Test
    fun `from the side menu, the page takes the viewer back to the card in use`() {
        showLists(ListsUiState())
        tv.press(KEYCODE_DPAD_LEFT)
        lists = someLists
        tv.compose.waitForIdle()
        assertEquals("Lists that come late leave the viewer in the menu", "Home", tv.focusedText())
        tv.press(KEYCODE_DPAD_RIGHT)
        assertFocused("Watchlist")
        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("Christmas Films")
        tv.press(KEYCODE_DPAD_LEFT)
        assertEquals("Home", tv.focusedText())
        tv.press(KEYCODE_DPAD_RIGHT)
        assertFocused("Christmas Films")
    }

    @Test
    fun `a new list takes a name and who can see it`() {
        showLists(someLists)
        tv.press(KEYCODE_DPAD_RIGHT, times = 3)
        tv.press(KEYCODE_DPAD_CENTER)
        assertFocused("Name")
        tv.press(KEYCODE_BACK)
        assertFocused("New List")

        tv.press(KEYCODE_DPAD_CENTER)
        // Without a name there is nothing to make.
        tv.press(KEYCODE_DPAD_DOWN, times = 2)
        assertEquals("Create", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(emptyList<String>(), done)
        tv.press(KEYCODE_DPAD_UP, times = 2)
        type("  Slow Sundays ")
        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("Public")
        tv.press(KEYCODE_DPAD_CENTER)
        tv.text("Everyone on the server can find and subscribe to it.").assertExists()
        tv.screenshot("lists-new")
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("create Slow Sundays true"), done)
        assertFocused("New List")
    }

    @Test
    fun `a list that goes away takes the viewer to another, and a failure can be tried again`() {
        showLists(someLists)
        tv.press(KEYCODE_DPAD_DOWN)
        lists = lists.copy(others = emptyList())
        tv.compose.waitForIdle()
        assertTrue("${tv.focusedWords()}", tv.hasFocus() && "Home" !in tv.focusedWords())
        tv.text("No one has shared a list yet.").assertExists()
        // A refresh that fails keeps the lists.
        lists = lists.copy(error = UiText.Raw("Couldn't reach your server. Try again."))
        tv.compose.waitForIdle()
        tv.compose.onAllNodesWithText("Rainy Days").assertCountEquals(1)

        lists = ListsUiState(isLoading = false, error = UiText.Raw("Couldn't reach your server. Try again."))
        tv.compose.waitForIdle()
        tv.compose.onAllNodesWithText("Rainy Days").assertCountEquals(0)
        assertEquals("Try Again", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("retry"), done)
    }

    // A list

    private var state by mutableStateOf(ListDetailUiState())
    private var selected by mutableStateOf<String?>(null)

    private fun showList(state: ListDetailUiState) {
        this.state = state
        selected =
            state.list
                ?.displayIds
                ?.firstOrNull()
        tv.show {
            NavHostForList()
        }
    }

    @Composable
    private fun NavHostForList() {
        val nav = rememberNavController()
        NavHost(nav, HomeRoute) {
            composable<HomeRoute> {
                TvListDetail(
                    state = state,
                    spotlit = TvSpotlit(selected),
                    actions =
                        TvListActions(
                            onSelect = { selected = it.display.id },
                            onOpen = {
                                done += "open $it"
                                nav.navigate(DetailRoute(it))
                            },
                            onPlay = { done += "play ${it.name}" },
                            onShuffle = { done += "shuffle" },
                            onToggleSubscribe = {
                                done += "subscribe"
                                state = state.copy(subscribed = !state.subscribed)
                            },
                            onRename = { done += "rename $it" },
                            onSetPublic = { done += "public $it" },
                            onMove = { card, by -> done += "move ${card.item.name} $by" },
                            onRemove = { done += "remove ${it.item.name}" },
                            onDelete = { done += "delete" },
                            onBack = { done += "back" },
                            onRetry = { done += "retry" },
                            itemRows = { listOf(TvMenuRow("Play") { done += "menu play ${it.name}" }) },
                        ),
                )
            }
            composable<DetailRoute> { TvComingSoon("Title page") }
        }
    }

    private fun mine(cards: List<String> = titles) = ListDetailUiState(isLoading = false, list = list("Rainy Days", cards = cards))

    /** The server's answer, some time after the press: the spotlight follows as the view model has it. */
    private fun arrives(cards: List<String>) {
        val before = state.list?.displayIds.orEmpty()
        state = mine(cards)
        selected = ListSpotlight.selected(cards, selected, before)
        tv.compose.waitForIdle()
    }

    private fun assertSpotlit(name: String) =
        tv.compose.onAllNodesWithText("What $name is about.", useUnmergedTree = true).assertCountEquals(1)

    @Test
    fun `someone else's list plays, opens and can be subscribed to, but not changed`() {
        showList(
            ListDetailUiState(
                isLoading = false,
                list = list("Christmas Films", isMine = false, isPublic = true),
                newIds = setOf("Night Desk"),
            ),
        )
        assertFocused("Night Desk")
        assertFocused("NEW")
        tv.press(KEYCODE_DPAD_RIGHT)
        assertSpotlit("The Glass Orchard")
        tv.screenshot("list")
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_BACK)
        assertFocused("The Glass Orchard")
        hold()
        tv.compose.onAllNodesWithText("Remove from List").assertCountEquals(0)
        tv.press(KEYCODE_BACK)
        tv.press(KEYCODE_DPAD_UP)
        assertEquals("Play", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_RIGHT, times = 3)
        assertEquals("Subscribe", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("Subscribed", tv.focusedText())
        tv.press(KEYCODE_DPAD_RIGHT)
        assertEquals("There is no Edit List", "Subscribed", tv.focusedText())
        assertEquals(listOf("open The Glass Orchard", "play The Glass Orchard", "subscribe"), done)
    }

    @Test
    fun `a title taken off your list goes on to its neighbour, once the server has done it`() {
        showList(mine())
        tv.press(KEYCODE_DPAD_RIGHT, times = 2)
        hold()
        tv.screenshot("list-title-menu")
        tv.press(KEYCODE_DPAD_DOWN, times = 2)
        assertEquals("Remove from List", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("remove Salt and Thunder"), done)
        arrives(titles - "Salt and Thunder")
        assertFocused("Eleven Lanterns")
        assertSpotlit("Eleven Lanterns")
        // The last one goes back to the one before it.
        tv.press(KEYCODE_DPAD_RIGHT, times = 2)
        assertFocused("Half Acre")
        hold()
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_CENTER)
        arrives(titles - "Salt and Thunder" - "Half Acre")
        assertFocused("Juniper Road")
        assertSpotlit("Juniper Road")
    }

    @Test
    fun `a title that is moved keeps the focus`() {
        showList(mine())
        hold()
        assertEquals("The first can't go earlier", "Move Later", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("move Night Desk 1"), done)
        arrives(listOf("The Glass Orchard", "Night Desk") + titles.drop(2))
        assertFocused("Night Desk")
        assertSpotlit("Night Desk")
        tv.press(KEYCODE_DPAD_LEFT)
        assertFocused("The Glass Orchard")
    }

    @Test
    fun `a held title's menu stays as it is while the list loads again`() {
        showList(mine())
        hold()
        assertEquals("Move Later", tv.focusedText())
        arrives(listOf("The Glass Orchard", "Night Desk") + titles.drop(2))
        assertEquals("Move Later", tv.focusedText())
        tv.compose.onAllNodesWithText("Move Earlier").assertCountEquals(0)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("move Night Desk 1"), done)
        assertFocused("Night Desk")
        hold()
        assertEquals("Move Earlier", tv.focusedText())
    }

    @Test
    fun `a series that has been watched says so, once it is known`() {
        val series = card("Night Desk").let { it.copy(item = BaseItemDto(id = "Night Desk", name = "Night Desk", type = ItemType.SERIES)) }
        val watched = series.item.copy(userData = UserItemDataDto(played = true))
        var known by mutableStateOf(emptyMap<String, BaseItemDto>())
        var offeredFor: BaseItemDto? = null
        tv.show {
            TvListDetail(
                state = ListDetailUiState(isLoading = false, list = list("Rainy Days").copy(items = listOf(series))),
                spotlit = TvSpotlit("Night Desk", known),
                actions =
                    TvListActions(itemRows = {
                        offeredFor = it
                        emptyList()
                    }),
            )
        }
        assertFalse("Watched" in tv.focusedWords())
        known = mapOf("Night Desk" to watched)
        tv.compose.waitForIdle()
        assertFocused("Watched")
        hold()
        assertEquals(true, offeredFor?.userData?.played)
    }

    @Test
    fun `a new list opens only while Lists is the page on screen`() {
        var made: (String) -> Unit = {}
        var toFilm: () -> Unit = {}
        tv.show {
            val nav = rememberNavController()
            NavHost(nav, HomeRoute) {
                composable<HomeRoute> {
                    toFilm = { nav.navigate(DetailRoute("film")) }
                    made = onlyWhileShown { done += "open $it" }
                }
                composable<DetailRoute> { TvComingSoon("A film") }
            }
        }
        tv.compose.runOnUiThread { made("first") }
        assertEquals(listOf("open first"), done)
        tv.compose.runOnUiThread { toFilm() }
        tv.compose.waitForIdle()
        tv.compose.runOnUiThread { made("second") }
        assertEquals(listOf("open first"), done)
    }

    @Test
    fun `your list can be renamed, made public and deleted, and deleting asks first`() {
        showList(mine())
        tv.press(KEYCODE_DPAD_UP)
        tv.press(KEYCODE_DPAD_RIGHT, times = 4)
        assertEquals("Edit List", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("Rename", tv.focusedText())
        tv.screenshot("list-edit")
        tv.press(KEYCODE_DPAD_CENTER)
        assertFocused("Name")
        type("Wet Days")
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("Edit List", tv.focusedText())

        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_DOWN)
        assertEquals("Make Public", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("Edit List", tv.focusedText())

        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_DOWN, times = 2)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("Cancel", tv.focusedText())
        tv.press(KEYCODE_BACK)
        assertEquals("Edit List", tv.focusedText())
        assertEquals(listOf("rename Wet Days", "public true"), done)
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_DOWN, times = 2)
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("delete", done.last())
    }

    @Test
    fun `an empty list and one that is gone leave the remote on a button`() {
        showList(mine(emptyList()))
        tv.text("Nothing here yet. Use Add to List on a movie or show.").assertExists()
        assertEquals("Subscribe", tv.focusedText())
        state = ListDetailUiState(isLoading = false, gone = true)
        tv.compose.waitForIdle()
        tv.text("Can't find this list").assertExists()
        tv.text("It was deleted, or is no longer shared with you.").assertExists()
        assertFocused("Try Again")
        tv.screenshot("list-gone")
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("retry", "back"), done)
    }

    @Test
    fun `a list that can't be reached offers Try Again and Back`() {
        showList(ListDetailUiState(isLoading = false, failure = ServerFailure.UNREACHABLE))
        tv.text("Can't reach your server").assertExists()
        assertFocused("Try Again")
        tv.press(KEYCODE_DPAD_CENTER)
        state = state.copy(isLoading = true)
        tv.compose.waitForIdle()
        assertFocused("Trying…")
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("retry", "back"), done)

        state = ListDetailUiState(isLoading = false, failure = ServerFailure.ERROR)
        tv.compose.waitForIdle()
        tv.text("Couldn't load this list").assertExists()
    }

    // Add to List

    @Test
    fun `Add to List that can't reach the server offers Try Again, which keeps the focus while it tries`() {
        showPicker(AddToListUiState())
        assertFocused("Cancel")
        picker =
            AddToListUiState(isLoading = false, error = AddToListError.Failed(IOException("down")), failure = ServerFailure.UNREACHABLE)
        tv.compose.waitForIdle()
        tv.text("Can't reach your server.").assertExists()
        assertFocused("Try Again")
        tv.screenshot("offline-add-to-list")
        tv.press(KEYCODE_DPAD_CENTER)
        picker = AddToListUiState(failure = ServerFailure.UNREACHABLE)
        tv.compose.waitForIdle()
        assertFocused("Trying…")
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("one try at a time", listOf("retry"), done)

        picker = AddToListUiState(isLoading = false, watchlist = WatchlistRow(alreadyOn = false, count = 3))
        tv.compose.waitForIdle()
        assertFocused("Watchlist")

        picker = AddToListUiState(isLoading = false, error = AddToListError.Failed(IOException("down")), failure = ServerFailure.ERROR)
        tv.compose.waitForIdle()
        tv.text("Can't reach your server.").assertDoesNotExist()
        assertFocused("Try Again")
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("closed", done.last())
    }

    private var picker by mutableStateOf(AddToListUiState())

    private fun showPicker(state: AddToListUiState) {
        picker = state
        tv.show {
            TvAddToList(
                title = "Half Acre",
                state = picker,
                onDismiss = { done += "closed" },
                onRetry = { done += "retry" },
                onAddToWatchlist = { done += "watchlist" },
                onAdd = { done += "add to ${it.name}" },
                onCreate = { name, isPublic -> done += "create $name $isPublic" },
            )
        }
    }

    @Test
    fun `Add to List offers the Watchlist, your lists and a new one`() {
        showPicker(AddToListUiState())
        assertEquals("Focus is in the panel while the lists load", "Cancel", tv.focusedText())
        picker =
            AddToListUiState(
                isLoading = false,
                watchlist = WatchlistRow(alreadyOn = false, count = 3),
                rows = listOf(PickerRow(list("Rainy Days"), alreadyOn = true), PickerRow(list("Date Night"), alreadyOn = false)),
            )
        tv.compose.waitForIdle()
        assertFocused("Watchlist")
        tv.screenshot("add-to-list")
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("Already on this list")
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("watchlist", "add to Date Night"), done)

        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_CENTER)
        assertFocused("Name")
        tv.press(KEYCODE_BACK)
        assertFocused("New List…")
        tv.press(KEYCODE_DPAD_CENTER)
        type("Slow Sundays")
        tv.press(KEYCODE_DPAD_DOWN, times = 2)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("create Slow Sundays false", done.last())
        tv.press(KEYCODE_BACK, times = 2)
        assertEquals("closed", done.last())
    }

    @Test
    fun `when the server turns out to have no Watchlist, the focus goes on to the first list, or stays where the viewer went`() {
        val lists = listOf(PickerRow(list("Rainy Days"), alreadyOn = false), PickerRow(list("Date Night"), alreadyOn = false))
        val watchlist = WatchlistRow(alreadyOn = false, count = null)
        showPicker(AddToListUiState(isLoading = false, watchlist = watchlist, rows = lists))
        assertFocused("Watchlist")
        picker = picker.copy(watchlist = null)
        tv.compose.waitForIdle()
        assertFocused("Rainy Days")

        picker = picker.copy(watchlist = watchlist)
        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("Date Night")
        picker = picker.copy(watchlist = null)
        tv.compose.waitForIdle()
        assertFocused("Date Night")
    }

    @Test
    fun `opened again, it starts on the Watchlist also when the old lists show first and then load again`() {
        val lists = listOf(PickerRow(list("Rainy Days"), alreadyOn = false), PickerRow(list("Date Night"), alreadyOn = false))
        val loaded = AddToListUiState(isLoading = false, watchlist = WatchlistRow(alreadyOn = false, count = null), rows = lists)
        showPicker(loaded)
        assertFocused("Watchlist")
        picker = AddToListUiState()
        tv.compose.waitForIdle()
        assertFocused("Cancel")
        picker = loaded
        tv.compose.waitForIdle()
        assertFocused("Watchlist")
    }

    @Test
    fun `while a title is being added, nothing else can be`() {
        showPicker(AddToListUiState(isLoading = false, watchlist = WatchlistRow(alreadyOn = false, count = null), busy = true))
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(emptyList<String>(), done)
        tv.text("Saving…").assertExists()
    }
}
