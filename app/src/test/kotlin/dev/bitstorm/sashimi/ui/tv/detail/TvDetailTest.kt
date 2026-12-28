package dev.bitstorm.sashimi.ui.tv.detail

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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ApplicationProvider
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.model.MediaSourceInfo
import dev.bitstorm.sashimi.core.model.MediaStream
import dev.bitstorm.sashimi.core.model.PersonInfo
import dev.bitstorm.sashimi.core.model.UserItemDataDto
import dev.bitstorm.sashimi.core.network.ServerFailure
import dev.bitstorm.sashimi.ui.detail.DetailUiState
import dev.bitstorm.sashimi.ui.nav.DetailRoute
import dev.bitstorm.sashimi.ui.nav.HomeRoute
import dev.bitstorm.sashimi.ui.tv.TvComposeRule
import dev.bitstorm.sashimi.ui.tv.focus.TvButton
import dev.bitstorm.sashimi.ui.tv.focus.TvFirstFocus
import dev.bitstorm.sashimi.ui.tv.focus.TvMenuRow
import dev.bitstorm.sashimi.ui.tv.shell.TvComingSoon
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

private const val MINUTE = 600_000_000L

/** Title pages with a remote, over plain state. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w960dp-h540dp-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvDetailTest {
    @get:Rule
    val tv = TvComposeRule()

    private var state by mutableStateOf(DetailUiState())
    private val done = mutableListOf<String>()

    private val people =
        listOf("Ines Calder" to "June Marrow", "Tobias Wren" to "Eli Voss", "Maya Okoro" to "Sheriff Dane", "Per Lindqvist" to "The Caller")
            .mapIndexed { index, (name, role) -> PersonInfo("p$index", name, role, "Actor", "tag") } +
            PersonInfo("d", "Ada Fenwick", null, "Director", "tag")

    private val similar = listOf("Northbound Static", "Tin Moon Mile", "Salt and Thunder", "Paper Comets", "Cinder Season").map(::movie)

    private fun movie(name: String) = BaseItemDto(id = name, name = name, type = ItemType.MOVIE)

    private val overview =
        "The overnight host of a small coastal station starts taking calls from listeners who describe tomorrow’s news. " +
            "The town wants the show off the air. The callers want it louder."

    private val seasons =
        listOf("Season 1", "Season 2", "Season 3").mapIndexed { index, name ->
            BaseItemDto(id = "s${index + 1}", name = name, type = ItemType.SEASON, indexNumber = index + 1)
        } + BaseItemDto(id = "s0", name = "Specials", type = ItemType.SEASON, indexNumber = 0)

    private fun episodes(season: Int) =
        listOf(
            "The Night Shift",
            "Caller on Line Two",
            "Salt on the Wire",
            "Dead Air After Midnight",
            "The Keeper’s Frequency",
            "Static Weather",
        ).mapIndexed { index, name ->
            BaseItemDto(
                id = "s${season}e${index + 1}",
                name = if (season == 2) name else "$name $season",
                type = ItemType.EPISODE,
                seasonId = "s$season",
                parentIndexNumber = season,
                indexNumber = index + 1,
                runTimeTicks = 50 * MINUTE,
                userData = UserItemDataDto(played = index < 3, playbackPositionTicks = if (index == 3) 20 * MINUTE else 0),
            )
        }

    private val series =
        BaseItemDto(
            id = "show",
            name = "Marrow Bay Radio",
            type = ItemType.SERIES,
            productionYear = 2023,
            status = "Continuing",
            communityRating = 8.1,
            criticRating = 94,
            officialRating = "TV-14",
            genres = listOf("Mystery", "Drama", "Science Fiction"),
            overview = overview,
            people = people,
        )

    private val seriesState =
        DetailUiState(
            item = series,
            isLoading = false,
            seasons = seasons,
            selectedSeasonId = "s2",
            episodes = episodes(2),
            episodesSeasonId = "s2",
            nextEpisode = episodes(2)[3],
            similar = similar,
        )

    private val movieState =
        DetailUiState(
            item =
                movie("The Glass Orchard").copy(
                    productionYear = 2025,
                    runTimeTicks = 124 * MINUTE,
                    communityRating = 7.8,
                    criticRating = 91,
                    officialRating = "PG-13",
                    genres = listOf("Drama", "Mystery", "Fantasy"),
                    overview = overview,
                    people = people,
                    localTrailerCount = 1,
                    canDelete = true,
                ),
            isLoading = false,
            similar = similar,
            mediaInfo =
                MediaSourceInfo(
                    id = "m",
                    path = "/films/orchard.mkv",
                    mediaStreams =
                        listOf(
                            MediaStream(type = "Video", codec = "hevc", width = 3840, height = 2160),
                            MediaStream(type = "Audio", codec = "truehd", channels = 8, language = "eng"),
                            MediaStream(type = "Audio", codec = "aac", channels = 2, language = "spa"),
                            MediaStream(type = "Audio", codec = "aac", channels = 2, language = "fra"),
                        ),
                ),
        )

    private val seasonState =
        DetailUiState(
            item =
                BaseItemDto(
                    id = "s2",
                    name = "Season 2",
                    type = ItemType.SEASON,
                    seriesId = "show",
                    seriesName = "Marrow Bay Radio",
                    productionYear = 2025,
                    indexNumber = 2,
                ),
            isLoading = false,
            selectedSeasonId = "s2",
            episodes = episodes(2),
            episodesSeasonId = "s2",
            seriesStatus = "Continuing",
            seriesOfficialRating = "TV-14",
        )

    private fun actions(onOpen: (String) -> Unit = { done += "open $it" }) =
        TvDetailActions(
            onPlay = { done += if (it) "play from start" else "play" },
            onPlayItem = { done += "play ${it.name}" },
            onToggleWatched = {
                done += "watched"
                state = state.copy(isWatched = true, hasProgress = false)
            },
            onSetSeasonPlayed = { id, played -> done += "season $id $played" },
            onSelectSeason = {
                done += "select $it"
                state = state.copy(selectedSeasonId = it, isLoadingEpisodes = true)
            },
            onOpen = onOpen,
            onOpenPerson = { done += "person ${it.name}" },
            onRetry = {
                done += "retry"
                state = state.copy(contentError = null, isLoadingEpisodes = true)
            },
            onBack = { done += "back" },
            onDelete = { done += "delete" },
            moreRows = { title, prompts ->
                if (hasRealMore) {
                    tvMoreRows(
                        ApplicationProvider.getApplicationContext<android.content.Context>().resources,
                        title,
                        isAdmin = true,
                        onRequestMissing = {},
                    ) {}
                } else {
                    listOfNotNull(requestMissing) +
                        listOf(TvMenuRow("File Info", onClick = prompts.onFileInfo), TvMenuRow("Delete", onClick = prompts.onDelete))
                }
            },
            cardRows = { listOf(TvMenuRow("Play") { done += "menu play ${it.name}" }).takeIf { hasCardMenu }.orEmpty() },
            addToList = addToList,
        )

    private var hasCardMenu = true

    /** More as the app fills it, for its picture. */
    private var hasRealMore = false

    /** Null until it is known that seasons are missing. */
    private var requestMissing by mutableStateOf<TvMenuRow?>(null)

    /** Null for a title on another server than the lists are on. */
    private var addToList: (@Composable (BaseItemDto, () -> Unit) -> Unit)? = null

    private fun show(state: DetailUiState) {
        this.state = state
        tv.show { TvDetail(this.state, isYouTube = false, TvDetailSettings(), actions()) }
    }

    private fun assertFocused(name: String) = assertTrue("$name should have focus, not ${tv.focusedWords()}", name in tv.focusedWords())

    private fun idle() = tv.compose.waitForIdle()

    /** Everything Right reaches from the row's first card. */
    private fun walkRight(): List<String> {
        val seen = mutableListOf(tv.focusedText())
        while (true) {
            tv.press(KEYCODE_DPAD_RIGHT)
            if (tv.focusedText() == seen.last()) return seen
            seen += tv.focusedText()
        }
    }

    @Test
    fun `focus starts on Resume, Down reaches every row where it should, and Up returns`() {
        show(seriesState)
        assertFocused("Resume S2:E4")
        val rows = listOf("Season 2", "Dead Air After Midnight", "Ines Calder", "Northbound Static")
        for (row in rows) {
            tv.press(KEYCODE_DPAD_DOWN)
            assertFocused(row)
        }
        for (row in rows.dropLast(1).reversed() + "Resume S2:E4") {
            tv.press(KEYCODE_DPAD_UP)
            assertFocused(row)
        }
    }

    @Test
    fun `a title on a server that is signed out says so, and asks no other server`() {
        var closed = 0
        tv.show {
            TvDetailScreen(DetailRoute("m1", serverId = "gone"), { closed++ }, {}, {}, {}, {}, clientForServer = { null })
        }
        assertEquals(
            listOf("The saved session for this title's server is unavailable. Reconnect it in Settings, then try again."),
            tv.announced(),
        )
        assertEquals("Close", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(1, closed)
    }

    @Test
    fun `each kind of title has its own buttons, and none has Download`() {
        show(movieState)
        assertEquals(listOf("Play", "Trailer", "Watched", "More"), walkRight())
        state = seriesState
        idle()
        tv.press(KEYCODE_DPAD_LEFT, times = 6)
        assertEquals(listOf("Resume S2:E4", "Start Over", "Shuffle", "Watched", "More"), walkRight())
        state = seasonState
        idle()
        tv.press(KEYCODE_DPAD_LEFT, times = 6)
        assertEquals(listOf("Resume S2:E4", "Mark Season Watched", "Series"), walkRight())
    }

    @Test
    fun `Add to List comes before More, and closes on the button that opened it`() {
        addToList = { item, close ->
            val button = remember { FocusRequester() }
            TvFirstFocus(button)
            TvButton("Add ${item.name}", close, Modifier.focusRequester(button))
        }
        show(movieState)
        assertEquals(listOf("Play", "Trailer", "Watched", "Add to List", "More"), walkRight())
        tv.press(KEYCODE_DPAD_LEFT)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("Add ${movieState.item?.name}", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("Add to List", tv.focusedText())
    }

    @Test
    fun `OK on another season shows it and keeps focus there, and OK again opens its page`() {
        show(seriesState)
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("select s3"), done)
        assertFocused("Season 3")
        state = state.copy(episodes = episodes(3), episodesSeasonId = "s3", isLoadingEpisodes = false)
        idle()
        assertFocused("Season 3")

        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("open s3", done.last())
        // Nothing in this season is next, so its row starts at the beginning, not where the last one was.
        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("The Night Shift 3")
    }

    @Test
    fun `marking watched keeps focus, though Start Over goes away beside it`() {
        show(movieState.copy(hasProgress = true))
        assertFocused("Resume")
        tv.press(KEYCODE_DPAD_RIGHT, times = 3)
        assertFocused("Watched")
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("watched"), done)
        assertFocused("Watched")
    }

    @Test
    fun `a title that can't be reached offers Try Again, which keeps the focus while it tries, and then opens as usual`() {
        show(DetailUiState(isLoading = false, failure = ServerFailure.UNREACHABLE))
        tv.text("Can't reach your server").assertExists()
        assertFocused("Try Again")
        tv.screenshot("offline-title")
        tv.press(KEYCODE_DPAD_CENTER)
        state = state.copy(isLoading = true)
        idle()
        assertFocused("Trying…")
        tv.screenshot("offline-title-trying")
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("one try at a time", listOf("retry"), done)

        state = state.copy(isLoading = false)
        idle()
        assertFocused("Try Again")
        tv.press(KEYCODE_DPAD_RIGHT)
        assertFocused("Back")
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("back", done.last())

        state = movieState
        idle()
        assertFocused("Play")
    }

    @Test
    fun `a title that is gone, or that the server has trouble with, doesn't blame the connection`() {
        show(DetailUiState(isLoading = false, failure = ServerFailure.ERROR))
        tv.text("Couldn't load this title").assertExists()
        assertFocused("Try Again")
        tv.screenshot("title-error")

        state = DetailUiState(isLoading = false, failure = ServerFailure.GONE)
        idle()
        tv.text("Can't find this title").assertExists()
        tv.text("Can't reach your server").assertDoesNotExist()
        assertFocused("Try Again")
        tv.screenshot("title-gone")
        tv.press(KEYCODE_DPAD_RIGHT)
        assertFocused("Back")

        state = DetailUiState(isLoading = false, failure = ServerFailure.NOT_ALLOWED)
        idle()
        tv.text("Your account isn't allowed to see it.").assertExists()
        tv.press(KEYCODE_DPAD_LEFT)
        tv.screenshot("title-not-allowed")
    }

    @Test
    fun `TalkBack reads out what is wrong, and that it is trying`() {
        show(DetailUiState(isLoading = false, failure = ServerFailure.UNREACHABLE))
        val why = listOf("Can't reach your server. Check that it's running and that this TV is on the right network.")
        assertEquals(why + "Try Again", tv.announced())
        state = state.copy(isLoading = true)
        idle()
        assertEquals(why + "Trying…", tv.announced())
    }

    @Test
    fun `a season's episodes that fail to load offer Try Again, and focus is never lost`() {
        show(seriesState.copy(episodes = emptyList(), contentError = UiText.Raw("Couldn't load the episodes.")))
        tv.press(KEYCODE_DPAD_DOWN, times = 2)
        assertFocused("Try Again")
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("retry"), done)
        assertTrue("something has focus while it loads", tv.hasFocus())
        state = state.copy(episodes = episodes(2), isLoadingEpisodes = false)
        idle()
        assertTrue(tv.hasFocus())
    }

    @Test
    fun `returning from the player refreshes the episodes without moving focus`() {
        show(seriesState)
        tv.press(KEYCODE_DPAD_DOWN, times = 2)
        tv.press(KEYCODE_DPAD_RIGHT)
        assertFocused("The Keeper’s Frequency")
        state = state.copy(isLoadingEpisodes = true)
        idle()
        assertFocused("The Keeper’s Frequency")
        state = state.copy(isLoadingEpisodes = false, nextEpisode = episodes(2)[4])
        idle()
        assertFocused("The Keeper’s Frequency")
    }

    @Test
    fun `a season with specials in it refreshes in place too`() {
        val special = episodes(0).first().copy(id = "special", name = "Pledge Drive")
        show(seriesState.copy(episodes = listOf(special) + episodes(2)))
        tv.press(KEYCODE_DPAD_DOWN, times = 2)
        assertFocused("Dead Air After Midnight")
        state = state.copy(isLoadingEpisodes = true)
        idle()
        assertFocused("Dead Air After Midnight")
        // Another season's episodes still don't stand in for the one that is loading.
        state = state.copy(selectedSeasonId = "s3")
        idle()
        tv.compose.onAllNodesWithText("Pledge Drive").assertCountEquals(0)
    }

    @Test
    fun `a season and an episode that are known late are still reached, however far along`() {
        val many = (1..20).map { BaseItemDto(id = "s$it", name = "Season $it", type = ItemType.SEASON, indexNumber = it) }
        val long =
            (1..20).map {
                BaseItemDto(
                    id = "e$it",
                    name = "Part $it",
                    type = ItemType.EPISODE,
                    seasonId = "s15",
                    parentIndexNumber = 15,
                    indexNumber = it,
                )
            }
        show(seriesState.copy(seasons = many, selectedSeasonId = null, episodes = long, episodesSeasonId = "s15", nextEpisode = null))
        state = state.copy(selectedSeasonId = "s15")
        idle()
        state = state.copy(nextEpisode = long[14])
        idle()
        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("Season 15")
        assertTrue(tv.focusIsOnScreen())
        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("Part 15")
        assertTrue(tv.focusIsOnScreen())
    }

    @Test
    fun `Play on a season asks for its episode while there are none on the page`() {
        show(seasonState.copy(episodes = emptyList(), isLoadingEpisodes = true))
        assertFocused("Play")
        tv.press(KEYCODE_DPAD_CENTER)
        state = seasonState.copy(episodes = emptyList(), contentError = UiText.Raw("Couldn't load the episodes."))
        idle()
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("play", "play"), done)
    }

    @Test
    fun `holding OK where there is no menu opens nothing`() {
        hasCardMenu = false
        show(seriesState)
        tv.press(KEYCODE_DPAD_DOWN, times = 2)
        tv.hold(KEYCODE_DPAD_CENTER)
        tv.release(KEYCODE_DPAD_CENTER)
        assertFocused("Dead Air After Midnight")
        tv.compose.onAllNodesWithText("Dead Air After Midnight", useUnmergedTree = true).assertCountEquals(1)
        tv.press(KEYCODE_DPAD_DOWN, times = 2)
        tv.hold(KEYCODE_DPAD_CENTER)
        tv.release(KEYCODE_DPAD_CENTER)
        assertFocused("Northbound Static")
    }

    @Test
    fun `Back from something opened here returns to it`() {
        state = seriesState
        tv.show {
            val nav = rememberNavController()
            NavHost(nav, HomeRoute) {
                composable<HomeRoute> {
                    TvDetail(state, isYouTube = false, TvDetailSettings(), actions(onOpen = { nav.navigate(DetailRoute(it)) }))
                }
                composable<DetailRoute> { TvComingSoon("Next page") }
            }
        }
        tv.press(KEYCODE_DPAD_DOWN, times = 4)
        tv.press(KEYCODE_DPAD_RIGHT, times = 2)
        assertFocused("Salt and Thunder")
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("Next page: coming soon", tv.focusedText())
        tv.press(KEYCODE_BACK)
        assertFocused("Salt and Thunder")
    }

    @Test
    fun `Delete asks first, with Cancel in focus`() {
        show(movieState)
        tv.press(KEYCODE_DPAD_RIGHT, times = 3)
        tv.press(KEYCODE_DPAD_CENTER)
        assertFocused("File Info")
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_CENTER)
        assertFocused("Cancel")
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(emptyList<String>(), done)
        assertFocused("More")

        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("delete"), done)
    }

    @Test
    fun `missing seasons that are found while More is open wait for the next time`() {
        show(seriesState)
        tv.press(KEYCODE_DPAD_RIGHT, times = 4)
        assertFocused("More")
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("File Info", tv.focusedText())
        requestMissing = TvMenuRow("Request Missing Seasons") { done += "request" }
        idle()
        assertEquals("File Info", tv.focusedText())
        tv.compose.onAllNodesWithText("Request Missing Seasons").assertCountEquals(0)

        tv.press(KEYCODE_BACK)
        assertFocused("More")
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("Request Missing Seasons", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("request", done.last())
        assertFocused("More")
    }

    @Test
    fun `Request Missing Seasons comes first, in a group of its own`() {
        val chosen = mutableListOf<String>()

        fun rows(onRequest: (() -> Unit)?) =
            tvMoreRows(ApplicationProvider.getApplicationContext<android.content.Context>().resources, series, isAdmin = true, onRequest) {
                chosen +=
                    it.name
            }
        val without = rows(null)
        val with = rows { chosen += "request" }
        assertEquals(listOf("Request Missing Seasons") + without.map { it.label }, with.map { it.label })
        assertEquals(listOf(false, true), with.take(2).map { it.startsGroup })
        assertFalse(without.first().startsGroup)
        with.first().onClick()
        with[1].onClick()
        assertEquals(listOf("request", "FAVORITE"), chosen)
    }

    @Test
    fun `marking a whole season asks first`() {
        show(seasonState)
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_CENTER)
        assertFocused("Cancel")
        tv.press(KEYCODE_BACK)
        assertFocused("Mark Season Watched")
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("season s2 true"), done)
    }

    @Test
    fun `an episode plays with Play, opens with OK, and has a menu when held`() {
        show(seriesState)
        tv.press(KEYCODE_DPAD_DOWN, times = 2)
        tv.press(KEYCODE_MEDIA_PLAY_PAUSE)
        tv.press(KEYCODE_DPAD_CENTER)
        tv.hold(KEYCODE_DPAD_CENTER)
        tv.release(KEYCODE_DPAD_CENTER)
        assertFocused("Play")
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("play Dead Air After Midnight", "open s2e4", "menu play Dead Air After Midnight"), done)
        assertFocused("Dead Air After Midnight")
    }

    @Test
    fun screenshots() {
        show(movieState)
        tv.screenshot("movie")
        state = seriesState
        idle()
        tv.screenshot("series")
        tv.press(KEYCODE_DPAD_DOWN, times = 2)
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.screenshot("series-episodes")
        tv.press(KEYCODE_DPAD_UP, times = 2)
        hasRealMore = true
        tv.press(KEYCODE_DPAD_RIGHT, times = 4)
        tv.press(KEYCODE_DPAD_CENTER)
        tv.screenshot("series-more")
        tv.press(KEYCODE_BACK)
        state = seasonState
        idle()
        tv.screenshot("season")
        state =
            seriesState.copy(
                item =
                    episodes(
                        2,
                    )[3].copy(seriesName = "Marrow Bay Radio", overview = overview, people = people, premiereDate = "2025-10-14T00:00:00Z"),
                hasProgress = true,
                similar = emptyList(),
                seriesStatus = "Continuing",
                mediaInfo = movieState.mediaInfo,
            )
        idle()
        tv.screenshot("episode")
    }

    @Test
    fun `TalkBack reads out the title and what it is about, though the focus is on Play`() {
        show(seriesState)
        assertEquals(listOf("Marrow Bay Radio. $overview"), tv.announced())
    }
}
