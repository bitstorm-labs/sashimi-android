package dev.bitstorm.sashimi.ui.tv.shell

import android.app.Application
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import dev.bitstorm.sashimi.core.deeplink.DeepLinkResolver
import dev.bitstorm.sashimi.core.home.SideMenuItem
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.ui.nav.DetailRoute
import dev.bitstorm.sashimi.ui.nav.HomeRoute
import dev.bitstorm.sashimi.ui.nav.LibraryBrowseRoute
import dev.bitstorm.sashimi.ui.nav.ListsRoute
import dev.bitstorm.sashimi.ui.nav.PlayerRoute
import dev.bitstorm.sashimi.ui.nav.RequestsRoute
import dev.bitstorm.sashimi.ui.nav.SearchRoute
import dev.bitstorm.sashimi.ui.nav.ServerDashboardRoute
import dev.bitstorm.sashimi.ui.nav.SettingsRoute
import dev.bitstorm.sashimi.ui.nav.WatchlistRoute
import dev.bitstorm.sashimi.ui.nav.WrappedRoute
import dev.bitstorm.sashimi.ui.nav.play
import dev.bitstorm.sashimi.ui.tv.TvComposeRule
import dev.bitstorm.sashimi.ui.tv.components.TvToast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.shadows.ShadowToast
import java.time.Duration

/** The side menu and its sections with a remote. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w960dp-h540dp-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvSectionsTest {
    @get:Rule
    val tv = TvComposeRule()

    private val movies = SideMenuItem.Library("m", "Movies", "movies")
    private val shows = SideMenuItem.Library("s", "TV Shows", "tvshows")
    private val items = listOf(SideMenuItem.Home, SideMenuItem.Search, movies, shows, SideMenuItem.Settings)
    private val opened = mutableListOf<String>()
    private val switchedTo = mutableListOf<String>()
    private var added = 0
    private var isPlaying: Boolean? = null
    private var isReady by mutableStateOf(true)

    private var activeServer by mutableStateOf("a")
    private var servers =
        listOf(
            ServerConfig("a", "Attic", "http://a.test", "Alice", "1"),
            ServerConfig("b", "Barn", "http://b.test", "Alice", "2"),
        )
    private var person by mutableStateOf("alice")
    private var isCovered by mutableStateOf(false)
    private var link by mutableStateOf<String?>(null)

    /** Sections named after their route, as the real host shows them; each notes that it opened. */
    private fun show(items: List<SideMenuItem> = this.items) {
        shown = items
        tv.show {
            val items = shown
            TvSections(
                items = items,
                account =
                    TvAccount(
                        userName = "Alice",
                        servers = servers,
                        activeServerId = activeServer,
                        onSwitch = { switchedTo += it },
                        onAdd = { added++ },
                    ),
                cover = if (isCovered) ({ TvComingSoon("Add Server") }) else null,
            ) { nav ->
                navigator = nav
                TvLinks(link, { DeepLinkResolver.resolve(link).also { link = null } }, nav, nav::play)
                TvToastsWaitForPlayback(nav, person)
                LaunchedEffect(nav) { nav.isPlaying().collect { isPlaying = it } }
                NavHost(nav, HomeRoute) {
                    composable<HomeRoute> { Section("Home") }
                    composable<SearchRoute> { Section("Search") }
                    composable<DetailRoute> { Section("Title ${it.toRoute<DetailRoute>().itemId}") }
                    composable<PlayerRoute> { entry -> entry.toRoute<PlayerRoute>().let { Section("Player ${it.channelId ?: it.itemId}") } }
                    composable<WrappedRoute> { Section("Story") }
                    composable<LibraryBrowseRoute> { Section(it.toRoute<LibraryBrowseRoute>().libraryName) }
                    composable<SettingsRoute> { Section("Settings") }
                    composable<WatchlistRoute> { Section("Watchlist") }
                    composable<ListsRoute> { Section("Lists") }
                    composable<RequestsRoute> { Section("Requests") }
                    composable<ServerDashboardRoute> { Section("Dashboard") }
                }
            }
        }
    }

    private var shown by mutableStateOf(items)

    private lateinit var pageLifecycle: Lifecycle

    @Composable
    private fun Section(name: String) {
        pageLifecycle = LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(Unit) { opened += name }
        if (isReady) TvComingSoon(name)
    }

    private fun page(name: String) = "$name: coming soon"

    @Test
    fun `it opens on the page, and Left then Right goes to the menu and back`() {
        show()
        assertEquals(page("Home"), tv.focusedText())
        tv.press(KEYCODE_DPAD_LEFT)
        assertEquals("Home", tv.focusedText())
        assertTrue("the line with focus shows it", tv.focusIsVisible())
        tv.press(KEYCODE_DPAD_RIGHT)
        assertEquals(page("Home"), tv.focusedText())
        assertEquals("no section was reopened on the way", listOf("Home"), opened)
    }

    @Test
    fun `a page that loads late takes focus from the menu only if the viewer never went there`() {
        isReady = false
        show()
        // As Android does at launch, before anyone has pressed anything.
        tv.compose.runOnUiThread {
            tv.compose.activity.window.decorView
                .requestFocus()
        }
        isReady = true
        tv.compose.waitForIdle()
        assertEquals(page("Home"), tv.focusedText())
    }

    @Test
    fun `a page that loads late leaves a viewer in the menu alone`() {
        isReady = false
        show()
        tv.press(KEYCODE_DPAD_LEFT)
        assertEquals("Home", tv.focusedText())
        isReady = true
        tv.compose.waitForIdle()
        assertEquals("Home", tv.focusedText())
    }

    @Test
    fun `Right on a section that is still loading goes to its page once it can`() {
        isReady = false
        show()
        tv.press(KEYCODE_DPAD_LEFT)
        tv.press(KEYCODE_DPAD_RIGHT)
        isReady = true
        tv.compose.waitForIdle()
        assertEquals(page("Home"), tv.focusedText())
    }

    @Test
    fun `a line has its name for TalkBack before its words are there to see`() {
        show()
        tv.compose.mainClock.autoAdvance = false
        tv.press(KEYCODE_DPAD_LEFT)
        tv.compose.mainClock.advanceTimeByFrame()
        tv.compose.onNodeWithContentDescription("Home").assertIsFocused()
        tv.compose.mainClock.autoAdvance = true
        tv.compose.waitForIdle()
        for (line in listOf("Search", "Movies", "TV Shows", "Settings", "Alice, switch server")) {
            tv.press(KEYCODE_DPAD_DOWN)
            tv.compose.onNodeWithContentDescription(line).assertIsFocused()
        }
    }

    @Test
    fun `moving onto a section opens it, and focus stays in the menu`() {
        show()
        tv.press(KEYCODE_DPAD_LEFT)
        tv.press(KEYCODE_DPAD_DOWN, times = 2)
        assertEquals("Movies", tv.focusedText())
        assertEquals(listOf("Home", "Search", "Movies"), opened)
        tv.press(KEYCODE_DPAD_RIGHT)
        assertEquals(page("Movies"), tv.focusedText())
    }

    @Test
    fun `entering the menu lands on the section you are in, not the nearest line`() {
        show()
        tv.press(KEYCODE_DPAD_LEFT)
        tv.press(KEYCODE_DPAD_DOWN, times = 4)
        assertEquals("Settings", tv.focusedText())
        // The page's button is level with the top of the menu.
        tv.press(KEYCODE_DPAD_RIGHT)
        opened.clear()
        tv.press(KEYCODE_DPAD_LEFT)
        assertEquals("Settings", tv.focusedText())
        assertEquals(emptyList<String>(), opened)
    }

    @Test
    fun `OK on a section goes into its page`() {
        show()
        tv.press(KEYCODE_DPAD_LEFT)
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(page("Search"), tv.focusedText())
    }

    @Test
    fun `Back goes from a section to Home, then leaves the app`() {
        show()
        tv.press(KEYCODE_DPAD_LEFT)
        tv.press(KEYCODE_DPAD_DOWN, times = 3)
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_BACK)
        assertEquals("Home", opened.last())
        assertTrue(!tv.compose.activity.isFinishing)
        tv.press(KEYCODE_BACK)
        assertTrue(tv.compose.activity.isFinishing)
    }

    @Test
    fun `Back inside the menu opens Home and moves to its line`() {
        show()
        tv.press(KEYCODE_DPAD_LEFT)
        tv.press(KEYCODE_DPAD_DOWN, times = 4)
        assertEquals("Settings", tv.focusedText())
        tv.press(KEYCODE_BACK)
        assertEquals("Home", opened.last())
        assertEquals("Home", tv.focusedText())
        assertTrue(tv.focusIsVisible())
    }

    @Test
    fun `the menu stays beside a library that has dropped out of it`() {
        show()
        tv.press(KEYCODE_DPAD_LEFT)
        tv.press(KEYCODE_DPAD_DOWN, times = 3)
        tv.press(KEYCODE_DPAD_RIGHT)
        assertEquals(page("TV Shows"), tv.focusedText())

        // As when the server can't be reached.
        shown = listOf(SideMenuItem.Home, SideMenuItem.Settings)
        tv.compose.waitForIdle()
        assertEquals(page("TV Shows"), tv.focusedText())
        opened.clear()
        tv.press(KEYCODE_DPAD_LEFT)
        assertEquals("TV Shows", tv.focusedText())
        assertEquals("arriving opened nothing", emptyList<String>(), opened)
        tv.press(KEYCODE_DPAD_UP, times = 3)
        assertEquals("Home", tv.focusedText())
        assertEquals("Home", opened.last())
    }

    @Test
    fun `a dashboard that closes by itself leaves a viewer in the menu on Home's line`() {
        val withDashboard = listOf(SideMenuItem.Home, SideMenuItem.Dashboard, SideMenuItem.Settings)
        show(withDashboard)
        tv.press(KEYCODE_DPAD_LEFT)
        tv.press(KEYCODE_DPAD_DOWN)
        assertEquals("Dashboard", tv.focusedText())
        withdrawDashboard()
        assertEquals("Home", tv.focusedText())
        // The page is ready later than its line, and doesn't pull the viewer in.
        tv.compose.waitForIdle()
        assertEquals("Home", tv.focusedText())
        tv.press(KEYCODE_DPAD_DOWN)
        assertEquals("Settings", tv.focusedText())
    }

    @Test
    fun `a dashboard that closes by itself takes a viewer on its page to Home`() {
        show(listOf(SideMenuItem.Home, SideMenuItem.Dashboard, SideMenuItem.Settings))
        tv.press(KEYCODE_DPAD_LEFT)
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_RIGHT)
        assertEquals(page("Dashboard"), tv.focusedText())
        withdrawDashboard()
        assertEquals(page("Home"), tv.focusedText())
    }

    /** As the server refusing an admin page does: out of the menu, and its page closes. */
    private fun withdrawDashboard() {
        tv.compose.runOnUiThread {
            shown = listOf(SideMenuItem.Home, SideMenuItem.Settings)
            navigator.popBackStack(HomeRoute, inclusive = false)
        }
        tv.compose.waitForIdle()
    }

    private lateinit var navigator: NavHostController

    @Test
    fun `a channel opened over a film takes its place`() {
        show()
        open("sashimi://play/0123456789abcdef0123456789abcdef")
        open("sashimi://channel/11111111111111111111111111111111")
        assertEquals(page("Player 11111111111111111111111111111111"), tv.focusedText())
        tv.press(KEYCODE_BACK)
        assertEquals("the film isn't left playing under it", false, isPlaying)
    }

    private fun open(link: String) {
        this.link = link
        tv.compose.waitForIdle()
    }

    @Test
    fun `a link opens its page over the section, also from the menu, and Back returns there`() {
        show()
        tv.press(KEYCODE_DPAD_LEFT)
        tv.press(KEYCODE_DPAD_DOWN)
        open("sashimi://item/0123456789abcdef0123456789abcdef")
        assertEquals(page("Title 0123456789abcdef0123456789abcdef"), tv.focusedText())
        open("sashimi://play/0123456789abcdef0123456789abcdef")
        assertEquals(page("Player 0123456789abcdef0123456789abcdef"), tv.focusedText())
        tv.press(KEYCODE_BACK, times = 2)
        assertEquals("Search", opened.last())
        opened.clear()
        open("sashimi://nowhere")
        assertEquals(emptyList<String>() to null, opened to link)
    }

    @Test
    fun `another active server goes back to Home`() {
        show()
        tv.press(KEYCODE_DPAD_LEFT)
        tv.press(KEYCODE_DPAD_DOWN, times = 2)
        tv.press(KEYCODE_DPAD_RIGHT)
        assertEquals(page("Movies"), tv.focusedText())
        activeServer = "b"
        tv.compose.waitForIdle()
        assertEquals("Home", opened.last())
        tv.press(KEYCODE_BACK)
        assertTrue("nothing of the old server is left underneath", tv.compose.activity.isFinishing)
    }

    @Test
    fun `cancelling Add Server returns to the page it was opened from`() {
        show()
        tv.press(KEYCODE_DPAD_LEFT)
        tv.press(KEYCODE_DPAD_DOWN, times = 5)
        isCovered = true
        tv.compose.waitForIdle()
        assertEquals(page("Add Server"), tv.focusedText())
        for (arrow in listOf(KEYCODE_DPAD_LEFT, KEYCODE_DPAD_UP, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_RIGHT)) {
            tv.press(arrow)
            assertEquals("focus can't leave it", page("Add Server"), tv.focusedText())
        }
        isCovered = false
        tv.compose.waitForIdle()
        assertEquals("Alice, switch server", tv.focusedText())
        assertEquals("no page was opened anew", listOf("Home", "Search", "Movies", "TV Shows", "Settings"), opened)
        tv.press(KEYCODE_DPAD_RIGHT)
        assertEquals(page("Settings"), tv.focusedText())
        tv.press(KEYCODE_DPAD_LEFT)
        assertEquals("the menu's own rule holds again", "Settings", tv.focusedText())
    }

    @Test
    fun `what Add Server covers can't be clicked or read out, and rests until it is back`() {
        show()
        val search =
            tv.compose
                .onNodeWithContentDescription("Search")
                .fetchSemanticsNode()
                .boundsInRoot.center
        assertEquals(Lifecycle.State.RESUMED, pageLifecycle.currentState)

        isCovered = true
        tv.compose.waitForIdle()
        assertEquals("no refreshes under it", Lifecycle.State.STARTED, pageLifecycle.currentState)
        tv.compose.onAllNodesWithContentDescription("Search").assertCountEquals(0)
        tv.compose.onRoot().performTouchInput { click(search) }
        tv.compose.waitForIdle()
        assertEquals(listOf("Home"), opened)

        isCovered = false
        tv.compose.waitForIdle()
        assertEquals(Lifecycle.State.RESUMED, pageLifecycle.currentState)
        tv.compose.onNodeWithContentDescription("Search").assertExists()
    }

    @Test
    fun `the server list opens from the foot of the menu, and Back returns there`() {
        show()
        tv.press(KEYCODE_DPAD_LEFT)
        tv.press(KEYCODE_DPAD_DOWN, times = 5)
        assertEquals("Alice, switch server", tv.focusedText())
        assertEquals("the foot is not a section", "Settings", opened.last())

        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("Attic · Alice", tv.focusedText())
        tv.press(KEYCODE_BACK)
        assertEquals("Alice, switch server", tv.focusedText())

        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("b"), switchedTo)
        assertEquals("Alice, switch server", tv.focusedText())

        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_DOWN, times = 2)
        tv.press(KEYCODE_DPAD_UP)
        tv.press(KEYCODE_DPAD_DOWN, times = 3)
        assertEquals("focus stays in the list", "Add Server", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(1, added)
    }

    private fun openServers(vararg addresses: String) {
        servers = addresses.mapIndexed { at, url -> ServerConfig("$at", "Fable House", url, "maple", "1") } +
            ServerConfig("birch", "Fable House", addresses.last(), "birch", "2") +
            ServerConfig("den", "Den", "http://den.local", "maple", "3")
        activeServer = "0"
        show()
        tv.press(KEYCODE_DPAD_LEFT)
        tv.press(KEYCODE_DPAD_DOWN, times = 5)
        tv.press(KEYCODE_DPAD_CENTER)
    }

    private fun layoutOf(text: String): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        val line = tv.compose.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
        line.config[SemanticsActions.GetTextLayoutResult].action!!(results)
        return results.single()
    }

    @Test
    fun `servers that look the same show their address, and TalkBack reads all of it`() {
        val long = "media.library-of-long-winter-evenings.example/jellyfin"
        openServers("http://fablehouse.local:8096", "https://$long")
        tv.screenshot("server-menu-addresses")
        assertEquals(listOf("Fable House · maple", "fablehouse.local:8096"), tv.focusedSpeech())
        tv.press(KEYCODE_DPAD_DOWN)
        assertEquals(listOf("Fable House · maple", long), tv.focusedSpeech())
        val line = tv.compose.onNodeWithContentDescription(long, useUnmergedTree = true).fetchSemanticsNode()
        val shown = line.config[SemanticsProperties.Text].single().text
        assertTrue(shown, shown.startsWith("media.library") && "…" in shown && shown.endsWith("example/jellyfin"))
        val layout = layoutOf(shown)
        assertEquals(1, layout.lineCount)
        assertFalse("shortened once, not once more by the menu", layout.isLineEllipsized(0))
        tv.press(KEYCODE_DPAD_DOWN)
        assertEquals("the only one of its name and user", listOf("Fable House · birch"), tv.focusedSpeech())
        tv.press(KEYCODE_DPAD_DOWN)
        assertEquals(listOf("Den · maple"), tv.focusedSpeech())
    }

    @Test
    fun `addresses that would be shortened to the same are whole`() {
        val east = "media.library-of-long-winter-evenings-east-of-town.example/jellyfin"
        val west = east.replace("east", "west")
        openServers("http://$east", "http://$west")
        tv.screenshot("server-menu-addresses-whole")
        for (address in listOf(east, west)) {
            val layout = layoutOf(address)
            assertTrue("$address over lines enough", layout.lineCount > 1 && !layout.hasVisualOverflow)
        }
        assertEquals(listOf("Fable House · maple", east), tv.focusedSpeech())
        tv.press(KEYCODE_DPAD_DOWN, times = 9)
        assertEquals("Add Server", tv.focusedText())
    }

    @Test
    fun `a long menu closes its gaps, then shrinks, and never scrolls`() {
        assertEquals(27.dp to 8.dp, entrySizes(count = 9, available = 360.dp))
        val (height, gap) = entrySizes(count = 12, available = 360.dp)
        assertEquals(27.dp, height)
        assertTrue(gap < 8.dp && gap > 0.dp)
        val (small, none) = entrySizes(count = 20, available = 360.dp)
        assertEquals(18.dp to 0.dp, small to none)

        val many = listOf(SideMenuItem.Home) + (1..20).map { SideMenuItem.Library("$it", "Library $it", "movies") } + SideMenuItem.Settings
        show(many)
        tv.press(KEYCODE_DPAD_LEFT)
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_UP)
        assertEquals("one section per press", listOf("Home", "Library 1", "Home"), opened)
    }

    @Test
    fun screenshots() {
        show(
            listOf(SideMenuItem.Home, SideMenuItem.Search, SideMenuItem.Watchlist, movies, shows) +
                listOf(SideMenuItem.Library("d", "Documentaries", "movies"), SideMenuItem.Lists) +
                listOf(SideMenuItem.Requests, SideMenuItem.Dashboard, SideMenuItem.Settings),
        )
        tv.screenshot("menu-closed")
        tv.press(KEYCODE_DPAD_LEFT)
        tv.screenshot("menu-open")
        tv.press(KEYCODE_DPAD_DOWN, times = 10)
        tv.press(KEYCODE_DPAD_CENTER)
        tv.screenshot("menu-servers")
    }

    @Test
    fun `nothing said in passing stays over a film`() {
        show()
        assertEquals(false, isPlaying)
        tv.compose.runOnIdle { TvToast.show(tv.compose.activity, "Couldn't remove it.") }
        val toast = shadowOf(ShadowToast.getLatestToast())
        assertFalse(toast.isCancelled)
        link = "sashimi://play/0123456789abcdef0123456789abcdef"
        tv.compose.waitForIdle()
        assertEquals(page("Player 0123456789abcdef0123456789abcdef"), tv.focusedText())
        assertEquals(true, isPlaying)
        assertTrue("one that was up is gone", toast.isCancelled)
        // Whoever says it, such as a list on a slow server.
        tv.compose.runOnIdle { TvToast.show(tv.compose.activity, "Added to Road Trip") }
        assertEquals("not over the film", "Couldn't remove it.", ShadowToast.getTextOfLatestToast())
        tv.press(KEYCODE_BACK)
        assertEquals(false, isPlaying)
        assertEquals("Added to Road Trip", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `nothing is said over the story of a year either`() {
        show()
        tv.compose.runOnUiThread { navigator.navigate(WrappedRoute()) }
        tv.compose.waitForIdle()
        assertEquals(page("Story"), tv.focusedText())
        assertEquals(true, isPlaying)
    }

    @Test
    fun `what was said early in a film isn't said after it`() {
        show()
        link = "sashimi://play/0123456789abcdef0123456789abcdef"
        tv.compose.waitForIdle()
        assertEquals(true, isPlaying)
        val said = ShadowToast.shownToastCount()
        tv.compose.runOnIdle { TvToast.show(tv.compose.activity, "Long ago") }
        ShadowSystemClock.advanceBy(Duration.ofMinutes(6))
        tv.compose.runOnIdle { TvToast.show(tv.compose.activity, "Just now") }
        tv.press(KEYCODE_BACK)
        assertEquals(false, isPlaying)
        assertEquals("Just now", ShadowToast.getTextOfLatestToast())
        assertEquals("and nothing else", said + 1, ShadowToast.shownToastCount())
    }

    private fun say(
        message: String,
        isFailure: Boolean = false,
        by: String? = TvToast.person,
    ) = tv.compose.runOnIdle { TvToast.show(tv.compose.activity, message, isFailure, person = by) }

    private fun startFilm() {
        link = "sashimi://play/0123456789abcdef0123456789abcdef"
        tv.compose.waitForIdle()
        assertEquals(true, isPlaying)
    }

    @Test
    fun `what went wrong early in a film is still said after it`() {
        show()
        startFilm()
        val said = ShadowToast.shownToastCount()
        say("Couldn't add it.", isFailure = true)
        ShadowSystemClock.advanceBy(Duration.ofHours(2))
        // More than Android takes at once: these make room before it does.
        repeat(5) { say("Added $it") }
        tv.press(KEYCODE_BACK)
        assertEquals(said + 5, ShadowToast.shownToastCount())
        assertTrue(ShadowToast.showedToast("Couldn't add it."))
        assertFalse(ShadowToast.showedToast("Added 0"))
    }

    @Test
    fun `what went wrong for one person isn't said to the next`() {
        show()
        startFilm()
        val said = ShadowToast.shownToastCount()
        say("Couldn't add it.", isFailure = true)
        person = "bob"
        tv.compose.waitForIdle()
        // Asked for by the first, answered only now.
        say("Couldn't remove it.", isFailure = true, by = "alice")
        tv.press(KEYCODE_BACK)
        assertEquals(false, isPlaying)
        assertEquals(said, ShadowToast.shownToastCount())
        say("Couldn't delete it.", isFailure = true)
        assertEquals("Couldn't delete it.", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `a pointer shows on the closed menu, which it doesn't open`() {
        show()
        assertTrue(tv.showsPointerOn(tv.compose.onNodeWithContentDescription("Movies")))
        assertTrue(tv.showsPointerOn(tv.compose.onNodeWithContentDescription("Alice, switch server")))
        assertEquals(listOf("Home"), opened)
    }
}
