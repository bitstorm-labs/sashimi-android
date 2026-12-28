package dev.bitstorm.sashimi.ui.tv.home

import android.app.Application
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.requestFocus
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ApplicationProvider
import dev.bitstorm.sashimi.core.channels.ChannelCard
import dev.bitstorm.sashimi.core.channels.Programme
import dev.bitstorm.sashimi.core.channels.VirtualChannel
import dev.bitstorm.sashimi.core.home.HomeRowConfig
import dev.bitstorm.sashimi.core.home.SideMenuItem
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.model.JellyfinLibrary
import dev.bitstorm.sashimi.core.model.MediaStream
import dev.bitstorm.sashimi.core.model.UserItemDataDto
import dev.bitstorm.sashimi.core.network.ServerFailure
import dev.bitstorm.sashimi.core.seerr.SeerrDay
import dev.bitstorm.sashimi.core.seerr.SeerrRequestEvent
import dev.bitstorm.sashimi.core.seerr.SeerrRequestState
import dev.bitstorm.sashimi.core.seerr.SeerrRequestSubtitle
import dev.bitstorm.sashimi.core.wrapped.Wrapped
import dev.bitstorm.sashimi.core.wrapped.WrappedWindow
import dev.bitstorm.sashimi.ui.channels.aFilm
import dev.bitstorm.sashimi.ui.channels.guideChannel
import dev.bitstorm.sashimi.ui.home.HomeUiState
import dev.bitstorm.sashimi.ui.nav.DetailRoute
import dev.bitstorm.sashimi.ui.nav.HomeRoute
import dev.bitstorm.sashimi.ui.nav.SeerrTitleRoute
import dev.bitstorm.sashimi.ui.nav.WrappedRoute
import dev.bitstorm.sashimi.ui.tv.TvComposeRule
import dev.bitstorm.sashimi.ui.tv.components.TvCardItem
import dev.bitstorm.sashimi.ui.tv.components.rememberTvSlowOpen
import dev.bitstorm.sashimi.ui.tv.components.tvItemMenuRows
import dev.bitstorm.sashimi.ui.tv.shell.TvAccount
import dev.bitstorm.sashimi.ui.tv.shell.TvComingSoon
import dev.bitstorm.sashimi.ui.tv.shell.TvSections
import dev.bitstorm.sashimi.ui.tv.wrapped.TvWrappedStory
import dev.bitstorm.sashimi.ui.util.UiText
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant

private const val MINUTE = 600_000_000L

/** Home inside the real side menu, with a remote. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w960dp-h540dp-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvHomeTest {
    @get:Rule
    val tv = TvComposeRule()

    private var rows by mutableStateOf<List<TvHomeRow>>(emptyList())
    private var account by mutableStateOf("alice")
    private var failure by mutableStateOf<ServerFailure?>(null)
    private var isLoading by mutableStateOf(false)
    private var hero by mutableStateOf<List<HeroTitle>>(emptyList())
    private val opened = mutableListOf<String>()
    private val played = mutableListOf<String>()
    private var retries = 0
    private val chosen = mutableListOf<String>()

    private fun movie(name: String) =
        TvCardItem(
            BaseItemDto(
                id = name,
                name = name,
                type = ItemType.MOVIE,
                productionYear = 2024,
                communityRating = 7.2,
                mediaStreams = listOf(MediaStream(type = "Video", width = 3840, height = 2160)),
            ),
        )

    private fun episode(
        show: String,
        name: String,
        playedPart: Double,
    ) = TvCardItem(
        BaseItemDto(
            id = name,
            name = name,
            type = ItemType.EPISODE,
            seriesName = show,
            parentIndexNumber = 2,
            indexNumber = 4,
            runTimeTicks = 52 * MINUTE,
            userData = UserItemDataDto(playbackPositionTicks = (52 * MINUTE * playedPart).toLong()),
        ),
    )

    private fun row(
        title: String,
        vararg names: String,
    ) = TvHomeRow(key = title, title = UiText.Raw(title), cards = names.map { movie(it) })

    private val watching =
        TvHomeRow(
            key = "cw",
            title = UiText.Raw("Continue Watching"),
            cards =
                listOf(
                    episode("Marrow Bay Radio", "Dead Air After Midnight", 0.4),
                    episode("Night Desk", "The Quiet Floor", 0.6),
                    episode("Harbour Nine", "Low Tide", 0.2),
                ),
            isContinueWatching = true,
        )

    private fun show() =
        tv.show {
            TvSections(
                items = listOf(SideMenuItem.Home, SideMenuItem.Settings),
                account = TvAccount("Alice", emptyList(), null, {}, {}),
            ) { nav -> Host(nav) }
        }

    @Composable
    private fun Host(nav: NavHostController) {
        this.nav = nav
        NavHost(nav, HomeRoute) {
            composable<HomeRoute> {
                TvHome(
                    account = account,
                    rows = rows,
                    hero = hero,
                    isLoading = isLoading,
                    failure = failure,
                    onOpen = {
                        opened += it.item.name
                        nav.navigate(DetailRoute(it.item.id))
                    },
                    onPlay = { played += it.item.name },
                    onRetry = { retries++ },
                    menuRows = { row, card ->
                        tvItemMenuRows(
                            ApplicationProvider.getApplicationContext<android.content.Context>().resources,
                            card.item,
                            isAdmin = true,
                            onRemove = if (row.isContinueWatching) ({ remove(card) }) else null,
                        ) { chosen += it.name }
                    },
                    onOpenRequest = {
                        opened += it.title
                        nav.navigate(SeerrTitleRoute(it))
                    },
                    onOpenWrapped = {
                        opened += "$it"
                        nav.navigate(WrappedRoute(it))
                    },
                    onHideWrapped = { rows = rows.filter { it.wrappedYears.isEmpty() } },
                    onOpenChannel = { opened += it.channel.name },
                )
            }
            composable<DetailRoute> { TvComingSoon("Title page") }
            composable<SeerrTitleRoute> { TvComingSoon("Request page") }
            composable<WrappedRoute> {
                val year = story
                if (year == null) TvComingSoon("Story") else TvWrappedStory(year, { _, _ -> null }, onClose = { nav.popBackStack() })
            }
        }
    }

    private fun programme(
        name: String,
        startsInMinutes: Long,
        minutes: Long,
    ): Programme {
        val start = Instant.now().plusSeconds(startsInMinutes * 60)
        return Programme(name, start, start.plusSeconds(minutes * 60), name = name, type = "Movie")
    }

    private fun channels(): TvHomeRow {
        val films = VirtualChannel("one", "Late Films", 1, logo = "x")
        val night = VirtualChannel("two", "Night Shows", 2)
        val drama = episode("Night Desk", "The Quiet Floor", 0.0).item
        val film =
            movie("Winter Atlas").item.copy(
                productionYear = 2019,
                communityRating = 7.8,
                officialRating = "PG-13",
                runTimeTicks =
                    112 * MINUTE,
            )
        return TvHomeRow(
            key = "channels",
            title = UiText.Raw("SashimiTV"),
            cards = emptyList(),
            channels =
                listOf(
                    ChannelCard(films, programme("Winter Atlas", -40, 60), programme("Low Tide", 20, 90), film),
                    ChannelCard(night, programme("Night Desk", -10, 30), programme("Harbour Nine", 20, 30), drama),
                    ChannelCard(VirtualChannel("three", "Kids", 3), next = programme("Kettle & Crow", 300, 30)),
                ),
        )
    }

    @Test
    fun `channels say what is on, also to TalkBack, and one off the air keeps its place`() {
        rows = listOf(watching, channels(), row("Recently Added Movies", "Winter Atlas", "The Paper Regatta"))
        show()
        tv.press(KEYCODE_DPAD_DOWN)
        idle()
        tv.screenshot("home-channels")
        assertTrue(tv.focusedText(), tv.focusedText().startsWith("Late Films, now Winter Atlas. 20 minutes left. Next: Low Tide"))
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_RIGHT, times = 2)
        assertTrue(tv.focusedText(), tv.focusedText().startsWith("Kids, off the air. Back at "))
        assertEquals("and not what is written on its picture as well", 1, tv.focusedSpeech().size)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("the page says what that means", listOf("Late Films", "Kids"), opened)
    }

    @Test
    fun `a channel with nothing coming and no description is back later`() {
        rows = listOf(channels().copy(channels = listOf(ChannelCard(VirtualChannel("three", "Kids", 3, description = "")))))
        show()
        tv.text("Back later").assertExists()
        assertEquals("Kids, off the air. Back later", tv.focusedText())
    }

    private lateinit var nav: NavHostController

    /** What the story shows, for a test that needs the real one. */
    private var story: Wrapped? = null

    private fun arrived(day: SeerrDay) = SeerrRequestSubtitle.Dated(SeerrRequestEvent.ARRIVED, day)

    private fun requests(vararg requests: TvHomeRequest) =
        TvHomeRow(key = "requests", title = UiText.Raw("Recent Requests"), cards = emptyList(), requests = requests.toList())

    private val winter = homeRequest(1, "Winter Atlas", SeerrRequestState.Pending, "Nell")
    private val kettle = homeRequest(2, "Kettle & Crow", SeerrRequestState.Coming(0.46), "Augie", approvedTuesday(46))
    private val regatta = homeRequest(3, "The Paper Regatta", SeerrRequestState.Ready, "Wick", arrived(SeerrDay.Yesterday))

    private fun remove(card: TvCardItem) {
        rows =
            rows
                .map { row -> row.copy(cards = row.cards?.filterNot { it.item.id == card.item.id }) }
                .filterNot { it.cards?.isEmpty() == true }
    }

    private fun idle() = tv.compose.waitForIdle()

    private fun focused() = tv.focusedText()

    private fun assertFocused(name: String) = assertTrue("$name should have focus, not ${tv.focusedWords()}", name in tv.focusedWords())

    @Test
    fun `focus waits for the first row, then starts on its first card`() {
        rows = listOf(watching.copy(cards = null), row("Movies", "A", "B"))
        show()
        // The side menu may have it, as Android gives focus to something at launch; no card may yet.
        assertFalse("a row above is still loading", tv.hasFocus() && focused() != "Home")

        rows = listOf(watching, row("Movies", "A", "B"))
        idle()
        assertFocused("Marrow Bay Radio")
    }

    @Test
    fun `rows that load late don't pull a viewer out of the side menu`() {
        rows = listOf(row("Movies").copy(cards = null))
        show()
        tv.press(KEYCODE_DPAD_LEFT)
        assertEquals("Home", focused())

        rows = listOf(row("Movies", "A", "B"))
        idle()
        assertEquals("Home", focused())
        tv.press(KEYCODE_DPAD_RIGHT)
        assertFocused("A")
    }

    @Test
    fun `each row remembers its card, and a refresh moves nothing`() {
        rows = listOf(watching, row("Movies", "A", "B", "C"), row("Shows", "D", "E"))
        show()
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_RIGHT, times = 2)
        assertFocused("C")
        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("D")
        tv.press(KEYCODE_DPAD_UP)
        assertFocused("C")

        rows = listOf(watching, row("Movies", "New", "A", "B", "C"), row("Shows", "D", "E"))
        idle()
        assertFocused("C")
    }

    @Test
    fun `Back from a title returns to the card that opened it`() {
        rows = listOf(watching, row("Movies", "A", "B", "C"), row("Shows", "D", "E"))
        show()
        tv.press(KEYCODE_DPAD_DOWN, times = 2)
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("E"), opened)
        assertEquals("Title page: coming soon", focused())

        tv.press(KEYCODE_BACK)
        assertFocused("E")
    }

    @Test
    fun `Left into the menu and Right again returns to the same card, from any row`() {
        rows = listOf(watching, row("Movies", "A", "B", "C"), row("Shows", "D", "E"), row("Kids", "F", "G"))
        show()
        for (card in listOf("Night Desk", "B", "E", "G")) {
            if (card != "Night Desk") tv.press(KEYCODE_DPAD_DOWN)
            // Left from the second card reaches the first, and again the menu.
            if (card !in tv.focusedWords()) tv.press(KEYCODE_DPAD_RIGHT)
            assertFocused(card)
            tv.press(KEYCODE_DPAD_LEFT, times = 2)
            assertEquals("Home", focused())
            tv.press(KEYCODE_DPAD_RIGHT)
            val first = mapOf("Night Desk" to "Marrow Bay Radio", "B" to "A", "E" to "D", "G" to "F").getValue(card)
            assertFocused(first)
        }
    }

    @Test
    fun `a card that a refresh moves stays in view with focus`() {
        val many = (1..12).map { "Film $it" }.toTypedArray()
        rows = listOf(row("Movies", *many), row("Shows", "D"))
        show()
        tv.press(KEYCODE_DPAD_RIGHT, times = 9)
        assertFocused("Film 10")
        assertTrue(tv.focusIsOnScreen())
        rows = listOf(row("Movies", "Film 10", *(many.toList() - "Film 10").toTypedArray()), row("Shows", "D"))
        idle()
        assertFocused("Film 10")
        assertTrue("moved to the front", tv.focusIsOnScreen())
        rows = listOf(row("Movies", *(many.toList() - "Film 10").toTypedArray(), "Film 10"), row("Shows", "D"))
        idle()
        assertFocused("Film 10")
        assertTrue("moved to the end", tv.focusIsOnScreen())
    }

    @Test
    fun `Continue Watching that fails to load says so, and Try Again hands focus to its cards`() {
        val failed =
            TvHomeRow(
                "cw",
                UiText.Raw("Continue Watching"),
                emptyList(),
                isContinueWatching = true,
                notice = UiText.Raw("Couldn't load it."),
            )
        rows = listOf(failed, row("Movies", "A"))
        show()
        tv.text("Couldn't load it.").assertExists()
        assertEquals("Try Again", focused())
        assertEquals("TalkBack says why", "Couldn't load it.", tv.focusedState())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(1, retries)
        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("A")
        tv.press(KEYCODE_DPAD_UP)
        assertEquals("Try Again", focused())

        rows = listOf(watching.copy(key = "cw"), row("Movies", "A"))
        idle()
        assertFocused("Marrow Bay Radio")
    }

    @Test
    fun `moving on from Try Again leaves the next row on the card it was left on`() {
        val films = (1..12).map { "Film $it" }.toTypedArray()
        val failed =
            TvHomeRow(
                "cw",
                UiText.Raw("Continue Watching"),
                emptyList(),
                isContinueWatching = true,
                notice = UiText.Raw("Couldn't load it."),
            )
        rows = listOf(failed, row("Movies", *films))
        show()
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_RIGHT, times = 6)
        assertFocused("Film 7")
        tv.press(KEYCODE_DPAD_UP)
        assertEquals("Try Again", focused())
        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("Film 7")
    }

    @Test
    fun `coming back waits for the row that was in use, when another loads first`() {
        rows = listOf(watching, row("Movies", "A", "B"), row("Shows", "D", "E"))
        show()
        tv.press(KEYCODE_DPAD_DOWN, times = 2)
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("Title page: coming soon", focused())

        // As after the app was stopped and started again: only what was saved is known.
        rows = rows.map { it.copy(cards = null) }
        tv.press(KEYCODE_BACK)
        rows = listOf(watching, row("Movies", "A", "B"), row("Shows").copy(cards = null))
        idle()
        rows = listOf(watching, row("Movies", "A", "B"), row("Shows", "D", "E"))
        idle()
        assertFocused("E")
    }

    @Test
    fun `a Play that is slow to find its episode opens once, and only over the page it was pressed on`() {
        val answers = mutableListOf<CompletableDeferred<Unit>>()
        lateinit var press: () -> Unit
        lateinit var leave: () -> Unit
        var opens = 0
        val count: () -> Unit = { opens++ }
        tv.show {
            val nav = rememberNavController()
            NavHost(nav, HomeRoute) {
                composable<HomeRoute> {
                    val open = rememberTvSlowOpen()
                    press = {
                        open {
                            CompletableDeferred<Unit>().also { answers += it }.await()
                            count
                        }
                    }
                    leave = { nav.navigate(DetailRoute("x")) }
                    TvComingSoon("Home")
                }
                composable<DetailRoute> { TvComingSoon("Title page") }
            }
        }

        fun answer() {
            tv.compose.runOnUiThread { answers.forEach { it.complete(Unit) } }
            idle()
        }
        tv.compose.runOnUiThread {
            press()
            press()
        }
        idle()
        answer()
        assertEquals("pressed twice", 1, opens)

        tv.compose.runOnUiThread { press() }
        idle()
        tv.compose.runOnUiThread { leave() }
        idle()
        answer()
        assertEquals("left before the answer", 1, opens)
    }

    @Test
    fun `holding OK opens the item menu, and Back returns to the card`() {
        rows = listOf(watching, row("Movies", "A", "B"))
        show()
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.hold(KEYCODE_DPAD_CENTER)
        tv.release(KEYCODE_DPAD_CENTER)
        assertEquals("Play", focused())
        assertEquals(emptyList<String>(), opened + chosen)

        tv.press(KEYCODE_BACK)
        assertFocused("B")
    }

    @Test
    fun `the menu has everything but Download, and choosing closes it`() {
        rows = listOf(row("Movies", "A", "B"))
        show()
        tv.hold(KEYCODE_DPAD_CENTER)
        tv.release(KEYCODE_DPAD_CENTER)
        val seen = mutableListOf(focused())
        while (true) {
            tv.press(KEYCODE_DPAD_DOWN)
            if (focused() == seen.last()) break
            seen += focused()
        }
        assertEquals(listOf("Play", "Mark as Watched", "Add to Favorites", "Refresh Metadata"), seen)

        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("REFRESH_METADATA"), chosen)
        assertFocused("A")
    }

    @Test
    fun `removing a card moves focus to its neighbour, and the last one to the next row`() {
        rows = listOf(watching.copy(cards = watching.cards?.take(2)), row("Movies", "A"))
        show()
        removeFocused()
        assertFocused("Night Desk")
        removeFocused()
        assertFocused("A")
    }

    private fun removeFocused() {
        tv.hold(KEYCODE_DPAD_CENTER)
        tv.release(KEYCODE_DPAD_CENTER)
        assertEquals("Remove from Continue Watching", focused())
        tv.press(KEYCODE_DPAD_CENTER)
        idle()
    }

    @Test
    fun `Play on a Continue Watching card plays it at once`() {
        rows = listOf(watching)
        show()
        tv.press(KEYCODE_MEDIA_PLAY_PAUSE)
        assertEquals(listOf("Dead Air After Midnight"), played)
        assertEquals(emptyList<String>(), opened)
    }

    @Test
    fun `an unreachable server says so, with Try Again in focus`() {
        failure = ServerFailure.UNREACHABLE
        show()
        assertEquals("Try Again", focused())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(1, retries)
        isLoading = true
        idle()
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("one try at a time", 1, retries)
    }

    @Test
    fun `requests that come and go leave the viewer on the card they were on`() {
        val movies = row("Movies", "A", "B", "C")
        val shows = row("Shows", "D", "E")
        for (place in 0..3) {
            rows = listOf(watching, movies, shows)
            if (place == 0) show()
            idle()
            if (place == 0) {
                tv.press(KEYCODE_DPAD_DOWN)
                tv.press(KEYCODE_DPAD_RIGHT)
            }
            assertFocused("B")
            rows = listOf(watching, movies, shows).toMutableList().apply { add(place, requests(winter, kettle)) }
            idle()
            assertFocused("B")
            assertTrue("came at $place", tv.focusIsOnScreen())
            rows = listOf(watching, movies, shows)
            idle()
            assertFocused("B")
            assertTrue("went from $place", tv.focusIsOnScreen())
        }
    }

    private fun top(title: String) =
        tv
            .text(title)
            .fetchSemanticsNode()
            .positionInRoot.y

    @Test
    fun `before the viewer does anything, a row that comes first is where Home starts`() {
        rows = listOf(watching, row("Movies", "A"))
        show()
        assertFocused("Marrow Bay Radio")
        val first = top("Continue Watching")
        rows = listOf(requests(winter, kettle)) + rows
        idle()
        assertFocused("Winter Atlas")
        assertEquals("still at the top", first, top("Recent Requests"))
        // From here on Home is as they left it.
        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("Marrow Bay Radio")
        rows = listOf(row("New", "N")) + rows
        idle()
        assertFocused("Marrow Bay Radio")
    }

    /** The top corner of the hero, which goes black when a lower row is in use. */
    private fun heroIsLit(): Boolean {
        val screen =
            tv.compose
                .onRoot()
                .captureToImage()
                .asAndroidBitmap()
        return screen.getPixel(screen.width - 1, 0) != android.graphics.Color.BLACK
    }

    private fun wheel(
        by: Float,
        turns: Int = 12,
    ) {
        tv.compose.onRoot().performMouseInput {
            moveTo(center)
            repeat(turns) { scroll(by) }
        }
        idle()
    }

    @Test
    fun `a page moved with the wheel stays there when a row arrives, and still comes back to its row`() {
        val libraries = (1..5).map { row("Library $it", "A$it", "B$it", "C$it") }
        rows = listOf(watching) + libraries
        show()
        tv.press(KEYCODE_DPAD_DOWN, times = 2)
        assertFocused("A2")
        val atRest = top("Library 2")
        wheel(1f, turns = 2)
        val moved = top("Library 2")
        assertTrue("cut off", moved < 0)
        rows = listOf(watching, row("New", "N")) + libraries
        idle()
        assertEquals("still where the wheel left it", moved, top("Library 2"))
        tv.press(KEYCODE_DPAD_RIGHT)
        assertFocused("B2")
        assertEquals("back at its row", atRest, top("Library 2"))

        // A screen reader goes to another row without a key.
        wheel(1f, turns = 2)
        tv.compose
            .onNode(hasText("A3") and hasClickAction())
            .requestFocus()
        idle()
        assertFocused("A3")
        assertEquals("at the new row", atRest, top("Library 3"))

        // Out of sight, and a row comes: the page isn't pulled back from under the viewer.
        wheel(-5f)
        assertTrue(heroIsLit())
        rows = listOf(watching, row("New", "N"), row("Newer", "M")) + libraries
        idle()
        assertTrue("still at the top", heroIsLit())
    }

    @Test
    fun `a way back to the row that is cut short is made again`() {
        rows = listOf(watching) + (1..5).map { row("Library $it", "A$it", "B$it") }
        show()
        tv.press(KEYCODE_DPAD_RIGHT)
        val atRest = top("Continue Watching")
        wheel(1f, turns = 5)
        tv.compose.mainClock.autoAdvance = false
        repeat(2) {
            tv.press(KEYCODE_DPAD_LEFT)
            tv.compose.mainClock.advanceTimeByFrame()
            tv.compose.mainClock.advanceTimeByFrame()
        }
        tv.compose.mainClock.autoAdvance = true
        idle()
        assertTrue("stopped halfway", top("Continue Watching") < atRest)
        tv.press(KEYCODE_DPAD_RIGHT)
        assertFocused("Marrow Bay Radio")
        assertEquals(atRest, top("Continue Watching"))
    }

    @Test
    fun `the hero makes way when a pointer's wheel moves the page, and is back at the top`() {
        rows = listOf(watching) + (1..5).map { row("Library $it", "A$it", "B$it") }
        show()

        assertTrue("at first", heroIsLit())
        wheel(1f)
        assertFocused("Marrow Bay Radio")
        assertFalse("rows lie over it", heroIsLit())
        wheel(-5f)
        assertTrue("at the top again", heroIsLit())
        wheel(1f)
        tv.press(KEYCODE_DPAD_RIGHT)
        assertFocused("Night Desk")
        assertTrue("an arrow goes back to the row it is in", tv.focusIsOnScreen())
        assertTrue("which is the first", heroIsLit())
        tv.press(KEYCODE_DPAD_LEFT, times = 2)
        wheel(1f, turns = 5)
        assertTrue("the row is cut off", top("Continue Watching") < 0)
        tv.press(KEYCODE_DPAD_RIGHT)
        assertFocused("Marrow Bay Radio")
        assertTrue("so does coming in from the side menu", tv.focusIsOnScreen())
        tv.press(KEYCODE_DPAD_DOWN, times = 2)
        assertFocused("A2")
        assertFalse("a lower row is in use", heroIsLit())
        wheel(-5f)
        assertTrue("the wheel goes to the top without the focus", heroIsLit())
        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("A3")
        assertFalse("the page is back at the row in use", heroIsLit())
    }

    @Test
    fun `Home opens at the top, whichever row is there first`() {
        val libraries = listOf(row("Movies", "A"), row("Shows", "D"), row("Kids", "F"), row("Anime", "H"))

        fun loaded(count: Int) =
            libraries.mapIndexed { index, row -> if (index >= libraries.size - count) row else row.copy(cards = null) } + requests(winter)
        rows = loaded(0)
        show()
        val tops = mutableListOf<Float>()
        for (count in 0..libraries.size) {
            rows = loaded(count)
            idle()
            tops += top("Movies")
            assertTrue("$count loaded", heroIsLit())
        }
        assertFocused("A")
        assertEquals("the page never moved: $tops", 1, tops.distinct().size)
        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("D")
        assertFalse("a lower row is in use", heroIsLit())
    }

    @Test
    fun `from the side menu a viewer can go to a row before those above it have loaded`() {
        rows = listOf(row("Movies").copy(cards = null), row("Shows", "D", "E"))
        show()
        tv.press(KEYCODE_DPAD_LEFT)
        assertEquals("Home", focused())
        tv.press(KEYCODE_DPAD_RIGHT)
        assertFocused("D")
        assertTrue(tv.focusIsOnScreen())
        rows = listOf(row("Movies", "A"), row("Shows", "D", "E"))
        idle()
        assertFocused("D")
    }

    @Test
    fun `an empty first library isn't a move`() {
        rows = listOf(row("Movies").copy(cards = null), row("Shows", "D"))
        show()
        rows = listOf(row("Shows", "D"))
        idle()
        assertFocused("D")
        rows = listOf(requests(winter), row("Shows", "D"))
        idle()
        assertFocused("Winter Atlas")
    }

    @Test
    fun `a new library doesn't push the first card down while it loads`() {
        val old = listOf(watching, row("Movies", "A"))
        rows = old
        show()
        val first = top("Continue Watching")
        rows = listOf(row("New").copy(cards = null)) + old
        idle()
        assertFocused("Marrow Bay Radio")
        assertEquals(first, top("Continue Watching"))
        rows = listOf(row("New", "N")) + old
        idle()
        assertFocused("N")
        assertEquals(first, top("New"))

        rows = listOf(row("Newer").copy(cards = null)) + rows
        idle()
        // The viewer goes on meanwhile.
        tv.press(KEYCODE_DPAD_RIGHT)
        assertFocused("N")
        assertEquals("the row stays where it is", first, top("New"))
        assertTrue("it is still the first", heroIsLit())
        tv.text("Newer").assertDoesNotExist()
        rows = listOf(row("Newer", "O")) + rows.drop(1)
        idle()
        assertFocused("N")
        tv.press(KEYCODE_DPAD_UP)
        assertFocused("O")
    }

    @Test
    fun `Home that Android closed waits for the row it was on, also when nothing was pressed`() {
        val shows = row("Shows", "D")
        rows = listOf(row("Movies", "A"), shows)
        show()
        assertFocused("A")
        tv.compose.runOnIdle { nav.navigate(DetailRoute("1")) }
        idle()
        // As after the app was stopped and started again: only what was saved is known.
        rows = rows.map { it.copy(cards = null) }
        idle()
        tv.compose.runOnIdle { nav.popBackStack() }
        idle()
        rows = listOf(row("Movies").copy(cards = null), shows)
        idle()
        tv.text("D").assertIsNotFocused()
        tv.text("Movies").assertExists()
        rows = listOf(row("Movies", "A"), shows)
        idle()
        assertFocused("A")
    }

    @Test
    fun `Home opens at the top for the next person`() {
        rows = listOf(watching, row("Movies", "A", "B"), row("Shows", "D"))
        show()
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("Title page: coming soon", focused())
        account = "bob"
        tv.press(KEYCODE_BACK)
        assertFocused("Marrow Bay Radio")
        assertTrue(tv.focusIsOnScreen())
    }

    @Test
    fun `when a row goes, the next one has the focus, also after another came above`() {
        val shows = row("Shows", "D")
        rows = listOf(watching, row("Movies", "A"), shows)
        show()
        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("A")
        rows = listOf(requests(winter)) + rows
        idle()
        assertFocused("A")
        rows = listOf(requests(winter), watching, shows)
        idle()
        assertFocused("D")
    }

    @Test
    fun `a row that comes or goes above doesn't move the card in use on screen`() {
        val movies = row("Movies", "A", "B")
        rows = listOf(watching, movies, row("Shows", "D"))
        show()
        tv.press(KEYCODE_DPAD_RIGHT)
        assertFocused("Night Desk")
        val first = top("Continue Watching")
        rows = listOf(requests(winter)) + rows
        idle()
        assertFocused("Night Desk")
        assertEquals("came above the first row", first, top("Continue Watching"))
        rows = rows.drop(1)
        idle()
        assertFocused("Night Desk")
        assertEquals("and went", first, top("Continue Watching"))

        tv.press(KEYCODE_DPAD_DOWN)
        val second = top("Movies")
        for (place in 0..1) {
            rows = listOf(watching, movies, row("Shows", "D")).toMutableList().apply { add(place, requests(winter)) }
            idle()
            assertEquals("came at $place", second, top("Movies"))
            rows = listOf(watching, movies, row("Shows", "D"))
            idle()
            assertEquals("went from $place", second, top("Movies"))
        }
    }

    private val wrapped = TvHomeRow("wrapped", UiText.Raw("Sashimi Wrapped"), cards = emptyList(), wrappedYears = listOf(2026, 2025))

    @Test
    fun `Wrapped has the first focus, opens a year, and Back returns to it`() {
        rows = listOf(wrapped, watching, row("Movies", "A"))
        show()
        assertFocused("Your 2026, wrapped")
        assertTrue(tv.focusIsVisible())
        tv.screenshot("wrapped-home")
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("2025"), opened)
        assertEquals("Story: coming soon", focused())
        tv.press(KEYCODE_BACK)
        assertFocused("Your 2025, wrapped")
    }

    @Test
    fun `an OK held on the last card closes the story and does nothing on Home`() {
        story = Wrapped(year = 2026, window = WrappedWindow(open = true), eligible = true, episodes = 3)
        rows = listOf(wrapped, watching)
        show()
        // The story's clock never rests, so the test holds it.
        tv.compose.mainClock.autoAdvance = false

        fun pass() {
            tv.compose.mainClock.advanceTimeBy(1_000)
            idle()
        }
        tv.press(KEYCODE_DPAD_CENTER)
        pass()
        repeat(9) {
            tv.press(KEYCODE_DPAD_RIGHT)
            pass()
        }
        assertFocused("Your 2026")
        tv.hold(KEYCODE_DPAD_CENTER)
        assertFocused("Your 2026")
        tv.release(KEYCODE_DPAD_CENTER)
        pass()
        pass()
        assertFocused("Your 2026, wrapped")
        assertEquals("opened once", listOf("2026"), opened)
        tv.text("Hide Wrapped").assertDoesNotExist()
    }

    @Test
    fun `Wrapped that comes late is where Home starts, unless the viewer has begun`() {
        rows = listOf(watching, row("Movies", "A"))
        show()
        val first = top("Continue Watching")
        rows = listOf(wrapped) + rows
        idle()
        assertFocused("Your 2026, wrapped")
        assertEquals("still at the top", first, top("Sashimi Wrapped"))

        account = "bob"
        rows = listOf(watching, row("Movies", "A"))
        idle()
        assertFocused("Marrow Bay Radio")
        tv.press(KEYCODE_DPAD_RIGHT)
        rows = listOf(wrapped) + rows
        idle()
        assertFocused("Night Desk")
        assertEquals("and nothing moved", first, top("Continue Watching"))
    }

    @Test
    fun `holding OK on Wrapped only offers to hide it, and then Continue Watching has the focus`() {
        rows = listOf(wrapped, watching)
        show()
        tv.hold(KEYCODE_DPAD_CENTER)
        tv.release(KEYCODE_DPAD_CENTER)
        assertEquals("Hide Wrapped", focused())
        tv.screenshot("wrapped-menu")
        for (key in listOf(KEYCODE_DPAD_UP, KEYCODE_DPAD_DOWN)) {
            tv.press(key)
            assertEquals("Hide Wrapped", focused())
        }
        tv.press(KEYCODE_BACK)
        assertFocused("Your 2026, wrapped")
        assertEquals(emptyList<String>(), opened)
        tv.hold(KEYCODE_DPAD_CENTER)
        tv.release(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_CENTER)
        tv.text("Sashimi Wrapped").assertDoesNotExist()
        assertFocused("Marrow Bay Radio")
    }

    /** As the app fills Home, with Requests that has answered. */
    private fun homeRows(state: HomeUiState) =
        tvHomeRows(
            listOf(HomeRowConfig.continueWatching(), HomeRowConfig.requests(), HomeRowConfig.library("m", "Movies")),
            state,
            emptyMap(),
            emptyMap(),
            TvHomeRequests("Recent Requests", listOf(winter)),
        )

    @Test
    fun `requests don't hide that the server can't be reached`() {
        rows = homeRows(HomeUiState(error = UiText.Raw("down")))
        failure = ServerFailure.UNREACHABLE
        show()
        tv.text("Can't reach your server").assertExists()
        assertEquals("Try Again", focused())
    }

    @Test
    fun `a server that answers with an error is not said to be out of reach`() {
        failure = ServerFailure.ERROR
        show()
        tv.text("Can't reach your server").assertDoesNotExist()
        tv.text("Couldn't load your library").assertExists()
        assertEquals("Try Again", focused())
    }

    @Test
    fun `requests that are there first don't get the focus at launch`() {
        rows = homeRows(HomeUiState(isLoading = true))
        show()
        val loaded =
            HomeUiState(
                continueWatching = watching.cards.orEmpty().map { it.item },
                libraries = listOf(JellyfinLibrary(id = "m", name = "Movies")),
            )
        rows = homeRows(loaded)
        idle()
        assertFocused("Marrow Bay Radio")
        assertTrue(tv.focusIsOnScreen())
        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("Winter Atlas")
    }

    @Test
    fun `Back from a request that is gone goes to the one beside it, or to the next row`() {
        rows = listOf(watching, requests(winter, kettle, regatta), row("Movies", "A"))
        show()
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("Request page: coming soon", focused())
        rows = listOf(watching, requests(winter, regatta), row("Movies", "A"))
        tv.press(KEYCODE_BACK)
        assertFocused("The Paper Regatta")
        assertTrue(tv.focusIsOnScreen())

        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("Request page: coming soon", focused())
        rows = listOf(watching, row("Movies", "A"))
        tv.press(KEYCODE_BACK)
        assertFocused("A")
        assertTrue(tv.focusIsOnScreen())
    }

    @Test
    fun `a request opens its page, and Back returns to the same poster`() {
        rows = listOf(watching, requests(winter, kettle, regatta), row("Movies", "A"))
        show()
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_RIGHT)
        assertFocused("Kettle & Crow")
        for (word in listOf("Coming", "Approved Tue", "Augie")) assertFocused(word)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("Kettle & Crow"), opened)
        assertEquals("Request page: coming soon", focused())
        // It has arrived meanwhile, and something newer was requested.
        val arrived = homeRequest(2, "Kettle & Crow", SeerrRequestState.Ready, "Augie", arrived(SeerrDay.Today))
        rows = listOf(watching, requests(homeRequest(4, "Newer", SeerrRequestState.Pending), winter, arrived, regatta), row("Movies", "A"))
        tv.press(KEYCODE_BACK)
        assertFocused("Kettle & Crow")
        assertFocused("Ready")
    }

    @Test
    fun `when the requests go while one has focus, the next row has it`() {
        rows = listOf(watching, requests(winter), row("Movies", "A"))
        show()
        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("Winter Atlas")
        rows = listOf(watching, row("Movies", "A"))
        idle()
        assertFocused("A")
    }

    @Test
    fun `a channel among the titles says whose it is and how long it runs`() {
        val now = Instant.now()
        val on = Programme("x", now.minusSeconds(600), now.plusSeconds(1_490), name = "Low Tide", type = "Movie")
        val film = aFilm("x").copy(name = "Low Tide", productionYear = 2019)
        val channel = guideChannel("Late Films").channel
        val title = HeroTitle(aFilm("y"), "Movies")
        val withChannel =
            listOf(
                title,
            ).withChannels(listOf(ChannelCard(channel, on, item = film)), listOf(HomeRowConfig(HomeRowConfig.Kind.CHANNELS)))
        assertEquals(listOf("y", "channel:late films"), withChannel.map { it.id })
        assertEquals(
            "off the air, or without a picture",
            listOf(title),
            listOf(title).withChannels(
                listOf(ChannelCard(channel, item = film), ChannelCard(channel, on)),
                listOf(HomeRowConfig(HomeRowConfig.Kind.CHANNELS)),
            ),
        )
        assertEquals(
            "their row is hidden",
            listOf(title),
            listOf(title).withChannels(
                listOf(ChannelCard(channel, on, item = film)),
                listOf(HomeRowConfig(HomeRowConfig.Kind.CHANNELS, isEnabled = false)),
            ),
        )
        hero = withChannel.drop(1)
        rows = listOf(watching)
        show()
        for (words in listOf("LIVE", "LATE FILMS", "Low Tide", "25 min left")) tv.text(words).assertExists()
        tv.screenshot("home-hero-channel")
    }

    @Test
    fun screenshots() {
        val overview =
            "When the late show loses its signal for eleven minutes, June plays back the tape " +
                "and hears a caller who has not rung in yet."
        val title = episode("Marrow Bay Radio", "Dead Air After Midnight", 0.0).item
        hero =
            listOf(HeroTitle(title.copy(productionYear = 2025, communityRating = 8.1, criticRating = 94, overview = overview), "TV Shows"))
        rows =
            listOf(
                watching,
                row("Recently Added Movies", "The Glass Orchard", "Paper Comets", "Salt and Thunder", "Tin Moon Mile", "Cinder Season"),
                row("Recently Added TV Shows", "Kettle & Crow", "Half Acre", "Outer Post", "The Long Shoulder", "Night Desk"),
            )
        show()
        tv.screenshot("home-closed")
        tv.press(KEYCODE_DPAD_LEFT)
        tv.screenshot("home-open")
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.hold(KEYCODE_DPAD_CENTER)
        tv.release(KEYCODE_DPAD_CENTER)
        tv.screenshot("home-item-menu")
        tv.press(KEYCODE_BACK)
        rows = listOf(requests(winter, kettle, regatta)) + rows.drop(1)
        idle()
        tv.press(KEYCODE_DPAD_UP)
        tv.screenshot("home-requests-first")
        rows = listOf(watching) + rows
        idle()
        tv.screenshot("home-row-came-above-requests")
        tv.press(KEYCODE_DPAD_UP)
        tv.press(KEYCODE_DPAD_DOWN)
        tv.screenshot("home-requests")
        tv.press(KEYCODE_DPAD_UP)
        rows = listOf(watching) + rows.drop(2)
        idle()
        rows = listOf(requests(winter, kettle, regatta)) + rows
        idle()
        tv.screenshot("home-requests-came-above")
    }
}
