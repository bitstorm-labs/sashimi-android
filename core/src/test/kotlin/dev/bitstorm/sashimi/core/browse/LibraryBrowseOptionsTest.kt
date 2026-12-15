package dev.bitstorm.sashimi.core.browse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryBrowseOptionsTest {
    /**
     * Every value must be a member of Jellyfin's `ItemSortBy` enum
     * (Jellyfin.Data/Enums/ItemSortBy.cs): an unknown name fails the whole
     * Items request with 400.
     */
    @Test
    fun `sort wire values match Jellyfin ItemSortBy names`() {
        assertEquals("SortName", LibrarySort.NAME.wire)
        assertEquals("DateCreated", LibrarySort.DATE_ADDED.wire)
        assertEquals("PremiereDate", LibrarySort.RELEASE_DATE.wire)
        assertEquals("ProductionYear", LibrarySort.YEAR.wire)
        assertEquals("DatePlayed", LibrarySort.DATE_PLAYED.wire)
        assertEquals("CommunityRating", LibrarySort.COMMUNITY_RATING.wire)
        assertEquals("CriticRating", LibrarySort.CRITICS_RATING.wire)
        assertEquals("Runtime", LibrarySort.RUNTIME.wire)
        assertEquals("VideoBitRate", LibrarySort.QUALITY.wire)
        assertEquals("Random", LibrarySort.RANDOM.wire)
    }

    @Test
    fun `labels name both ratings and say what Quality sorts by`() {
        assertEquals("Community Rating", LibrarySort.COMMUNITY_RATING.label)
        assertEquals("Critics Rating", LibrarySort.CRITICS_RATING.label)
        assertEquals("Quality (Bitrate)", LibrarySort.QUALITY.label)
    }

    @Test
    fun `only Random ignores the sort direction`() {
        assertFalse(LibrarySort.RANDOM.isDirectional)
        LibrarySort.entries.filter { it != LibrarySort.RANDOM }.forEach { assertTrue(it.name, it.isDirectional) }
    }

    @Test
    fun `TV libraries leave out sorts a series has no value for`() {
        val tv = LibrarySort.optionsFor("tvshows")
        assertFalse(LibrarySort.QUALITY in tv)
        assertFalse(LibrarySort.DATE_PLAYED in tv)
        assertTrue(LibrarySort.RANDOM in tv)
        assertEquals(LibrarySort.entries, LibrarySort.optionsFor("movies"))
        assertEquals(LibrarySort.entries, LibrarySort.optionsFor(null))
    }

    @Test
    fun `fromWire falls back to Name for unknown or missing values`() {
        assertEquals(LibrarySort.CRITICS_RATING, LibrarySort.fromWire("CriticRating"))
        assertEquals(LibrarySort.NAME, LibrarySort.fromWire("SomethingFromANewerBuild"))
        assertEquals(LibrarySort.NAME, LibrarySort.fromWire(""))
        assertEquals(LibrarySort.NAME, LibrarySort.fromWire(null))
    }

    @Test
    fun `filter maps to isPlayed`() {
        assertNull(LibraryFilter.ALL.isPlayed)
        assertEquals(false, LibraryFilter.UNWATCHED.isPlayed)
        assertEquals(true, LibraryFilter.WATCHED.isPlayed)
        assertNull(LibraryFilter.FAVORITES.isPlayed)
    }

    @Test
    fun `filter maps to isFavorite`() {
        assertNull(LibraryFilter.ALL.isFavorite)
        assertNull(LibraryFilter.UNWATCHED.isFavorite)
        assertEquals(true, LibraryFilter.FAVORITES.isFavorite)
    }

    @Test
    fun `sort direction toggles and maps to wire`() {
        assertEquals("Ascending", SortDirection.ASCENDING.wire)
        assertEquals("Descending", SortDirection.DESCENDING.wire)
        assertEquals(SortDirection.DESCENDING, SortDirection.ASCENDING.toggled())
        assertEquals(SortDirection.ASCENDING, SortDirection.DESCENDING.toggled())
    }
}
