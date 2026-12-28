package dev.bitstorm.sashimi.ui.detail

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.bitstorm.sashimi.core.detail.SeasonPage
import dev.bitstorm.sashimi.core.home.SeasonWatchedAction
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.model.SeriesStatusBadge
import dev.bitstorm.sashimi.core.model.UserItemDataDto
import dev.bitstorm.sashimi.english
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DetailWordsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private val season = BaseItemDto(id = "s2", name = "Season 2", type = ItemType.SEASON, indexNumber = 2, seriesId = "show")

    private fun ep(
        n: Int,
        played: Boolean = false,
        position: Long = 0,
    ) = BaseItemDto(
        id = "e$n",
        name = "Episode $n",
        type = ItemType.EPISODE,
        parentIndexNumber = 2,
        indexNumber = n,
        userData = UserItemDataDto(played = played, playbackPositionTicks = position),
    )

    @Test
    fun `the season page's Play button`() {
        assertEquals("Play S2·E1", SeasonPage.playTarget(listOf(ep(1)))!!.words.english())
        assertEquals("Resume S2·E2", SeasonPage.playTarget(listOf(ep(1, played = true), ep(2, position = 1_000)))!!.words.english())
    }

    @Test
    fun `the season's line counts episodes and watched`() {
        val eps = (1..5).map { ep(it, played = true) } + (6..8).map { ep(it) }
        assertEquals("Season 2 · 8 episodes · 5 of 8 watched", seasonSummary(season, eps).english())
        assertEquals("Season 2 · 1 episode · 0 of 1 watched", seasonSummary(season, listOf(ep(1))).english())
    }

    @Test
    fun `Go to Season names the season`() {
        assertEquals("Go to Season 2", goToSeasonWords(ep(1)).english())
        assertEquals("Go to Specials", goToSeasonWords(ep(1).copy(parentIndexNumber = 0)).english())
    }

    @Test
    fun `marking a season, and a show's status`() {
        assertEquals(
            listOf("Mark Season Watched", "Mark Season Unwatched"),
            SeasonWatchedAction.entries.map { context.getString(it.labelRes) },
        )
        assertEquals("Every episode in Season 2 will be marked watched.", SeasonWatchedAction.MARK_WATCHED.explanation(season).english())
        assertEquals(
            listOf("Continuing", "Ended", "Upcoming"),
            SeriesStatusBadge.Kind.entries.map { context.getString(it.labelRes) },
        )
    }
}
