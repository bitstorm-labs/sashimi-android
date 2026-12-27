package dev.bitstorm.sashimi.core.downloads

import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.playback.EpisodeStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineReconstructionTest {
    private fun episode(
        id: String,
        season: Int,
        ep: Int,
        seriesId: String = "series1",
        seriesName: String = "The Show",
        status: DownloadStatus = DownloadStatus.COMPLETED,
        localTicks: Long = 0,
        serverId: String = DownloadKey.UNKNOWN_SERVER,
    ) = DownloadedItemEntity(
        serverId = serverId,
        itemId = id,
        name = "Ep $ep",
        seriesName = seriesName,
        seriesId = seriesId,
        seasonNumber = season,
        episodeNumber = ep,
        itemType = ItemType.EPISODE.wireName,
        status = status.wireName,
        localPositionTicks = localTicks,
    )

    private fun movie(
        id: String,
        status: DownloadStatus = DownloadStatus.COMPLETED,
    ) = DownloadedItemEntity(itemId = id, name = id, itemType = ItemType.MOVIE.wireName, status = status.wireName)

    @Test
    fun `synthetic seasons cover distinct season numbers ascending`() {
        val eps = listOf(episode("a", 2, 1), episode("b", 1, 3), episode("c", 1, 1), episode("d", 2, 2))
        val seasons = OfflineReconstruction.syntheticSeasons(eps, "series1")
        assertEquals(listOf("Season 1", "Season 2"), seasons.map { it.name })
        assertEquals(listOf(1, 2), seasons.map { it.indexNumber })
        assertEquals("offline-season-1", seasons.first().id)
        assertTrue(seasons.all { it.type == ItemType.SEASON && it.seriesId == "series1" })
    }

    @Test
    fun `series groups sort episodes by season then episode`() {
        val items = listOf(episode("a", 1, 2), episode("b", 1, 1), episode("c", 2, 1), movie("m"))
        val groups = OfflineReconstruction.seriesGroups(items)
        assertEquals(1, groups.size)
        assertEquals(listOf("b", "a", "c"), groups.first().episodes.map { it.itemId })
        assertEquals("b", groups.first().representative.itemId)
    }

    @Test
    fun `only completed items are browsable offline`() {
        val items =
            listOf(episode("a", 1, 1), episode("b", 1, 2, status = DownloadStatus.DOWNLOADING), movie("m", status = DownloadStatus.QUEUED))
        assertEquals(listOf("a"), OfflineReconstruction.completed(items).map { it.itemId })
        assertTrue(OfflineReconstruction.movies(items).isEmpty())
    }

    @Test
    fun `continue watching only includes items with local progress`() {
        val items = listOf(episode("a", 1, 1, localTicks = 500), episode("b", 1, 2, localTicks = 0))
        assertEquals(listOf("a"), OfflineReconstruction.continueWatching(items).map { it.itemId })
    }

    @Test
    fun `episodes for series matches by id, and by name only without an id`() {
        val items =
            listOf(
                episode("a", 1, 1, seriesId = "series1", seriesName = "The Show"),
                // Same title, different series: another show.
                episode("b", 1, 2, seriesId = "other", seriesName = "The Show"),
                episode("c", 1, 3, seriesId = "series1", seriesName = "Different"),
                episode("d", 1, 4, seriesName = "The Show").copy(seriesId = null),
            )
        val matched = OfflineReconstruction.episodesForSeries(items, "series1", "The Show")
        assertEquals(setOf("a", "c", "d"), matched.map { it.itemId }.toSet())
    }

    @Test
    fun `asBaseItemDto carries local resume position when set`() {
        val dto = OfflineReconstruction.asBaseItemDto(episode("a", 3, 4, localTicks = 12345))
        assertEquals(ItemType.EPISODE, dto.type)
        assertEquals(3, dto.parentIndexNumber)
        assertEquals(4, dto.indexNumber)
        assertEquals(12345L, dto.userData?.playbackPositionTicks)
    }

    @Test
    fun `asBaseItemDto omits userData when no local progress`() {
        val dto = OfflineReconstruction.asBaseItemDto(episode("a", 1, 1, localTicks = 0))
        assertEquals(null, dto.userData)
    }

    @Test
    fun `two shows with the same title stay two groups`() {
        val items =
            listOf(
                episode("a", 1, 1, seriesId = "office-uk", seriesName = "The Office"),
                episode("b", 1, 1, seriesId = "office-us", seriesName = "The Office"),
            )
        val groups = OfflineReconstruction.seriesGroups(items)
        assertEquals(setOf("office-uk", "office-us"), groups.map { it.seriesId }.toSet())
        assertEquals(listOf(1, 1), groups.map { it.episodes.size })
    }

    @Test
    fun `one show downloaded from two servers is a group per server`() {
        val items = listOf(episode("a", 1, 1, serverId = "server-a"), episode("b", 1, 2, serverId = "server-b"))
        val groups = OfflineReconstruction.seriesGroups(items)
        assertEquals(listOf("server-a", "server-b"), groups.map { it.serverId })
        assertEquals(listOf(listOf("a"), listOf("b")), groups.map { g -> g.episodes.map { it.itemId } })
    }

    @Test
    fun `episodes without a series id still group by name`() {
        val noId =
            DownloadedItemEntity(
                itemId = "x",
                name = "Ep",
                seriesName = "Old",
                itemType = ItemType.EPISODE.wireName,
                status = DownloadStatus.COMPLETED.wireName,
            )
        val groups = OfflineReconstruction.seriesGroups(listOf(noId, noId.copy(itemId = "y")))
        assertEquals(1, groups.size)
        assertEquals(
            listOf("x", "y"),
            OfflineReconstruction.episodesForSeries(listOf(noId, noId.copy(itemId = "y")), "x", "Old").map { it.itemId },
        )
    }

    @Test
    fun `a series page lists only its own show, not a same-titled one`() {
        val items =
            listOf(
                episode("a", 1, 1, seriesId = "office-uk", seriesName = "The Office"),
                episode("b", 1, 1, seriesId = "office-us", seriesName = "The Office"),
            )
        assertEquals(listOf("a"), OfflineReconstruction.episodesForSeries(items, "office-uk", "The Office").map { it.itemId })
    }

    @Test
    fun `the episode before and after is the nearest one downloaded, specials first`() {
        val items =
            listOf(
                episode("s2e1", 2, 1),
                episode("s1e4", 1, 4),
                episode("s1e1", 1, 1),
                episode("special", 0, 3),
                episode("on its way", 1, 2, status = DownloadStatus.DOWNLOADING),
                episode("another show", 1, 3, seriesId = "series2", seriesName = "Another"),
                episode("unnumbered", 1, 2).copy(episodeNumber = null),
                movie("m"),
            )

        fun beside(id: String) =
            EpisodeStep.entries.map { step ->
                OfflineReconstruction.neighbour(items, OfflineReconstruction.asBaseItemDto(items.first { it.itemId == id }), step)?.id
            }
        assertEquals(listOf(null, "s1e1"), beside("special"))
        assertEquals(listOf("special", "s1e4"), beside("s1e1"))
        assertEquals(listOf("s1e1", "s2e1"), beside("s1e4"))
        assertEquals(listOf("s1e4", null), beside("s2e1"))
        assertEquals(listOf(null, null), beside("unnumbered"))
        assertEquals(listOf(null, null), beside("m"))
    }
}
