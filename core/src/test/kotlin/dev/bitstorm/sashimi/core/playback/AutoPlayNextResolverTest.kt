package dev.bitstorm.sashimi.core.playback

import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.playback.EpisodeStep.NEXT
import dev.bitstorm.sashimi.core.playback.EpisodeStep.PREVIOUS
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** An episode, "s1e2" by season and number. */
private fun ep(
    season: Int,
    number: Int?,
    id: String = "s${season}e$number",
    seasonId: String? = "s$season",
) = BaseItemDto(
    id = id,
    name = id,
    type = ItemType.EPISODE,
    seriesId = "show",
    seasonId = seasonId,
    parentIndexNumber = season,
    indexNumber = number,
)

private fun season(number: Int?) = BaseItemDto(id = "s$number", name = "s$number", type = ItemType.SEASON, indexNumber = number)

class AutoPlayNextResolverTest {
    /** What the server lists per season; one that isn't here fails. */
    private val lists =
        mutableMapOf(
            "s0" to listOf(ep(0, 1), ep(0, 2)),
            "s1" to listOf(ep(1, 1), ep(1, 2), ep(1, 3)),
            "s2" to listOf(ep(2, 1), ep(2, 2)),
        )
    private var seasons: List<BaseItemDto>? = listOf(season(1), season(2), season(0))
    private val downloads = ep(9, 9, id = "from the downloads")

    private suspend fun from(
        current: BaseItemDto,
        step: EpisodeStep,
    ) = AutoPlayNextResolver
        .resolve(
            current,
            step,
            episodesOf = { _, season -> lists[season] },
            seasonsOf = { seasons },
            fallback = { downloads },
        )?.id

    private val none = downloads.id

    @Test
    fun `within a season it is the one beside it`() =
        runTest {
            assertEquals("s1e3", from(ep(1, 2), NEXT))
            assertEquals("s1e1", from(ep(1, 2), PREVIOUS))
        }

    @Test
    fun `past a season's end it is the first of the following, and before its start the last of the one before`() =
        runTest {
            assertEquals("s2e1", from(ep(1, 3), NEXT))
            assertEquals("s1e3", from(ep(2, 1), PREVIOUS))
        }

    @Test
    fun `the specials come before the first season, wherever the server lists them`() =
        runTest {
            assertEquals("s0e2", from(ep(1, 1), PREVIOUS))
            assertEquals("s1e1", from(ep(0, 2), NEXT))
            assertEquals("nothing before the first special", none, from(ep(0, 1), PREVIOUS))
            assertEquals("nor are they what follows the last season", none, from(ep(2, 2), NEXT))
        }

    @Test
    fun `specials listed inside a season are passed over`() =
        runTest {
            lists["s1"] = listOf(ep(1, 1), ep(0, 1), ep(1, 2), ep(1, 3), ep(0, 2))
            assertEquals("s1e2", from(ep(1, 1), NEXT))
            assertEquals("s1e1", from(ep(1, 2), PREVIOUS))
            assertEquals("s2e1", from(ep(1, 3), NEXT))
            assertEquals("s1e3", from(ep(2, 1), PREVIOUS))
        }

    @Test
    fun `an empty season is passed over, and a gap in the numbers too`() =
        runTest {
            lists["s2"] = emptyList()
            lists["s5"] = listOf(ep(5, 1), ep(5, 2))
            seasons = listOf(season(1), season(2), season(5))
            assertEquals("s5e1", from(ep(1, 3), NEXT))
            assertEquals("s1e3", from(ep(5, 1), PREVIOUS))
        }

    @Test
    fun `a season is entered at its first numbered episode`() =
        runTest {
            lists["s2"] = listOf(ep(2, 0), ep(2, 1))
            assertEquals("s2e1", from(ep(1, 3), NEXT))
            assertEquals("s2e0", from(ep(2, 1), PREVIOUS))
            lists["s2"] = listOf(ep(2, null, id = "unnumbered"))
            assertEquals("unnumbered", from(ep(1, 3), NEXT))
        }

    @Test
    fun `a season known by another id is found by its number`() =
        runTest {
            lists["old"] = lists.getValue("s1")
            assertEquals("s2e1", from(ep(1, 3, seasonId = "old"), NEXT))
        }

    @Test
    fun `a request that failed isn't taken for the end of a season`() =
        runTest {
            lists -= "s1"
            assertEquals(none, from(ep(1, 1), NEXT))
            assertEquals("nor for an empty one before", none, from(ep(2, 1), PREVIOUS))
            seasons = null
            assertEquals(none, from(ep(2, 2), NEXT))
        }

    @Test
    fun `an episode its season doesn't list has no place to go on from`() = runTest { assertEquals(none, from(ep(1, 7), NEXT)) }

    @Test
    fun `a film has nothing either side`() = runTest { assertNull(from(BaseItemDto(id = "f", name = "f", type = ItemType.MOVIE), NEXT)) }
}
