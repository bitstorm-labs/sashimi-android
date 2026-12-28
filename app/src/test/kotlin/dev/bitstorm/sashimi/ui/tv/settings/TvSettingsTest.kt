package dev.bitstorm.sashimi.ui.tv.settings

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
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.test.core.app.ApplicationProvider
import dev.bitstorm.sashimi.core.home.HomeRowConfig
import dev.bitstorm.sashimi.core.home.SideMenuItem
import dev.bitstorm.sashimi.core.settings.AppSettings
import dev.bitstorm.sashimi.core.wrapped.Wrapped
import dev.bitstorm.sashimi.core.wrapped.WrappedWindow
import dev.bitstorm.sashimi.ui.nav.HomeRoute
import dev.bitstorm.sashimi.ui.nav.WrappedRoute
import dev.bitstorm.sashimi.ui.settings.LanguageOptions
import dev.bitstorm.sashimi.ui.settings.worded
import dev.bitstorm.sashimi.ui.tv.TvComposeRule
import dev.bitstorm.sashimi.ui.tv.focus.TvButton
import dev.bitstorm.sashimi.ui.tv.focus.TvFirstFocus
import dev.bitstorm.sashimi.ui.tv.focus.TvMenuRow
import dev.bitstorm.sashimi.ui.tv.shell.TvAccount
import dev.bitstorm.sashimi.ui.tv.shell.TvSections
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Settings and its menu editor beside the side menu, with a remote. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w960dp-h540dp-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvSettingsTest {
    @get:Rule
    val tv = TvComposeRule()

    private val done = mutableListOf<String>()
    private var bitrate by mutableStateOf(0)
    private var autoPlay by mutableStateOf(true)
    private var language by mutableStateOf("")
    private var wrapped by mutableStateOf<Wrapped?>(Wrapped(year = 2026, window = WrappedWindow(open = true), eligible = true))
    private lateinit var nav: NavHostController
    private var servers by mutableStateOf(listOf("Attic", "Barn"))

    private val names =
        listOf("Search", "Watchlist", "Continue Watching", "Movies", "TV Shows", "Documentaries", "Lists", "Requests", "Dashboard")
    private var editorRows by mutableStateOf(
        names.map {
            TvEditorRow(
                id = it,
                name = it,
                isOnHome =
                    if (it in
                        setOf("Continue Watching", "Movies", "TV Shows", "Documentaries", "Requests")
                    ) {
                        it != "Documentaries"
                    } else {
                        null
                    },
                isInMenu = if (it == "Continue Watching") null else true,
            )
        },
    )

    private val resources get() = ApplicationProvider.getApplicationContext<Application>().resources

    private fun rows(section: TvSettingsSection): List<TvSettingRow> =
        when (section) {
            TvSettingsSection.SERVERS ->
                servers.map { name ->
                    TvSettingRow.Choice(
                        id = "server:$name",
                        label = name,
                        value = null,
                        subtitle = "Alice",
                        isCurrent = name == "Attic",
                        choices = listOf(TvMenuRow("Sign Out and Remove") { servers = servers - name }),
                        confirms = mapOf("Sign Out and Remove" to TvConfirm("Remove $name?", "You'll be signed out.", "Remove")),
                    )
                } + TvSettingRow.Action("add_server", "Add Server") { done += "add" }
            TvSettingsSection.PLAYBACK ->
                listOf(
                    choice("max_bitrate", "Maximum bitrate", AppSettings.MAX_BITRATE_OPTIONS, bitrate) { bitrate = it },
                    TvSettingRow.Switch("auto_play_next_episode", "Auto-play next episode", autoPlay) { autoPlay = it },
                    TvSettingRow.Switch("auto_skip_intro", "Auto-skip intro", false) {},
                    TvSettingRow.Switch("auto_skip_credits", "Auto-skip credits", false) {},
                    TvSettingRow.Switch("always_play_original", "Always play original", false) {},
                    choice("view_mode", "Default View Mode", mapOf("Normal" to 0), 0) {},
                    choice("resume_threshold", "Resume threshold", mapOf("30 seconds" to 30), 30) {},
                    choice("tv_shuffle", "TV Shuffle", mapOf("Random Episode" to 0), 0) {},
                    TvSettingRow.Switch("subtitles_on_by_default", "Subtitles on by default", true) {},
                    choice("audio_language", "Preferred audio language", LanguageOptions.worded(resources), language) { language = it },
                    choice(
                        "subtitle_language",
                        "Preferred subtitle language",
                        LanguageOptions.worded(resources),
                        language,
                    ) { language = it },
                )
            TvSettingsSection.GENERAL ->
                listOfNotNull(
                    TvSettingRow.Switch("24_hour_time", "24-Hour Time", false) {},
                    wrappedSettingRow(wrapped, resources) { nav.navigate(WrappedRoute()) },
                )
            TvSettingsSection.ABOUT -> listOf(TvSettingRow.Info("version", "Version", "1.0"), TvSettingRow.Info("build", "Build", "64"))
            // Two settings whose names are one word in some language.
            TvSettingsSection.PLUGINS ->
                listOf("version", "build").map { id -> TvSettingRow.Action(id, "Versão") { done += id } }
            else -> emptyList()
        }

    private fun show() =
        tv.show {
            TvSections(listOf(SideMenuItem.Home, SideMenuItem.Settings), TvAccount("Alice", emptyList(), null, {}, {})) { controller ->
                nav = controller
                NavHost(controller, HomeRoute) {
                    composable<WrappedRoute> {
                        val story = remember { FocusRequester() }
                        TvFirstFocus(story)
                        TvButton("Story", onClick = {}, Modifier.focusRequester(story))
                    }
                    composable<HomeRoute> {
                        TvSettings(::rows, onSignOut = { done += "sign out" }) { modifier ->
                            TvMenuEditor(
                                editorRows,
                                onMove = { id, toId ->
                                    done += "$id to $toId"
                                    val moved = editorRows.first { it.id == id }
                                    val to = editorRows.indexOfFirst { it.id == toId }
                                    editorRows = (editorRows - moved).toMutableList().apply { add(to, moved) }
                                },
                                onToggleHome = { done += "home $it" },
                                onToggleMenu = { done += "menu $it" },
                                modifier,
                            )
                        }
                    }
                }
            }
        }

    private fun assertFocused(name: String) = assertTrue("$name should have focus, not ${tv.focusedWords()}", name in tv.focusedWords())

    private fun openSection(section: TvSettingsSection) {
        tv.press(KEYCODE_DPAD_DOWN, times = section.ordinal)
        assertFocused(resources.getString(section.titleRes))
    }

    @Test
    fun `focus comes back to the row it left, though another is called the same`() {
        show()
        openSection(TvSettingsSection.PLUGINS)
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_LEFT)
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_CENTER)

        assertEquals(listOf("build"), done.toList())
    }

    @Test
    fun `moving onto a section shows it, OK goes in, and Back returns to its line`() {
        show()
        assertFocused("Servers")
        openSection(TvSettingsSection.PLAYBACK)
        tv.text("Maximum bitrate").assertExists()
        tv.press(KEYCODE_DPAD_CENTER)
        assertFocused("Maximum bitrate")
        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("Auto-play next episode")
        tv.press(KEYCODE_BACK)
        assertFocused("Playback")
        assertFalse(tv.compose.activity.isFinishing)
        tv.press(KEYCODE_DPAD_RIGHT)
        assertFocused("Auto-play next episode")
        tv.press(KEYCODE_DPAD_LEFT)
        assertFocused("Playback")
    }

    @Test
    fun `every row can be reached and is in view`() {
        show()
        openSection(TvSettingsSection.PLAYBACK)
        tv.press(KEYCODE_DPAD_RIGHT)
        for (row in rows(TvSettingsSection.PLAYBACK)) {
            assertFocused(row.label)
            assertTrue(row.label, tv.focusIsOnScreen())
            tv.press(KEYCODE_DPAD_DOWN)
        }
        assertFocused("Preferred subtitle language")
    }

    @Test
    fun `OK flips a switch, and picking a value closes the panel onto its row`() {
        show()
        openSection(TvSettingsSection.PLAYBACK)
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_CENTER)
        assertFalse(autoPlay)
        assertFocused("Auto-play next episode")

        tv.press(KEYCODE_DPAD_UP)
        tv.press(KEYCODE_DPAD_CENTER)
        val options = AppSettings.MAX_BITRATE_OPTIONS.entries.toList()
        assertFocused(options.first { it.value == 0 }.key)
        tv.press(KEYCODE_DPAD_LEFT)
        assertFocused(options.first { it.value == 0 }.key)
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(options[1].value, bitrate)
        assertFocused("Maximum bitrate")

        tv.press(KEYCODE_DPAD_CENTER)
        assertFocused(options[1].key)
        tv.press(KEYCODE_BACK)
        assertFocused("Maximum bitrate")
    }

    @Test
    fun `the year's Wrapped opens from General, and Back returns to its row`() {
        show()
        openSection(TvSettingsSection.GENERAL)
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("Your 2026 Wrapped")
        tv.press(KEYCODE_DPAD_CENTER)
        assertFocused("Story")
        tv.press(KEYCODE_BACK)
        assertFocused("Your 2026 Wrapped")
        // The window closes while somebody is on it.
        wrapped = wrapped?.copy(window = WrappedWindow(open = false))
        tv.compose.waitForIdle()
        assertFocused("24-Hour Time")
        tv.text("Your 2026 Wrapped").assertDoesNotExist()
    }

    @Test
    fun `Wrapped has a row only while the server offers one to this person`() {
        assertNull(wrappedSettingRow(null, resources) {})
        assertNull(wrappedSettingRow(wrapped?.copy(eligible = false), resources) {})
        assertNull(wrappedSettingRow(wrapped?.copy(window = WrappedWindow(open = false)), resources) {})
        assertEquals("Your 2026 Wrapped", wrappedSettingRow(wrapped, resources) {}?.label)
    }

    @Test
    fun `a long list of choices opens at the current one, in view`() {
        language = "fi"
        show()
        openSection(TvSettingsSection.PLAYBACK)
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_DOWN, times = 9)
        tv.press(KEYCODE_DPAD_CENTER)
        assertFocused("Finnish")
        assertTrue(tv.focusIsOnScreen())
    }

    @Test
    fun `the side menu and back returns to the open section or row`() {
        show()
        openSection(TvSettingsSection.PLAYBACK)
        tv.press(KEYCODE_DPAD_LEFT)
        assertEquals("Home", tv.focusedText())
        tv.press(KEYCODE_DPAD_RIGHT)
        assertFocused("Playback")
    }

    @Test
    fun `removing a server leaves focus on what remains`() {
        show()
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("Barn")
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("twice OK only asks", listOf("Attic", "Barn"), servers)
        assertFocused("Cancel")
        tv.press(KEYCODE_DPAD_CENTER)
        assertFocused("Barn")

        tv.press(KEYCODE_DPAD_CENTER, times = 2)
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("Attic"), servers)
        assertFocused("Add Server")
    }

    private fun pickUp(name: String) {
        show()
        openSection(TvSettingsSection.HOME)
        tv.press(KEYCODE_DPAD_RIGHT)
        while (name !in tv.focusedWords()) tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_CENTER)
    }

    private fun remove(name: String) {
        editorRows = editorRows.filterNot { it.id == name }
        tv.compose.waitForIdle()
    }

    @Test
    fun `a picked row that a refresh removes is let go, and focus stays in the list`() {
        pickUp("Dashboard")
        remove("Dashboard")
        assertFocused("Requests")
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("nothing was dropped", emptyList<String>(), done)
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_UP)
        assertFocused("Lists")
    }

    @Test
    fun `a picked row keeps its neighbours when another goes or comes`() {
        pickUp("Dashboard")
        tv.press(KEYCODE_DPAD_UP, times = 2)
        // Now between Documentaries and Lists, whatever goes from further up.
        remove("Search")
        tv.press(KEYCODE_DPAD_CENTER)
        val names = editorRows.map { it.name }
        assertEquals("Documentaries", names[names.indexOf("Dashboard") - 1])
        assertEquals("Lists", names[names.indexOf("Dashboard") + 1])
    }

    @Test
    fun `a row that arrives above doesn't shift where a picked one drops`() {
        pickUp("Movies")
        tv.press(KEYCODE_DPAD_DOWN)
        editorRows = listOf(TvEditorRow("new", "Anime", isOnHome = true, isInMenu = true)) + editorRows
        tv.compose.waitForIdle()
        assertFocused("Movies")
        tv.press(KEYCODE_DPAD_CENTER)
        val names = editorRows.map { it.name }
        assertEquals("TV Shows", names[names.indexOf("Movies") - 1])
        assertEquals("Documentaries", names[names.indexOf("Movies") + 1])
    }

    @Test
    fun `the last rows can go while the last one is picked up`() {
        pickUp("Requests")
        tv.press(KEYCODE_DPAD_DOWN)
        remove("Dashboard")
        remove("Lists")
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("Requests", editorRows.last().name)
        assertFocused("Requests")
    }

    @Test
    fun `Sign Out asks first, with Cancel in focus`() {
        show()
        openSection(TvSettingsSection.SIGN_OUT)
        tv.press(KEYCODE_DPAD_CENTER)
        assertFocused("Cancel")
        tv.press(KEYCODE_DPAD_CENTER)
        assertFocused("Sign Out")
        assertEquals(emptyList<String>(), done)
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("sign out"), done)
    }

    @Test
    fun `OK picks a row up, arrows move it, and only OK again saves it`() {
        show()
        openSection(TvSettingsSection.HOME)
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_DOWN, times = 4)
        assertFocused("TV Shows")
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_UP, times = 2)
        assertFocused("TV Shows")
        tv.press(KEYCODE_DPAD_LEFT)
        assertFocused("TV Shows")
        assertEquals("nothing is saved on the way", emptyList<String>(), done)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("TV Shows to Continue Watching"), done)
        assertFocused("TV Shows")
        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("Continue Watching")
    }

    @Test
    fun `Back puts a picked row back, and the ends stop it`() {
        show()
        openSection(TvSettingsSection.HOME)
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_DOWN, times = 20)
        assertFocused("Watchlist")
        assertTrue("followed to the end", tv.focusIsOnScreen())
        tv.press(KEYCODE_BACK)
        assertFocused("Watchlist")
        assertEquals(emptyList<String>(), done)
        tv.press(KEYCODE_DPAD_UP)
        assertFocused("Search")
        tv.press(KEYCODE_BACK)
        assertFocused("Home & Side Menu")
    }

    @Test
    fun `the circles are beside the name, and a place it can't be has none`() {
        show()
        openSection(TvSettingsSection.HOME)
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_DOWN, times = 3)
        tv.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Movies on Home", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("home Movies", "menu Movies"), done)
        tv.press(KEYCODE_DPAD_LEFT, times = 2)
        tv.press(KEYCODE_DPAD_UP)
        assertFocused("Continue Watching")
        tv.press(KEYCODE_DPAD_RIGHT, times = 2)
        assertEquals("Continue Watching on Home", tv.focusedText())
    }

    @Test
    fun `the editor offers nothing that has no page on a TV`() {
        val rows =
            HomeRowConfig.Kind.entries.map { kind ->
                if (kind == HomeRowConfig.Kind.LIBRARY) HomeRowConfig.library("m", "Movies") else HomeRowConfig(kind)
            }
        val offered = tvEditorRows(rows, resources, showLists = true, showsRequests = true, isAdmin = true, hasChannels = true)
        assertEquals(
            listOf("Continue Watching", "Movies", "List", "Requests", "Lists", "Dashboard", "Watchlist", "Search", "SashimiTV"),
            offered.map {
                it.name
            },
        )
        val onHome = offered.filter { it.isOnHome != null }.map { it.name }
        assertEquals("what Home has a row for", listOf("Continue Watching", "Movies", "List", "Requests", "SashimiTV"), onHome)
        assertEquals("the guide", true, offered.last().isInMenu)
        val without = tvEditorRows(rows, resources, showLists = true, showsRequests = true, isAdmin = true, hasChannels = false)
        assertFalse(without.any { it.name == "SashimiTV" })
        val hidden = listOf(HomeRowConfig.requests().copy(isEnabled = false))
        assertEquals(false, tvEditorRows(hidden, resources, showLists = true, showsRequests = true, isAdmin = false).single().isOnHome)
    }

    @Test
    fun `the editor lists what applies`() {
        val rows =
            listOf(HomeRowConfig.continueWatching(), HomeRowConfig.library("m", "Movies").copy(isEnabled = false, showInSideMenu = false))
        val shown = tvEditorRows(rows, resources, showLists = true, showsRequests = false, isAdmin = false)
        assertEquals(listOf("Continue Watching", "Movies"), shown.map { it.name })
        assertEquals(null, shown[0].isInMenu)
        assertEquals("Only reachable from Search", shown[1].note)
    }

    @Test
    fun screenshots() {
        show()
        openSection(TvSettingsSection.HOME)
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_DOWN, times = 4)
        tv.press(KEYCODE_DPAD_CENTER)
        tv.screenshot("menu-editor")
        tv.press(KEYCODE_BACK, times = 2)
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.screenshot("settings")
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_DOWN, times = 5)
        tv.screenshot("settings-choice")
    }
}
