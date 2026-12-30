package dev.bitstorm.sashimi.core.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.bitstorm.sashimi.core.browse.LibraryGrouping
import dev.bitstorm.sashimi.core.browse.LibraryKey
import dev.bitstorm.sashimi.core.browse.LibraryLook
import dev.bitstorm.sashimi.core.browse.LibraryPictureSize
import dev.bitstorm.sashimi.core.browse.LibrarySort
import dev.bitstorm.sashimi.core.browse.LibrarySortChoice
import dev.bitstorm.sashimi.core.browse.LibraryViewMode
import dev.bitstorm.sashimi.core.browse.SortDirection
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The files as 0.38.0-beta8 left them, and what becomes of them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LibraryChoicePrefsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val sorts = context.getSharedPreferences("sashimi_library_sort", Context.MODE_PRIVATE)
    private val looks = context.getSharedPreferences("sashimi_library_look", Context.MODE_PRIVATE)
    private var servers = listOf("one", "two")

    private val sorted = LibrarySortChoice(LibrarySort.CRITICS_RATING, SortDirection.DESCENDING)
    private val laidOut = LibraryLook(LibraryViewMode.LIST, LibraryPictureSize.LARGE, LibraryGrouping.GENRE)

    @Before
    fun setUp() {
        sorts
            .edit()
            .clear()
            .putString("movies", "CriticRating:Descending")
            .commit()
        looks
            .edit()
            .clear()
            .putString("movies", "list:large:genre")
            .commit()
    }

    private fun settings() = AppSettings(context, serverIds = { servers })

    private fun AppSettings.of(server: String) = LibraryKey(server, "movies").let { librarySorts.load(it) to libraryLooks.load(it) }

    @Test
    fun `what was chosen before counts for each server there was, and from then on apart`() {
        settings().run {
            assertEquals(sorted to laidOut, of("one"))
            assertEquals(sorted to laidOut, of("two"))
            librarySorts.save(LibraryKey("two", "movies"), LibrarySortChoice(LibrarySort.RANDOM))
            libraryLooks.save(LibraryKey("two", "movies"), LibraryLook())
        }
        servers = servers + "three"
        settings().run {
            assertEquals(sorted to laidOut, of("one"))
            assertEquals(LibrarySortChoice(LibrarySort.RANDOM) to LibraryLook(), of("two"))
            assertEquals("a server added later", LibrarySortChoice() to LibraryLook(), of("three"))
        }
    }

    @Test
    fun `it is kept until there is a server, also when a new choice comes first`() {
        servers = emptyList()
        val settings = settings()
        assertEquals(LibrarySortChoice() to LibraryLook(), settings.of("one"))
        servers = listOf("one")
        settings.librarySorts.save(LibraryKey("one", "shows"), LibrarySortChoice(LibrarySort.RANDOM))
        assertEquals(sorted to laidOut, settings.of("one"))
        assertEquals(setOf("one/shows", "one/movies"), sorts.all.keys)
    }
}
