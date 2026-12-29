package dev.bitstorm.sashimi.core.detail

import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.model.UserItemDataDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DetailActionsTest {
    private val episode =
        BaseItemDto(
            id = "e6",
            type = ItemType.EPISODE,
            seriesId = "show",
            seasonId = "s2",
            parentIndexNumber = 2,
            indexNumber = 6,
        )
    private val movie = BaseItemDto(id = "m", type = ItemType.MOVIE, localTrailerCount = 1)
    private val series = BaseItemDto(id = "show", type = ItemType.SERIES)

    @Test
    fun `episode More menu is navigation then item management`() {
        assertEquals(
            listOf(
                DetailMenuItem.GO_TO_SERIES,
                DetailMenuItem.GO_TO_SEASON,
                DetailMenuItem.FAVORITE,
                DetailMenuItem.FILE_INFO,
                DetailMenuItem.REFRESH_METADATA,
                DetailMenuItem.DELETE,
            ),
            DetailActions.moreMenu(episode.copy(canDelete = true), online = true, isAdmin = true),
        )
    }

    @Test
    fun `Go to Season needs the episode's season id and a connection`() {
        assertFalse(DetailMenuItem.GO_TO_SEASON in DetailActions.moreMenu(episode.copy(seasonId = null), true))
        assertFalse(DetailMenuItem.GO_TO_SEASON in DetailActions.moreMenu(episode, online = false))
        assertFalse(DetailMenuItem.GO_TO_SEASON in DetailActions.moreMenu(movie, online = true))
        assertFalse(DetailMenuItem.GO_TO_SEASON in DetailActions.moreMenu(series, online = true))
    }

    @Test
    fun `Add to Channel is for who manages the channels, and for what one can air`() {
        fun menu(
            item: BaseItemDto,
            online: Boolean = true,
        ) = DetailActions.moreMenu(item, online, managesChannels = true)
        for (item in listOf(movie, series, episode.copy(seriesId = "show"))) {
            assertTrue(DetailMenuItem.ADD_TO_CHANNEL in menu(item))
            assertFalse(DetailMenuItem.ADD_TO_CHANNEL in DetailActions.moreMenu(item, online = true, isAdmin = true))
        }
        assertFalse(DetailMenuItem.ADD_TO_CHANNEL in menu(movie, online = false))
        assertFalse(DetailMenuItem.ADD_TO_CHANNEL in menu(movie.copy(type = ItemType.PLAYLIST)))
    }

    @Test
    fun `navigation never sits in the main row`() {
        for (item in listOf(episode, movie, series)) {
            val row = DetailActions.mainRow(item, online = true, hasStartOver = true)
            assertEquals(DetailRowButton.PLAY, row.first())
            assertEquals(DetailRowButton.MORE, row.last())
        }
        // The row has no Series / Season / channel buttons at all: only these.
        assertEquals(
            listOf(DetailRowButton.PLAY, DetailRowButton.WATCHED, DetailRowButton.DOWNLOAD, DetailRowButton.MORE),
            DetailActions.mainRow(episode, online = true, hasStartOver = false),
        )
    }

    @Test
    fun `Shuffle and Trailer sit in the main row in Apple order`() {
        // Apple DetailRowAction.mainRow: Play, Start Over, Shuffle, Trailer, Watched, Download, More.
        // Compared by name so this also runs (and fails) against the pre-#198 enum.
        fun row(item: BaseItemDto) = DetailActions.mainRow(item, online = true).map { it.name }
        assertEquals(listOf("PLAY", "SHUFFLE", "TRAILER", "WATCHED", "MORE"), row(series.copy(localTrailerCount = 2)))
        assertEquals(listOf("PLAY", "TRAILER", "WATCHED", "DOWNLOAD", "MORE"), row(movie))
        // Episodes never show Trailer (Apple parity).
        assertEquals(listOf("PLAY", "WATCHED", "DOWNLOAD", "MORE"), row(episode.copy(localTrailerCount = 1)))
    }

    @Test
    fun `Start Over follows Play when there is progress`() {
        assertEquals(
            listOf(
                DetailRowButton.PLAY,
                DetailRowButton.START_OVER,
                DetailRowButton.SHUFFLE,
                DetailRowButton.TRAILER,
                DetailRowButton.WATCHED,
                DetailRowButton.MORE,
            ),
            DetailActions.mainRow(series.copy(localTrailerCount = 2), online = true, hasStartOver = true),
        )
        // Offline: Start Over and Trailer still play; Watched and Shuffle need the server.
        assertEquals(
            listOf(
                DetailRowButton.PLAY,
                DetailRowButton.START_OVER,
                DetailRowButton.TRAILER,
                DetailRowButton.DOWNLOAD,
                DetailRowButton.MORE,
            ),
            DetailActions.mainRow(movie, online = false, hasStartOver = true),
        )
    }

    @Test
    fun `Start Over, Trailer and Shuffle are not in More`() {
        val more = DetailActions.moreMenu(movie, online = true) + DetailActions.moreMenu(episode, online = true)
        assertFalse(more.any { it.name == "START_OVER" || it.name == "PLAY_TRAILER" || it.name == "SHUFFLE" })
    }

    @Test
    fun `movie More menu is item management only`() {
        assertEquals(
            listOf(
                DetailMenuItem.FAVORITE,
                DetailMenuItem.FILE_INFO,
                DetailMenuItem.REFRESH_METADATA,
                DetailMenuItem.DELETE,
            ),
            DetailActions.moreMenu(movie.copy(canDelete = true), online = true, isAdmin = true),
        )
    }

    @Test
    fun `Refresh Metadata is for administrators and Delete needs the server's CanDelete, as on Roku`() {
        val plain = DetailActions.moreMenu(movie, online = true)
        assertFalse(DetailMenuItem.REFRESH_METADATA in plain)
        assertFalse("no CanDelete from the server", DetailMenuItem.DELETE in plain)
        assertFalse(DetailMenuItem.DELETE in DetailActions.moreMenu(movie.copy(canDelete = false), online = true, isAdmin = true))
        assertTrue(DetailMenuItem.DELETE in DetailActions.moreMenu(movie.copy(canDelete = true), online = true))
        assertTrue(DetailMenuItem.REFRESH_METADATA in DetailActions.moreMenu(movie, online = true, isAdmin = true))
    }

    @Test
    fun `the editor is for administrators, where there is one`() {
        fun menu(
            item: BaseItemDto = movie,
            isAdmin: Boolean = true,
            hasEditor: Boolean = true,
        ) = DetailActions.moreMenu(item, online = true, isAdmin = isAdmin, hasEditor = hasEditor)
        assertEquals(
            listOf(
                DetailMenuItem.FAVORITE,
                DetailMenuItem.FILE_INFO,
                DetailMenuItem.EDIT_METADATA,
                DetailMenuItem.EDIT_ARTWORK,
                DetailMenuItem.REFRESH_METADATA,
            ),
            menu(),
        )
        assertFalse(DetailMenuItem.EDIT_METADATA in menu(isAdmin = false))
        assertFalse("a TV", DetailMenuItem.EDIT_METADATA in menu(hasEditor = false))
        assertFalse(DetailMenuItem.EDIT_METADATA in menu(movie.copy(type = ItemType.PLAYLIST)))
    }

    @Test
    fun `a season plays its next unwatched episode, not the season item`() {
        val season = BaseItemDto(id = "s2", type = ItemType.SEASON, indexNumber = 2)
        val eps =
            listOf(
                BaseItemDto(id = "e1", type = ItemType.EPISODE, userData = UserItemDataDto(played = true)),
                BaseItemDto(id = "e2", type = ItemType.EPISODE),
            )
        assertEquals("e2", DetailActions.playTargetId(season, nextEpisode = null, seasonEpisodes = eps))
        assertEquals("show-next", DetailActions.playTargetId(series, BaseItemDto(id = "show-next"), emptyList()))
        assertEquals("m", DetailActions.playTargetId(movie, null, emptyList()))
    }

    @Test
    fun `Add to List sits right before More on movies, series and episodes`() {
        for (item in listOf(movie, series, episode)) {
            val row = DetailActions.mainRow(item, online = true, listsAvailable = true)
            assertEquals(listOf(DetailRowButton.ADD_TO_LIST, DetailRowButton.MORE), row.takeLast(2))
        }
    }

    @Test
    fun `Add to List is never offered on a season, offline, or for another server's title`() {
        val season = BaseItemDto(id = "s", type = ItemType.SEASON)
        assertFalse(DetailRowButton.ADD_TO_LIST in DetailActions.mainRow(season, online = true, listsAvailable = true))
        assertFalse(DetailRowButton.ADD_TO_LIST in DetailActions.mainRow(movie, online = false, listsAvailable = true))
        assertFalse(DetailRowButton.ADD_TO_LIST in DetailActions.mainRow(movie, online = true, listsAvailable = false))
    }
}
