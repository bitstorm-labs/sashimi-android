package dev.bitstorm.sashimi.core.home

import dev.bitstorm.sashimi.core.model.JellyfinLibrary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** In-memory [HomeRowStore]; `saved == null` models a first launch. */
private class FakeHomeRowStore(
    var saved: List<HomeRowConfig>? = null,
) : HomeRowStore {
    override fun load(): List<HomeRowConfig>? = saved

    override fun save(rows: List<HomeRowConfig>) {
        saved = rows
    }
}

private fun library(
    id: String,
    name: String,
) = JellyfinLibrary(id = id, name = name, collectionType = "movies")

class HomeRowSettingsTest {
    @Test
    fun `the channels come after Continue Watching, wherever that is, and stay where they are put`() {
        val saved = listOf(HomeRowConfig.library("lib1", "Movies"), HomeRowConfig.continueWatching(), HomeRowConfig.requests())
        val store = FakeHomeRowStore(saved)
        val settings = HomeRowSettings(store)

        fun homeRows() =
            settings.rows.value
                .filterNot { it.isMenuOnly }
                .map { it.id }
        assertEquals(listOf("lib1", "continue_watching", "channels", "requests"), homeRows())
        assertTrue(
            settings.rows.value
                .first { it.id == "channels" }
                .isUnplaced,
        )

        settings.toggleRow("channels")
        val hidden = HomeRowSettings(store).rows.value.first { it.id == "channels" }
        assertFalse("hidden, also after a restart", hidden.isEnabled)
        assertFalse("somebody has decided", hidden.isUnplaced)

        val at = settings.rows.value.indexOfFirst { it.id == "channels" }
        settings.moveRow(at, 0)
        assertEquals(
            "channels",
            HomeRowSettings(store)
                .rows.value
                .first()
                .id,
        )
    }

    @Test
    fun `first launch defaults to Search, Watchlist, Continue Watching, then the trailing entries`() {
        val settings = HomeRowSettings(FakeHomeRowStore(saved = null))
        val rows = settings.rows.value
        assertEquals(
            listOf(
                "menu:search",
                "menu:watchlist",
                "continue_watching",
                "channels",
                "menu:lists",
                "requests",
                "menu:dashboard",
                "menu:downloads",
            ),
            rows.map { it.id },
        )
        assertEquals(HomeRowConfig.Kind.CONTINUE_WATCHING, rows[2].kind)
    }

    @Test
    fun `persisted rows are restored in order, with only the missing built-ins added`() {
        val store =
            FakeHomeRowStore(
                saved =
                    listOf(
                        HomeRowConfig.library(id = "L1", name = "Movies", isEnabled = false),
                        HomeRowConfig.continueWatching(),
                    ),
            )
        val settings = HomeRowSettings(store)
        val rows = settings.rows.value
        assertEquals(
            listOf(
                "menu:search",
                "menu:watchlist",
                "L1",
                "continue_watching",
                "channels",
                "requests",
                "menu:lists",
                "menu:dashboard",
                "menu:downloads",
            ),
            rows.map { it.id },
        )
        assertFalse(rows.first { it.id == "L1" }.isEnabled)
    }

    @Test
    fun `updateLibraries appends new libraries and persists`() {
        val store = FakeHomeRowStore(saved = null)
        val settings = HomeRowSettings(store)

        settings.updateLibraries(listOf(library("L1", "Movies"), library("L2", "Shows")))

        val rows = settings.rows.value
        assertEquals(
            listOf(
                "menu:search",
                "menu:watchlist",
                "continue_watching",
                "channels",
                "L1",
                "L2",
                "menu:lists",
                "requests",
                "menu:dashboard",
                "menu:downloads",
            ),
            rows.map { it.id },
        )
        assertEquals(rows, store.saved)
    }

    @Test
    fun `updateLibraries drops libraries that disappear but keeps order`() {
        val settings = HomeRowSettings(FakeHomeRowStore(saved = null))
        settings.updateLibraries(listOf(library("L1", "Movies"), library("L2", "Shows")))

        settings.updateLibraries(listOf(library("L2", "Shows")))

        val ids = settings.rows.value.map { it.id }
        assertEquals(
            listOf(
                "menu:search",
                "menu:watchlist",
                HomeRowConfig.CONTINUE_WATCHING_ID,
                "channels",
                "L2",
                "menu:lists",
                "requests",
                "menu:dashboard",
                "menu:downloads",
            ),
            ids,
        )
    }

    @Test
    fun `updateLibraries preserves visibility of existing rows`() {
        val settings = HomeRowSettings(FakeHomeRowStore(saved = null))
        settings.updateLibraries(listOf(library("L1", "Movies")))
        settings.toggleRow("L1")

        // Re-running with the same library must not re-enable it.
        settings.updateLibraries(listOf(library("L1", "Movies")))

        assertFalse(
            settings.rows.value
                .first { it.id == "L1" }
                .isEnabled,
        )
    }

    @Test
    fun `toggleRow flips visibility`() {
        val settings = HomeRowSettings(FakeHomeRowStore(saved = null))
        assertTrue(
            settings.rows.value
                .first { it.id == HomeRowConfig.CONTINUE_WATCHING_ID }
                .isEnabled,
        )
        settings.toggleRow(HomeRowConfig.CONTINUE_WATCHING_ID)
        assertFalse(
            settings.rows.value
                .first { it.id == HomeRowConfig.CONTINUE_WATCHING_ID }
                .isEnabled,
        )
    }

    @Test
    fun `moveRow reorders and out-of-range is a no-op`() {
        val settings = HomeRowSettings(FakeHomeRowStore(saved = null))
        settings.updateLibraries(listOf(library("L1", "Movies"), library("L2", "Shows")))

        settings.moveRow(fromIndex = 5, toIndex = 0)
        assertEquals(
            "L2",
            settings.rows.value
                .first()
                .id,
        )

        val before = settings.rows.value
        settings.moveRow(fromIndex = 10, toIndex = 0)
        assertEquals(before, settings.rows.value)
    }
}

class HomeRowSideMenuToggleTest {
    @Test
    fun `toggling the side menu flips only that library row and persists`() {
        val store = FakeHomeRowStore()
        val settings = HomeRowSettings(store)
        settings.updateLibraries(listOf(library("a", "A"), library("b", "B")))

        settings.toggleSideMenu("a")
        settings.toggleSideMenu(HomeRowConfig.CONTINUE_WATCHING_ID)

        val rows = store.saved!!.associateBy { it.id }
        assertFalse(rows.getValue("a").showInSideMenu)
        assertTrue(rows.getValue("a").isEnabled)
        assertTrue(rows.getValue("b").showInSideMenu)
        assertTrue(rows.getValue(HomeRowConfig.CONTINUE_WATCHING_ID).showInSideMenu)
    }

    @Test
    fun `a new subscription's row goes right after Continue Watching, in subscription order`() {
        val store =
            FakeHomeRowStore(
                listOf(HomeRowConfig.library("lib1", "Movies"), HomeRowConfig.continueWatching(), HomeRowConfig.library("lib2", "TV")),
            )
        val settings = HomeRowSettings(store)

        settings.updateListRows(listOf("a" to "From Marge: Xmas", "b" to "Mine"))

        assertEquals(
            listOf(
                "menu:search",
                "menu:watchlist",
                "lib1",
                "continue_watching",
                "list:a",
                "list:b",
                "channels",
                "requests",
                "lib2",
                "menu:lists",
                "menu:dashboard",
                "menu:downloads",
            ),
            settings.rows.value.map { it.id },
        )
        assertEquals("From Marge: Xmas", settings.rows.value[4].displayName)
        assertEquals(settings.rows.value, store.saved)
    }

    @Test
    fun `a list row the user moved stays put, keeps its visibility, and takes the new title`() {
        val moved = HomeRowConfig.list("a", "Old").copy(isEnabled = false)
        val store = FakeHomeRowStore(listOf(HomeRowConfig.continueWatching(), HomeRowConfig.library("lib1", "Movies"), moved))
        val settings = HomeRowSettings(store)

        settings.updateListRows(listOf("a" to "From Marge: Renamed"))

        val row = settings.rows.value.first { it.kind == HomeRowConfig.Kind.LIST }
        assertEquals(
            listOf("menu:search", "menu:watchlist", "continue_watching", "channels", "requests", "lib1", "list:a"),
            settings.rows.value
                .map { it.id }
                .take(7),
        )
        assertFalse(row.isEnabled)
        assertEquals("From Marge: Renamed", row.displayName)
        assertFalse("a list row is not a side-menu destination", row.isSideMenuDestination)
    }

    @Test
    fun `unsubscribed lists lose their rows and library rows are untouched`() {
        val store =
            FakeHomeRowStore(
                listOf(HomeRowConfig.continueWatching(), HomeRowConfig.list("a", "A"), HomeRowConfig.library("lib1", "Movies")),
            )
        val settings = HomeRowSettings(store)

        settings.updateListRows(emptyList())
        settings.updateLibraries(listOf(library("lib1", "Movies")))

        assertEquals(
            listOf(
                "menu:search",
                "menu:watchlist",
                "continue_watching",
                "channels",
                "requests",
                "lib1",
                "menu:lists",
                "menu:dashboard",
                "menu:downloads",
            ),
            settings.rows.value.map {
                it.id
            },
        )
    }
}
