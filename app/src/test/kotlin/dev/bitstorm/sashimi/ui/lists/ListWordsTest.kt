package dev.bitstorm.sashimi.ui.lists

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.bitstorm.sashimi.core.lists.SpotlightFact
import dev.bitstorm.sashimi.core.lists.WatchlistTag
import dev.bitstorm.sashimi.english
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class ListWordsTest {
    private fun words(vararg facts: SpotlightFact) = facts.map { it.words().english() }

    @Test
    fun `the facts under a title read as before`() {
        assertEquals(
            listOf("1983", "3h 13m", "45 min", "4 seasons", "1 season", "★ 7.8", "Show", "Movie"),
            words(
                SpotlightFact.Text("1983"),
                SpotlightFact.Runtime(193),
                SpotlightFact.Runtime(45),
                SpotlightFact.Seasons(4),
                SpotlightFact.Seasons(1),
                SpotlightFact.Score(7.8),
                SpotlightFact.Show,
                SpotlightFact.Movie,
            ),
        )
    }

    @Test
    fun `list row titles read as core writes them, and another name is left alone`() {
        assertEquals("Your list: Date Night", listRowTitle("Your list: Date Night").english())
        assertEquals("From Marge: Films: 1980s", listRowTitle("From Marge: Films: 1980s").english())
        assertEquals("From Here to Eternity", listRowTitle("From Here to Eternity").english())
        assertEquals("Christmas", listRowTitle("Christmas").english())
    }

    @Test
    fun `Watchlist tags`() {
        val resources = ApplicationProvider.getApplicationContext<Context>().resources
        assertEquals(listOf("Not on server", "Requested"), WatchlistTag.entries.map { resources.getString(it.labelRes) })
    }
}
