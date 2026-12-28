package dev.bitstorm.sashimi.ui.tv.person

import android.app.Application
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.home.SideMenuItem
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.model.MediaStream
import dev.bitstorm.sashimi.core.model.PersonInfo
import dev.bitstorm.sashimi.core.person.ServerMediaGroup
import dev.bitstorm.sashimi.core.person.ServerMediaResult
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.ui.nav.DetailRoute
import dev.bitstorm.sashimi.ui.nav.HomeRoute
import dev.bitstorm.sashimi.ui.person.FilmographyState
import dev.bitstorm.sashimi.ui.tv.TvComposeRule
import dev.bitstorm.sashimi.ui.tv.shell.TvAccount
import dev.bitstorm.sashimi.ui.tv.shell.TvComingSoon
import dev.bitstorm.sashimi.ui.tv.shell.TvSections
import dev.bitstorm.sashimi.ui.util.uiText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A person's page with a remote. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w960dp-h540dp-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvPersonTest {
    @get:Rule
    val tv = TvComposeRule()

    private val ruth = PersonInfo(id = "ruth", name = "Ruth Amadi", role = "Nell Marrow", type = "Actor", primaryImageTag = "p")
    private val lantern = ServerConfig(id = "a", name = "Lantern House", url = "http://a.test", username = "Alice", userId = "1")
    private val cabin = ServerConfig(id = "b", name = "Cabin", url = "http://b.test", username = "Alice", userId = "1")

    private val names =
        listOf(
            "The Glass Orchard",
            "Night Desk",
            "Salt and Thunder",
            "Eleven Lanterns",
            "Juniper Road",
            "Half Acre",
            "Kestrel Point",
            "Lowlight",
        )

    private fun title(
        name: String,
        vararg on: ServerConfig,
    ) = ServerMediaGroup(
        name,
        on.map { server ->
            val item =
                BaseItemDto(
                    id = "$name on ${server.id}",
                    name = name,
                    type = if (name == "Night Desk") ItemType.SERIES else ItemType.MOVIE,
                    productionYear = 2024,
                    communityRating = 7.1,
                    mediaStreams = listOf(MediaStream(type = "Video", width = 3840, height = 2160)),
                )
            ServerMediaResult(item, server.id, server.name)
        },
    )

    private var state: FilmographyState by mutableStateOf(FilmographyState.Loading)
    private val opened = mutableListOf<String>()
    private var retries = 0

    private fun show(
        state: FilmographyState,
        servers: List<ServerConfig> = listOf(lantern),
    ) {
        this.state = state
        tv.show {
            // Beside the side menu, where focus goes if the page doesn't keep it.
            TvSections(listOf(SideMenuItem.Home, SideMenuItem.Settings), TvAccount("Alice", emptyList(), null, {}, {})) { nav ->
                NavHost(nav, HomeRoute) {
                    composable<HomeRoute> {
                        TvPerson(
                            ruth,
                            this@TvPersonTest.state,
                            servers,
                            onOpen = {
                                opened += it.id
                                nav.navigate(DetailRoute(it.item.id, serverId = it.serverId))
                            },
                            onRetry = {
                                retries++
                                this@TvPersonTest.state = FilmographyState.Loading
                            },
                        )
                    }
                    composable<DetailRoute> { TvComingSoon("Title page") }
                }
            }
        }
    }

    private fun loaded(vararg groups: ServerMediaGroup) = FilmographyState.Loaded(groups.toList(), failedServerCount = 0)

    private fun assertFocused(name: String) = assertTrue("$name should have focus, not ${tv.focusedWords()}", name in tv.focusedWords())

    @Test
    fun `it starts on the first title, one OK opens it, and Back returns to the one left`() {
        show(FilmographyState.Loading)
        state = loaded(*names.map { title(it, lantern) }.toTypedArray())
        tv.compose.waitForIdle()
        assertFocused("The Glass Orchard")
        assertTrue(tv.focusIsVisible())

        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("Kestrel Point")
        assertTrue(tv.focusIsOnScreen())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("a:Kestrel Point on a"), opened)

        tv.press(KEYCODE_BACK)
        assertFocused("Kestrel Point")
        tv.screenshot("person")
    }

    @Test
    fun `a title on two servers asks which one, and Back goes on where it was`() {
        show(loaded(title("Lowlight", lantern), title("Half Acre", lantern, cabin)), listOf(lantern, cabin))
        tv.press(KEYCODE_DPAD_RIGHT)
        assertTrue("it says there is a choice: ${tv.focusedWords()}", "2024 · 2 servers" in tv.focusedWords())
        tv.press(KEYCODE_DPAD_CENTER)
        tv.text("Choose a Server").assertExists()
        assertEquals("Lantern House · 4K", tv.focusedText())
        tv.screenshot("person-servers")
        tv.press(KEYCODE_BACK)
        assertFocused("Half Acre")
        assertEquals(emptyList<String>(), opened)

        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("the copy on the server chosen", listOf("b:Half Acre on b"), opened)
        tv.press(KEYCODE_BACK)
        tv.compose.onAllNodesWithText("Choose a Server").assertCountEquals(0)
        assertFocused("Half Acre")
    }

    @Test
    fun `how many servers have a title fits under its poster`() {
        val servers = List(10) { lantern.copy(id = "$it", name = "Server $it") }
        show(loaded(title("Half Acre", *servers.toTypedArray()), title("Night Desk", *servers.toTypedArray())), servers)
        val notes = tv.compose.onAllNodesWithText("10 servers", substring = true, useUnmergedTree = true)
        notes.assertCountEquals(2)
        notes.fetchSemanticsNodes().forEach { node ->
            val drawn = mutableListOf<TextLayoutResult>()
            node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(drawn)
            assertFalse("cut off", drawn.single().isLineEllipsized(0))
        }
    }

    @Test
    fun `posters scrolling up don't cover the note about a server`() {
        show(
            FilmographyState.Loaded((names + names.map { "$it Again" }).map { title(it, lantern, cabin) }, failedServerCount = 1),
            listOf(lantern, cabin),
        )
        val note = tv.text("1 server couldn't be reached, so this list may be incomplete.")
        val before = note.captureToImage().asAndroidBitmap()
        tv.press(KEYCODE_DPAD_DOWN, times = 2)
        assertTrue(tv.focusIsOnScreen())
        assertTrue("the note is drawn over", before.sameAs(note.captureToImage().asAndroidBitmap()))
        tv.screenshot("person-note")
    }

    @Test
    fun `a failure can be tried again, and ends on the titles`() {
        show(FilmographyState.Failed(uiText(R.string.detail_person_check_connection)))
        assertEquals("Try Again", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(1, retries)
        state = loaded(title("Lowlight", lantern))
        tv.compose.waitForIdle()
        assertFocused("Lowlight")
    }

    @Test
    fun `it says when a server didn't answer, and when there is nothing else`() {
        show(FilmographyState.Loaded(emptyList(), failedServerCount = 1), listOf(lantern, cabin))
        tv.text("Filmography Across Servers").assertExists()
        tv.text("1 server couldn't be reached, so this list may be incomplete.").assertExists()
        tv.text("No Other Movies or Shows").assertExists()
    }
}
