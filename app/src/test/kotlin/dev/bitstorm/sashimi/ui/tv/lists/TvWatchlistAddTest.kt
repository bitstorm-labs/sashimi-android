package dev.bitstorm.sashimi.ui.tv.lists

import android.app.Application
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import dev.bitstorm.sashimi.core.lists.LinkPrompt
import dev.bitstorm.sashimi.core.lists.WatchlistSearchHit
import dev.bitstorm.sashimi.core.lists.WatchlistSearchResult
import dev.bitstorm.sashimi.core.lists.WatchlistTitleDetails
import dev.bitstorm.sashimi.core.lists.WatchlistTitleRef
import dev.bitstorm.sashimi.core.lists.WatchlistV2
import dev.bitstorm.sashimi.ui.lists.TitleDetailsState
import dev.bitstorm.sashimi.ui.lists.WatchlistAddUiState
import dev.bitstorm.sashimi.ui.lists.WatchlistTitleUiState
import dev.bitstorm.sashimi.ui.nav.DetailRoute
import dev.bitstorm.sashimi.ui.nav.HomeRoute
import dev.bitstorm.sashimi.ui.tv.TvComposeRule
import dev.bitstorm.sashimi.ui.tv.shell.TvComingSoon
import dev.bitstorm.sashimi.ui.util.UiText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Finding titles for the Watchlist, and the page of one the server doesn't have. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w960dp-h540dp-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvWatchlistAddTest {
    @get:Rule
    val tv = TvComposeRule()

    private var state by mutableStateOf(WatchlistAddUiState())
    private val done = mutableListOf<String>()

    private fun hit(
        name: String,
        isOnServer: Boolean = false,
    ) = WatchlistSearchHit(
        type = "Movie",
        title = name,
        year = 2024,
        tmdbId = name,
        posterUrl = "http://pictures.test/$name.jpg",
        itemId = "item-$name".takeIf { isOnServer },
    )

    private val found =
        WatchlistSearchResult(
            query = "la",
            onServer = listOf(hit("Eleven Lanterns", isOnServer = true)),
            notOnServer = listOf(hit("The Glass Orchard"), hit("Lantern Hill"), hit("Glasswork"), hit("Landfall"), hit("Late Ferry")),
        )

    private fun show() =
        tv.show {
            val nav = rememberNavController()
            NavHost(nav, HomeRoute) {
                composable<HomeRoute> {
                    TvWatchlistAdd(
                        state = state,
                        onEdit = { state = state.copy(text = it(state.text)) },
                        onAdd = {
                            done += "add ${it.title}"
                            state = state.copy(adding = state.adding + WatchlistV2.key(it))
                        },
                        onOpen = {
                            done += "open ${it.title}"
                            nav.navigate(DetailRoute(it.title))
                        },
                        onRetry = { done += "retry" },
                    )
                }
                composable<DetailRoute> { TvComingSoon("Title page") }
            }
        }

    private fun answer(result: WatchlistSearchResult) {
        state = state.copy(result = result)
        tv.compose.waitForIdle()
    }

    private fun assertFocused(name: String) = assertTrue("$name should have focus, not ${tv.focusedWords()}", name in tv.focusedWords())

    @Test
    fun `letters search, and each title found can be added or opened`() {
        show()
        assertEquals("A", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("a", state.text)
        answer(found)
        assertEquals("an answer leaves the viewer on the keys", "A", tv.focusedText())

        tv.press(KEYCODE_DPAD_RIGHT, times = 6)
        assertFocused("Eleven Lanterns")
        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("The Glass Orchard")
        tv.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Add The Glass Orchard", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("add The Glass Orchard"), done)
        state = state.copy(adding = emptySet(), added = mapOf(WatchlistV2.key(hit("The Glass Orchard")) to "1"))
        tv.compose.waitForIdle()
        assertEquals("The Glass Orchard added", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("a second OK adds nothing", 1, done.size)
        tv.screenshot("watchlist-add")

        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_LEFT)
        assertFocused("Lantern Hill")
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("open Lantern Hill", done.last())
        tv.press(KEYCODE_BACK)
        assertFocused("Lantern Hill")
    }

    @Test
    fun `an answer that takes the place of what had focus goes back to the keys`() {
        show()
        tv.press(KEYCODE_DPAD_CENTER)
        answer(found)
        tv.press(KEYCODE_DPAD_RIGHT, times = 6)
        answer(WatchlistSearchResult(query = "lat", notOnServer = listOf(hit("Late Ferry"))))
        assertEquals("a key, not ${tv.focusedText()}", 1, tv.focusedText().length)
    }

    @Test
    fun `a failure can be tried again`() {
        state = WatchlistAddUiState(text = "la", error = UiText.Raw("Couldn't reach your server. Try again."))
        show()
        tv.press(KEYCODE_DPAD_RIGHT, times = 6)
        assertEquals("Try Again", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("retry"), done)
        assertEquals("the key it was left on", "F", tv.focusedText())
    }

    @Test
    fun `a title the server doesn't have can be added, and taken off again`() {
        val ref = WatchlistTitleRef("Movie", "The Glass Orchard", 2024, "http://pictures.test/a.jpg", tmdbId = "1")
        var page by mutableStateOf(WatchlistTitleUiState())
        tv.show { TvWatchlistTitle(ref, page, onToggle = { done += "toggle" }, onRetry = { done += "retry" }) }
        assertEquals("focus has a place, and nothing is claimed yet", "Checking…", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(emptyList<String>(), done)

        page = page.copy(details = TitleDetailsState.Failed(UiText.Raw("Couldn't reach your server. Try again.")), watchlistKnown = true)
        tv.compose.waitForIdle()
        tv.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Try Again", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        val details =
            WatchlistTitleDetails(
                type = "Movie",
                title = "The Glass Orchard",
                year = 2024,
                overview = "Two sisters inherit an orchard and the feud that came with it.",
                backdropUrl = "http://pictures.test/b.jpg",
                runtimeMinutes = 118,
                genres = listOf("Drama"),
                source = "TMDB",
            )
        page = page.copy(details = TitleDetailsState.Ready(details), watchlistKnown = true)
        tv.compose.waitForIdle()
        assertEquals("Try Again has gone, and focus with it", "Add to Watchlist", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        page = page.copy(saving = true)
        tv.compose.waitForIdle()
        assertEquals("Saving…", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        page = page.copy(entryId = "1", saving = false)
        tv.compose.waitForIdle()
        assertEquals("On Watchlist", tv.focusedText())
        assertEquals(listOf("retry", "toggle"), done)
        tv.screenshot("watchlist-title")
    }

    @Test
    fun `when the Watchlist can't be checked the page says so and tries again, also for a title nobody knows`() {
        val ref = WatchlistTitleRef("Movie", "The Glass Orchard", 2024, null, tmdbId = "1")
        var page by mutableStateOf(WatchlistTitleUiState(details = TitleDetailsState.Unavailable, watchlistFailed = true))
        tv.show { TvWatchlistTitle(ref, page, onToggle = { done += "toggle" }, onRetry = { done += "retry" }) }
        tv.text("Not on your server · Details aren't available. · Couldn't check your Watchlist.").assertExists()
        assertEquals("Try Again", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        page = WatchlistTitleUiState()
        tv.compose.waitForIdle()
        assertEquals("Checking…", tv.focusedText())
        page = WatchlistTitleUiState(details = TitleDetailsState.Unavailable, watchlistKnown = true, entryId = "1")
        tv.compose.waitForIdle()
        assertEquals("On Watchlist", tv.focusedText())
        assertEquals(listOf("retry"), done)
    }

    @Test
    fun `a question about Plex starts on the answer that changes nothing`() {
        val answers = mutableListOf<Boolean>()
        var prompt by mutableStateOf<LinkPrompt?>(LinkPrompt.Replace("bob"))
        tv.show {
            TvWatchlistPrompts(prompt, onAnswer = {
                answers += it
                prompt = null
            }) {}
        }
        assertEquals("Keep", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf(false), answers)
        prompt = LinkPrompt.Offer
        tv.compose.waitForIdle()
        assertEquals("Not Now", tv.focusedText())
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf(false, true), answers)
    }
}
