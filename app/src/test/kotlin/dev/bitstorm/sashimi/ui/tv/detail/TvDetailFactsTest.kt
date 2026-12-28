package dev.bitstorm.sashimi.ui.tv.detail

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.EpisodeLetters
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.english
import dev.bitstorm.sashimi.ui.detail.DetailUiState
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class TvDetailFactsTest {
    private val series = BaseItemDto(id = "s", name = "Show", type = ItemType.SERIES, productionYear = 2023, childCount = 5)
    private val episode =
        BaseItemDto(
            id = "e",
            name = "Dead Air",
            type = ItemType.EPISODE,
            parentIndexNumber = 2,
            indexNumber = 4,
            runTimeTicks = 52 * 600_000_000L,
            premiereDate = "2025-10-14T12:00:00Z",
        )

    private fun season(number: Int) = BaseItemDto(id = "$number", name = "Season $number", type = ItemType.SEASON, indexNumber = number)

    @Test
    fun `a series counts its seasons without the specials`() {
        val loaded = DetailUiState(seasons = listOf(season(1), season(2), season(0)))
        assertEquals(listOf("2023", "2 Seasons"), tvFacts(loaded, series).map { it.english() })
        assertEquals(listOf("2023", "1 Season"), tvFacts(DetailUiState(seasons = listOf(season(1))), series).map { it.english() })
        assertEquals(
            "the server's count until they load",
            listOf("2023", "5 Seasons"),
            tvFacts(DetailUiState(), series).map { it.english() },
        )
    }

    @Test
    fun `an episode leads with its number, and a video doesn't`() {
        assertEquals("S2:E4 · Dead Air", tvTitle(episode, isYouTube = false, EpisodeLetters.ENGLISH))
        assertEquals("Dead Air", tvTitle(episode, isYouTube = true, EpisodeLetters.ENGLISH))
        assertEquals("S2:E4 • 52 min", tvEpisodeCaption(episode, isYouTube = false, resources))
        assertEquals("Oct 14, 2025 • 52 min", tvEpisodeCaption(episode, isYouTube = true, resources))
    }

    private val resources get() = ApplicationProvider.getApplicationContext<Context>().resources
}
