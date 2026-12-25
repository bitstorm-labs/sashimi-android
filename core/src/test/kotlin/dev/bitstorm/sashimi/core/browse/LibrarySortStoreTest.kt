package dev.bitstorm.sashimi.core.browse

import org.junit.Assert.assertEquals
import org.junit.Test

private class MapPersistence : LibrarySortPersistence {
    val map = mutableMapOf<String, String>()

    override fun load(key: String): String? = map[key]

    override fun save(
        key: String,
        value: String,
    ) {
        map[key] = value
    }
}

class LibrarySortStoreTest {
    private val persistence = MapPersistence()
    private val store = LibrarySortStore(persistence)

    private fun library(
        id: String,
        server: String = "one",
    ) = LibraryKey(server, id)

    @Test
    fun `nothing stored means Name ascending`() {
        assertEquals(LibrarySortChoice(LibrarySort.NAME, SortDirection.ASCENDING), store.load(library("lib")))
    }

    @Test
    fun `the choice is kept per library`() {
        store.save(library("movies"), LibrarySortChoice(LibrarySort.CRITICS_RATING, SortDirection.DESCENDING))
        store.save(library("shows"), LibrarySortChoice(LibrarySort.RANDOM, SortDirection.ASCENDING))

        assertEquals(LibrarySortChoice(LibrarySort.CRITICS_RATING, SortDirection.DESCENDING), store.load(library("movies")))
        assertEquals(LibrarySortChoice(LibrarySort.RANDOM, SortDirection.ASCENDING), store.load(library("shows")))
        assertEquals(LibrarySortChoice(LibrarySort.NAME, SortDirection.ASCENDING), store.load(library("other")))
    }

    @Test
    fun `it is stored by Jellyfin wire name so renaming an enum case keeps it`() {
        store.save(library("lib"), LibrarySortChoice(LibrarySort.COMMUNITY_RATING, SortDirection.DESCENDING))
        assertEquals("CommunityRating:Descending", persistence.map["one/lib"])
    }

    @Test
    fun `an unknown sort from another build falls back to Name and keeps a valid direction`() {
        persistence.map["one/lib"] = "SeriesDatePlayed:Descending"
        assertEquals(LibrarySortChoice(LibrarySort.NAME, SortDirection.DESCENDING), store.load(library("lib")))
    }

    @Test
    fun `garbage never crashes`() {
        listOf("", ":", "CriticRating", "CriticRating:Sideways", "::::", "Random:").forEach { raw ->
            persistence.map["one/lib"] = raw
            val loaded = store.load(library("lib"))
            val expectedSort =
                if (raw.startsWith("CriticRating")) {
                    LibrarySort.CRITICS_RATING
                } else if (raw.startsWith("Random")) {
                    LibrarySort.RANDOM
                } else {
                    LibrarySort.NAME
                }
            assertEquals(raw, LibrarySortChoice(expectedSort, SortDirection.ASCENDING), loaded)
        }
    }

    @Test
    fun `two servers whose libraries have the same id are kept apart`() {
        val choice = LibrarySortChoice(LibrarySort.RANDOM)
        store.save(library("movies", "one"), choice)
        assertEquals(LibrarySortChoice(), store.load(library("movies", "two")))
        store.save(library("movies", "two"), LibrarySortChoice())
        assertEquals(choice, store.load(library("movies", "one")))
    }
}
