package dev.bitstorm.sashimi.ui.home

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.browse.LibraryGrouping
import dev.bitstorm.sashimi.core.browse.LibrarySort
import dev.bitstorm.sashimi.core.home.HomeRowConfig
import dev.bitstorm.sashimi.core.util.AppVersion
import dev.bitstorm.sashimi.english
import dev.bitstorm.sashimi.ui.library.groupName
import dev.bitstorm.sashimi.ui.library.labelRes
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The English for what :core only names, as the app showed it before the words moved. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class CoreWordsTest {
    private val resources get() = ApplicationProvider.getApplicationContext<Context>().resources

    private fun words(id: Int) = resources.getString(id)

    @Test
    fun `labels name both ratings and say what Quality sorts by`() {
        assertEquals("Community Rating", words(LibrarySort.COMMUNITY_RATING.labelRes))
        assertEquals("Critics Rating", words(LibrarySort.CRITICS_RATING.labelRes))
        assertEquals("Quality (Bitrate)", words(LibrarySort.QUALITY.labelRes))
    }

    @Test
    fun `decades and titles that don't say are named as before`() {
        assertEquals("2020s", groupName("2020", LibraryGrouping.DECADE).english())
        assertEquals("No year", groupName("", LibraryGrouping.DECADE).english())
        assertEquals("No genre", groupName("", LibraryGrouping.GENRE).english())
        assertEquals("Not rated", groupName("", LibraryGrouping.PARENTAL_RATING).english())
        assertEquals("No studio", groupName("", LibraryGrouping.STUDIO).english())
    }

    @Test
    fun `rows are named, also one with stored words`() {
        assertEquals("Search", HomeRowConfig.search().displayName.english())
        assertEquals("Downloads", HomeRowConfig.downloads().displayName.english())
        assertEquals("Requests", HomeRowConfig.requests().displayName.english())
        assertEquals("Watchlist", HomeRowConfig.watchlist().displayName.english())
        assertEquals("Recently Added Movies", HomeRowConfig.library("m", "Movies").displayName.english())
        assertEquals("From Marge: Xmas", HomeRowConfig.list("a", "From Marge: Xmas").displayName.english())
        assertEquals("List", HomeRowConfig.list("a", "List").displayName.english())
        assertEquals("Always shown: Home, Settings", words(R.string.home_menu_always_shown))
    }

    @Test
    fun `Settings shows the beta`() {
        assertEquals("0.38.0 (beta 1)", AppVersion("0.38.0-beta1").label.english())
        assertEquals("0.38.0 (beta 12)", AppVersion("0.38.0-beta12").label.english())
        assertEquals("0.38.0", AppVersion("0.38.0").label.english())
    }
}
