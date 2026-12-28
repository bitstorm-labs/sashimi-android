package dev.bitstorm.sashimi.ui.tv.home

import android.app.Application
import dev.bitstorm.sashimi.core.channels.ChannelCard
import dev.bitstorm.sashimi.core.channels.VirtualChannel
import dev.bitstorm.sashimi.core.home.HomeRowConfig
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.EpisodeLetters
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.model.JellyfinLibrary
import dev.bitstorm.sashimi.core.seerr.SeerrDay
import dev.bitstorm.sashimi.core.seerr.SeerrMediaKind
import dev.bitstorm.sashimi.core.seerr.SeerrRequest
import dev.bitstorm.sashimi.core.seerr.SeerrRequestEvent
import dev.bitstorm.sashimi.core.seerr.SeerrRequestRow
import dev.bitstorm.sashimi.core.seerr.SeerrRequestState
import dev.bitstorm.sashimi.core.seerr.SeerrRequestSubtitle
import dev.bitstorm.sashimi.english
import dev.bitstorm.sashimi.ui.home.HomeUiState
import dev.bitstorm.sashimi.ui.home.RecentlyAddedData
import dev.bitstorm.sashimi.ui.requests.words
import dev.bitstorm.sashimi.ui.util.UiText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class TvHomeRowTest {
    private val movies = HomeRowConfig.library("m", "Movies")
    private val videos = HomeRowConfig.library("y", "YouTube - Videos")

    private fun rows(
        configs: List<HomeRowConfig>,
        added: Map<String, RecentlyAddedData> = emptyMap(),
        watching: List<BaseItemDto> = emptyList(),
    ) = tvHomeRows(configs, HomeUiState(continueWatching = watching), added, emptyMap())

    private val item = BaseItemDto(id = "1", name = "One", type = ItemType.MOVIE)

    @Test
    fun `rows keep the viewer's order, and a hidden one is left out`() {
        val added = mapOf("m" to RecentlyAddedData(listOf(item)), "y" to RecentlyAddedData(listOf(item)))
        val shown = rows(listOf(videos, HomeRowConfig.continueWatching(), movies), added, watching = listOf(item))
        assertEquals(listOf("Recently Added YouTube", "Continue Watching", "Recently Added Movies"), shown.map { it.title.english() })
        val hidden = rows(listOf(videos.copy(isEnabled = false), movies), added)
        assertEquals(listOf("Recently Added Movies"), hidden.map { it.title.english() })
    }

    @Test
    fun `a loading row holds its place, an empty one goes`() {
        assertNull(rows(listOf(movies)).single().cards)
        assertTrue(rows(listOf(movies, HomeRowConfig.continueWatching()), mapOf("m" to RecentlyAddedData())).isEmpty())
    }

    @Test
    fun `the channels have a row where the viewer put it, while the server has any`() {
        val configs = listOf(HomeRowConfig.continueWatching(), HomeRowConfig.channels(), movies)
        val added = mapOf("m" to RecentlyAddedData(listOf(item)))
        val loaded = HomeUiState(continueWatching = listOf(item), libraries = listOf(JellyfinLibrary(id = "m", name = "Movies")))
        val one = listOf(ChannelCard(VirtualChannel("one", "Late Films")))

        fun titles(
            rows: List<HomeRowConfig>,
            channels: List<ChannelCard>,
        ) = tvHomeRows(rows, loaded, added, emptyMap(), channels = channels).map { it.title.english() }
        assertEquals(listOf("Continue Watching", "SashimiTV", "Recently Added Movies"), titles(configs, one))
        assertEquals(listOf("Continue Watching", "Recently Added Movies"), titles(configs, emptyList()))
        assertEquals(
            listOf("Continue Watching", "Recently Added Movies"),
            titles(
                configs.map {
                    if (it.id ==
                        "channels"
                    ) {
                        it.copy(isEnabled = false)
                    } else {
                        it
                    }
                },
                one,
            ),
        )
    }

    @Test
    fun `requests have a row where the viewer put it, while there are any`() {
        val configs = listOf(movies, HomeRowConfig.requests(), HomeRowConfig.continueWatching())
        val added = mapOf("m" to RecentlyAddedData(listOf(item)))

        val loaded = HomeUiState(continueWatching = listOf(item), libraries = listOf(JellyfinLibrary(id = "m", name = "Movies")))

        fun titles(
            requests: TvHomeRequests?,
            state: HomeUiState = loaded,
        ) = tvHomeRows(configs, state, added, emptyMap(), requests).map { it.title.english() }
        val without = listOf("Recently Added Movies", "Continue Watching")
        assertEquals(without, titles(null))
        assertEquals(without, titles(TvHomeRequests("Your Requests", emptyList())))
        val some = TvHomeRequests("Your Requests", listOf(homeRequest(1, "Dune", SeerrRequestState.Pending)))
        assertEquals(listOf("Recently Added Movies", "Your Requests", "Continue Watching"), titles(some))
        assertEquals("not before the server has answered", without, titles(some, loaded.copy(libraries = emptyList())))
    }

    @Test
    fun `Wrapped is above every other row, once the server has answered`() {
        val loaded = HomeUiState(continueWatching = listOf(item), libraries = listOf(JellyfinLibrary(id = "m", name = "Movies")))

        fun titles(
            years: List<Int>,
            state: HomeUiState = loaded,
        ) = tvHomeRows(
            listOf(HomeRowConfig.continueWatching()),
            state,
            emptyMap(),
            emptyMap(),
            wrappedYears = years,
        ).map { it.title.english() }
        assertEquals(listOf("Sashimi Wrapped", "Continue Watching"), titles(listOf(2026, 2025)))
        assertEquals(listOf("Continue Watching"), titles(emptyList()))
        assertEquals(listOf("Continue Watching"), titles(listOf(2026), loaded.copy(libraries = emptyList())))
    }

    @Test
    fun `a request says when, and leaves how far it is to the bar`() {
        val request = homeRequest(1, "Dune", SeerrRequestState.Coming(0.62), subtitle = approvedTuesday(62))
        assertEquals("Approved Tue", request.day.english())
        assertEquals(
            "Approved Tue · 62% downloaded",
            request.row.subtitle
                .words()
                .english(),
        )
    }

    @Test
    fun `Continue Watching says when it failed, unless it still has cards to show`() {
        val configs = listOf(HomeRowConfig.continueWatching(), movies)
        val failed = HomeUiState(error = UiText.Raw("Couldn't load it."), libraries = listOf(JellyfinLibrary(id = "m", name = "Movies")))
        val shown = tvHomeRows(configs, failed, emptyMap(), emptyMap()).first()
        assertEquals("Couldn't load it.", shown.notice?.english())

        val kept = tvHomeRows(configs, failed.copy(continueWatching = listOf(item)), emptyMap(), emptyMap()).first()
        assertNull(kept.notice)
        // The whole page says that the server can't be reached; one row needn't.
        val unreachable = tvHomeRows(configs, HomeUiState(error = UiText.Raw("down")), emptyMap(), emptyMap())
        assertEquals(listOf("Recently Added Movies"), unreachable.map { it.title.english() })
    }

    @Test
    fun `a series shows how many episodes are new, and a channel is round`() {
        val series = BaseItemDto(id = "s", name = "Show", type = ItemType.SERIES)
        val shown = rows(listOf(videos), mapOf("y" to RecentlyAddedData(listOf(series), mapOf("s" to 3))))
        val card =
            shown
                .single()
                .cards
                .orEmpty()
                .single()
        assertEquals(3, card.newCount)
        assertTrue(card.isCircular)
    }

    @Test
    fun `the hero names an episode, and a video by its title alone`() {
        val episode = BaseItemDto(id = "e", name = "Dead Air", type = ItemType.EPISODE, parentIndexNumber = 2, indexNumber = 4)
        assertEquals("S2 E4 • Dead Air", heroEpisodeLine(episode, isYouTube = false, EpisodeLetters.ENGLISH))
        assertEquals("Dead Air", heroEpisodeLine(episode, isYouTube = true, EpisodeLetters.ENGLISH))
        assertNull(heroEpisodeLine(item, isYouTube = false, EpisodeLetters.ENGLISH))
    }
}

/** "Approved Tue · 62% downloaded": the 3rd of November 2026 was a Tuesday. */
internal fun approvedTuesday(percent: Int) =
    SeerrRequestSubtitle.Dated(SeerrRequestEvent.APPROVED, SeerrDay.Weekday(LocalDate.of(2026, 11, 3)), percent)

internal fun homeRequest(
    id: Int,
    title: String,
    state: SeerrRequestState,
    requester: String? = null,
    subtitle: SeerrRequestSubtitle = SeerrRequestSubtitle.Dated(SeerrRequestEvent.REQUESTED, SeerrDay.Today),
) = TvHomeRequest(SeerrRequestRow(id, SeerrRequest(id = id, status = 1), SeerrMediaKind.MOVIE, id, title, null, state, subtitle), requester)
