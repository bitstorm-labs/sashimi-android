package dev.bitstorm.sashimi.core.home

import dev.bitstorm.sashimi.core.model.JellyfinLibrary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SideMenuTest {
    private val movies = JellyfinLibrary("movies", "Movies", "movies")
    private val tv = JellyfinLibrary("tv", "TV Shows", "tvshows")
    private val anime = JellyfinLibrary("anime", "Anime", "tvshows")
    private val kids = JellyfinLibrary("kids", "Kids", "movies")

    private fun keys(items: List<SideMenuItem>) = items.map { it.key }

    private fun row(
        library: JellyfinLibrary,
        home: Boolean = true,
        menu: Boolean = true,
    ) = HomeRowConfig.library(library.id, library.name, isEnabled = home).copy(showInSideMenu = menu)

    @Test
    fun `libraries follow the Home row order between Home and Search`() {
        val rows = listOf(HomeRowConfig.continueWatching(), row(tv), row(movies))
        assertEquals(
            listOf("home", "search", "watchlist", "library:tv", "library:movies", "downloads", "settings"),
            keys(SideMenu.items(rows, listOf(movies, tv))),
        )
    }

    @Test
    fun `a row hidden from the side menu drops, and Home visibility has no say`() {
        val rows = listOf(row(movies), row(tv, menu = false), row(anime, home = false), row(kids, home = false, menu = false))
        assertEquals(
            listOf("home", "search", "watchlist", "library:movies", "library:anime", "downloads", "settings"),
            keys(SideMenu.items(rows, listOf(movies, tv, anime, kids))),
        )
    }

    @Test
    fun `a library added on the server since is shown, after the saved order`() {
        val rows = listOf(row(tv))
        assertEquals(
            listOf("home", "search", "watchlist", "library:tv", "library:movies", "downloads", "settings"),
            keys(SideMenu.items(rows, listOf(movies, tv))),
        )
    }

    @Test
    fun `a row naming a library the server dropped is ignored`() {
        val rows = listOf(row(kids), row(movies))
        assertEquals(
            listOf("home", "search", "watchlist", "library:movies", "downloads", "settings"),
            keys(SideMenu.items(rows, listOf(movies))),
        )
    }

    @Test
    fun `a TV lists only what has a page there, online or not`() {
        val rows = listOf(row(movies), HomeRowConfig.continueWatching())
        val everything = SideMenu.items(rows, listOf(movies), showLists = true, showRequests = true, showDashboard = true)
        assertEquals(
            listOf("home", "search", "watchlist", "library:movies", "lists", "requests", "dashboard", "settings"),
            keys(SideMenu.onTelevision(everything)),
        )
        assertEquals(
            listOf("home", "settings"),
            keys(SideMenu.onTelevision(SideMenu.items(rows, listOf(movies), online = false))),
        )
    }

    @Test
    fun `Home and Settings are always there, even with everything else hidden`() {
        val rows =
            listOf(row(movies, menu = false), row(tv, menu = false)) +
                listOf(HomeRowConfig.watchlist(), HomeRowConfig.search(), HomeRowConfig.downloads()).map { it.copy(showInSideMenu = false) }
        val items = SideMenu.items(rows, listOf(movies, tv))
        assertEquals(SideMenu.ALWAYS_SHOWN, items)
        assertFalse(items.any { it is SideMenuItem.Library })
    }

    @Test
    fun `there is no separate Libraries entry`() {
        val items = SideMenu.items(listOf(row(movies)), listOf(movies))
        assertEquals(1, items.count { it is SideMenuItem.Library })
        assertFalse(keys(items).contains("libraries"))
    }

    @Test
    fun `offline lists only what works without the server`() {
        assertEquals(listOf("home", "downloads", "settings"), keys(SideMenu.items(listOf(row(movies)), listOf(movies), online = false)))
    }

    @Test
    fun `only library rows have a side-menu toggle and the search-only footnote`() {
        assertFalse(HomeRowConfig.continueWatching().isSideMenuDestination)
        assertTrue(row(movies, home = false, menu = false).isOnlyReachableFromSearch)
        assertFalse(row(movies, home = true, menu = false).isOnlyReachableFromSearch)
        assertFalse(row(movies, home = false, menu = true).isOnlyReachableFromSearch)
    }

    @Test
    fun `saved rows from before the setting existed decode as shown`() {
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val old = """[{"kind":"LIBRARY","libraryId":"movies","libraryName":"Movies","isEnabled":false}]"""
        assertTrue(json.decodeFromString<List<HomeRowConfig>>(old).single().showInSideMenu)
    }

    @Test
    fun `Lists follows the libraries and can be hidden`() {
        val rows = listOf(row(movies), row(tv))
        assertEquals(
            listOf("home", "search", "watchlist", "library:movies", "library:tv", "lists", "downloads", "settings"),
            keys(SideMenu.items(rows, listOf(movies, tv), showLists = true)),
        )
        assertFalse(keys(SideMenu.items(rows, listOf(movies, tv), showLists = false)).contains("lists"))
        assertFalse(
            "lists need the server",
            keys(SideMenu.items(rows, listOf(movies, tv), online = false, showLists = true)).contains("lists"),
        )
    }

    @Test
    fun `the channels are listed where their row is, while the server has some and the menu shows them`() {
        val rows = listOf(HomeRowConfig.search(), HomeRowConfig.channels(), HomeRowConfig.watchlist())

        fun keys(
            rows: List<HomeRowConfig>,
            has: Boolean = true,
        ) = SideMenu.items(rows, emptyList(), showChannels = has).map { it.key }
        assertEquals(listOf("home", "search", "channels", "watchlist"), keys(rows).take(4))
        assertFalse("channels" in keys(rows, has = false))
        assertFalse("channels" in keys(rows.map { it.copy(showInSideMenu = false) }))
        assertTrue("not on Home, and still in the menu", "channels" in keys(rows.map { it.copy(isEnabled = false) }))
        assertTrue("an order from before there were any", "channels" in keys(listOf(HomeRowConfig.search())))
    }
}
