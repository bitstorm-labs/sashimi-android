package dev.bitstorm.sashimi.core.browse

import org.junit.Assert.assertEquals
import org.junit.Test

private class MapPersistence : LibrarySortPersistence {
    val map = mutableMapOf<String, String>()

    override fun load(libraryId: String): String? = map[libraryId]

    override fun save(
        libraryId: String,
        value: String,
    ) {
        map[libraryId] = value
    }
}

class LibrarySortStoreTest {
    private val persistence = MapPersistence()
    private val store = LibrarySortStore(persistence)

    @Test
    fun `nothing stored means Name ascending`() {
        assertEquals(LibrarySortChoice(LibrarySort.NAME, SortDirection.ASCENDING), store.load("lib"))
    }

    @Test
    fun `the choice is kept per library`() {
        store.save("movies", LibrarySortChoice(LibrarySort.CRITICS_RATING, SortDirection.DESCENDING))
        store.save("shows", LibrarySortChoice(LibrarySort.RANDOM, SortDirection.ASCENDING))

        assertEquals(LibrarySortChoice(LibrarySort.CRITICS_RATING, SortDirection.DESCENDING), store.load("movies"))
        assertEquals(LibrarySortChoice(LibrarySort.RANDOM, SortDirection.ASCENDING), store.load("shows"))
        assertEquals(LibrarySortChoice(LibrarySort.NAME, SortDirection.ASCENDING), store.load("other"))
    }

    @Test
    fun `it is stored by Jellyfin wire name so renaming an enum case keeps it`() {
        store.save("lib", LibrarySortChoice(LibrarySort.COMMUNITY_RATING, SortDirection.DESCENDING))
        assertEquals("CommunityRating:Descending", persistence.map["lib"])
    }

    @Test
    fun `an unknown sort from another build falls back to Name and keeps a valid direction`() {
        persistence.map["lib"] = "SeriesDatePlayed:Descending"
        assertEquals(LibrarySortChoice(LibrarySort.NAME, SortDirection.DESCENDING), store.load("lib"))
    }

    @Test
    fun `garbage never crashes`() {
        listOf("", ":", "CriticRating", "CriticRating:Sideways", "::::", "Random:").forEach { raw ->
            persistence.map["lib"] = raw
            val loaded = store.load("lib")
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
}
