package dev.bitstorm.sashimi.core.server

import dev.bitstorm.sashimi.core.detail.DetailActions
import dev.bitstorm.sashimi.core.detail.DetailMenuItem
import dev.bitstorm.sashimi.core.detail.DetailRowButton
import dev.bitstorm.sashimi.core.detail.ItemContextAction
import dev.bitstorm.sashimi.core.detail.ItemContextActions
import dev.bitstorm.sashimi.core.detail.SeasonPage
import dev.bitstorm.sashimi.core.detail.SeasonPageButton
import dev.bitstorm.sashimi.core.home.HomeRowConfig
import dev.bitstorm.sashimi.core.home.PrimaryTab
import dev.bitstorm.sashimi.core.home.SideMenu
import dev.bitstorm.sashimi.core.home.SideMenuItem
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a page offers on Plex: only what Plex can do, for the server's owner too. */
class PlexCapabilitiesTest {
    private val plex = ServerCapabilities.PLEX
    private val film = BaseItemDto(id = "1", name = "Film", type = ItemType.MOVIE, localTrailerCount = 1)
    private val episode = BaseItemDto(id = "2", name = "Part 1", type = ItemType.EPISODE, seriesId = "3", seasonId = "4", canDelete = true)

    @Test
    fun `a film's buttons`() {
        fun row(hasDownload: Boolean) =
            DetailActions.mainRow(film, online = true, listsAvailable = true, capabilities = plex, hasDownload = hasDownload)
        assertEquals(
            listOf(
                DetailRowButton.PLAY,
                DetailRowButton.TRAILER,
                DetailRowButton.WATCHED,
                DetailRowButton.DOWNLOAD,
                DetailRowButton.MORE,
            ),
            row(false),
        )
        assertTrue("a copy that is here can still be deleted", DetailRowButton.DOWNLOAD in row(true))
        val jellyfin = DetailActions.mainRow(film, online = true, listsAvailable = true)
        assertTrue(jellyfin.containsAll(listOf(DetailRowButton.DOWNLOAD, DetailRowButton.ADD_TO_LIST)))
    }

    @Test
    fun `the menu behind them`() {
        assertEquals(
            listOf(DetailMenuItem.GO_TO_SERIES, DetailMenuItem.GO_TO_SEASON, DetailMenuItem.FILE_INFO),
            DetailActions.moreMenu(episode, online = true, isAdmin = true, hasEditor = true, capabilities = plex, managesChannels = true),
        )
        val jellyfin = DetailActions.moreMenu(episode, online = true, isAdmin = true, hasEditor = true, managesChannels = true)
        assertEquals(DetailMenuItem.entries, jellyfin)
    }

    @Test
    fun `the menu of a card`() {
        val shown =
            ItemContextActions.available(film, online = true, isAdmin = true, hasDownload = false, hasEditor = true, capabilities = plex)
        assertEquals(listOf(ItemContextAction.PLAY, ItemContextAction.MARK_WATCHED, ItemContextAction.DOWNLOAD), shown)
    }

    @Test
    fun `a season's buttons`() =
        assertEquals(
            listOf(SeasonPageButton.PLAY, SeasonPageButton.MARK_SEASON, SeasonPageButton.DOWNLOAD_SEASON, SeasonPageButton.SERIES),
            SeasonPage.buttons(online = true, capabilities = plex),
        )

    @Test
    fun `the side menu, whatever was switched on for another server`() {
        fun menu(
            capabilities: ServerCapabilities,
            hasDownloads: Boolean = false,
        ) = SideMenu.items(
            rows = emptyList(),
            libraries = emptyList(),
            showLists = true,
            showRequests = true,
            showDashboard = true,
            showChannels = true,
            capabilities = capabilities,
            hasDownloads = hasDownloads,
        )
        val hidden =
            setOf(SideMenuItem.Lists, SideMenuItem.Watchlist, SideMenuItem.Channels, SideMenuItem.Dashboard)
        assertEquals(emptySet<SideMenuItem>(), menu(plex).toSet() intersect hidden)
        assertTrue(SideMenuItem.Requests in menu(plex))
        assertTrue(SideMenuItem.Downloads in menu(plex))
        assertTrue(
            "what is on the device stays in reach",
            SideMenuItem.Downloads in menu(plex.copy(downloads = false), hasDownloads = true),
        )
        assertEquals("nothing was only hidden", hidden, menu(ServerCapabilities.JELLYFIN).toSet() intersect hidden)
    }

    @Test
    fun `Home's rows and the phone's tabs`() {
        val kinds = HomeRowConfig.Kind.entries.filterNot { SideMenu.isOffered(it, plex, hasDownloads = false) }
        assertEquals(
            setOf("WATCHLIST", "LISTS", "LIST", "CHANNELS", "DASHBOARD"),
            kinds.map { it.name }.toSet(),
        )
        assertTrue(HomeRowConfig.Kind.entries.all { SideMenu.isOffered(it, ServerCapabilities.JELLYFIN, hasDownloads = false) })
        val tabs = PrimaryTab.phoneTabs(online = true, showLists = false, showWatchlist = false, showDownloads = false)
        assertFalse(PrimaryTab.DOWNLOADS in tabs)
        assertTrue(
            "offline there is little else",
            PrimaryTab.DOWNLOADS in PrimaryTab.phoneTabs(online = false, showLists = false, showWatchlist = false, showDownloads = false),
        )
    }
}
