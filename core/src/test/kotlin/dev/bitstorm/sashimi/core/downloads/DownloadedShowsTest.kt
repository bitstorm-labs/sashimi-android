package dev.bitstorm.sashimi.core.downloads

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import dev.bitstorm.sashimi.core.model.EpisodeLetters
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.session.PrefsDownloadFoldStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DownloadedShowsTest {
    private fun episode(
        season: Int?,
        number: Int?,
        show: String? = "Low Water",
        server: String = "one",
        showId: String? = show?.let { "id of $it" },
    ) = DownloadedItemEntity(
        serverId = server,
        itemId = "$show-$season-$number",
        name = "Part $number",
        seriesName = show,
        seriesId = showId,
        seasonNumber = season,
        episodeNumber = number,
        itemType = ItemType.EPISODE.wireName,
        status = DownloadStatus.COMPLETED.wireName,
        totalBytes = 1_500_000_000,
    )

    private val film =
        DownloadedItemEntity(
            itemId = "film",
            name = "The Paper Orchard",
            itemType = ItemType.MOVIE.wireName,
            status = DownloadStatus.COMPLETED.wireName,
            serverId = "one",
        )

    // What the screen says of a group, as far as these rows need it: the app's own tests read its words.
    private fun DownloadedGroup.title() =
        when (this) {
            is DownloadedShow -> title
            is DownloadedSeason -> number?.let { if (it == 0) "Specials" else "Season $it" } ?: "Other Episodes"
        }

    private fun DownloadedGroup.summary(): String {
        val count = if (episodes.size == 1) "1 episode" else "${episodes.size} episodes"
        return "$count · ${DownloadProgress.formatBytes(totalBytes)}"
    }

    private fun app() = ApplicationProvider.getApplicationContext<Application>()

    private fun folds() = DownloadFolds(PrefsDownloadFoldStore(app()))

    /** The rows as they are read, a folded one with a plus. */
    private fun List<DownloadedLine>.shown() =
        map { line ->
            when (line) {
                is DownloadedLine.Single -> line.item.name
                is DownloadedLine.Show -> (if (line.isFolded) "+ " else "- ") + line.show.title + ", " + line.show.summary()
                is DownloadedLine.Season -> (if (line.isFolded) "  + " else "  - ") + line.season.title() + ", " + line.season.summary()
                is DownloadedLine.Episode -> (if (line.isInSeason) "    " else "  ") + line.title(EpisodeLetters.ENGLISH)
            }
        }

    private fun lines(
        items: List<DownloadedItemEntity>,
        folds: DownloadFolds = folds(),
    ) = DownloadedShows.lines(items, folds.folded.value)

    private fun DownloadFolds.tap(
        items: List<DownloadedItemEntity>,
        title: String,
        server: String = "one",
    ) {
        val groups =
            lines(items, this).mapNotNull { line ->
                when (line) {
                    is DownloadedLine.Show -> line.show
                    is DownloadedLine.Season -> line.season
                    else -> null
                }
            }
        toggle(groups.first { it.title() == title && it.episodes.first().serverId == server })
    }

    @Test
    fun `seasons come in order, then specials, then episodes without a season, all unfolded`() {
        val items = listOf(episode(null, 4), episode(0, 1), episode(2, 1), episode(10, 1), film, episode(1, 2), episode(1, 1))
        assertEquals(
            listOf(
                "- Low Water, 6 episodes · 9.0 GB",
                "  - Season 1, 2 episodes · 3.0 GB",
                "    S1 E1 · Part 1",
                "    S1 E2 · Part 2",
                "  - Season 2, 1 episode · 1.5 GB",
                "    S2 E1 · Part 1",
                "  - Season 10, 1 episode · 1.5 GB",
                "    S10 E1 · Part 1",
                "  - Specials, 1 episode · 1.5 GB",
                "    S0 E1 · Part 1",
                "  - Other Episodes, 1 episode · 1.5 GB",
                "    Part 4",
                "The Paper Orchard",
            ),
            lines(items).shown(),
        )
    }

    @Test
    fun `one season needs no row of its own, and an episode of no show stays by itself`() {
        val items = listOf(film, episode(3, 1), episode(null, 1, show = null))
        assertEquals(listOf("The Paper Orchard", "- Low Water, 1 episode · 1.5 GB", "  S3 E1 · Part 1", "Part 1"), lines(items).shown())
        assertEquals("specials only", 2, lines(listOf(episode(0, 1))).size)
    }

    @Test
    fun `what is folded is still folded after a restart, and a finished episode only adds to the count`() {
        val items = listOf(episode(1, 1), episode(2, 1), episode(1, 1, "Glass Harbour"))
        folds().tap(items, "Season 1")
        folds().tap(items, "Glass Harbour")

        val after = listOf(episode(1, 2), episode(3, 1)) + items
        assertEquals(
            listOf(
                "- Low Water, 4 episodes · 6.0 GB",
                "  + Season 1, 2 episodes · 3.0 GB",
                "  - Season 2, 1 episode · 1.5 GB",
                "    S2 E1 · Part 1",
                "  - Season 3, 1 episode · 1.5 GB",
                "    S3 E1 · Part 1",
                "+ Glass Harbour, 1 episode · 1.5 GB",
            ),
            lines(after).shown(),
        )
        folds().tap(after, "Season 1")
        folds().tap(after, "Glass Harbour")
        assertEquals("tapped again", emptySet<String>(), folds().folded.value)
    }

    @Test
    fun `an unfolded show brings back its seasons as they were`() {
        val items = listOf(episode(1, 1), episode(2, 1))
        val folds = folds()
        folds.tap(items, "Season 2")
        val before = lines(items, folds)
        folds.tap(items, "Low Water")
        assertEquals(listOf("+ Low Water, 2 episodes · 3.0 GB"), lines(items, folds).shown())
        folds.tap(items, "Low Water")
        assertEquals(before, lines(items, folds))
    }

    @Test
    fun `the last season left shows its episodes, though it was folded`() {
        val items = listOf(episode(1, 1), episode(2, 1))
        folds().tap(items, "Season 1")
        assertEquals(listOf("- Low Water, 1 episode · 1.5 GB", "  S1 E1 · Part 1"), lines(items.take(1)).shown())
        assertEquals("  + Season 1, 1 episode · 1.5 GB", lines(items).shown()[1])
    }

    @Test
    fun `the same show from two servers is two groups, each folded by itself`() {
        val items = listOf(episode(1, 1), episode(1, 1, server = "two"), episode(1, 1, "Glass Harbour"))
        folds().tap(items, "Low Water", server = "two")
        val shows = lines(items).filterIsInstance<DownloadedLine.Show>()
        assertEquals(listOf("one", "two", "one"), shows.map { it.show.serverId })
        assertEquals(listOf(false, true, false), shows.map { it.isFolded })
        assertEquals("only those two need their server's name", listOf(true, true, false), shows.map { it.isAmbiguous })
        assertNotEquals(shows[0].show.key, shows[1].show.key)
        val namesakes = lines(listOf(episode(1, 1), episode(1, 1).copy(itemId = "other", seriesId = "another show")))
        assertEquals("a server's name can't tell its own shows apart", 0, namesakes.count { it is DownloadedLine.Show && it.isAmbiguous })
    }

    @Test
    fun `a show saved without its id stays folded when its first episode goes`() {
        val items = listOf(episode(1, 1, showId = null), episode(1, 2, showId = null))
        folds().tap(items, "Low Water")
        assertEquals(listOf("+ Low Water, 1 episode · 1.5 GB"), lines(items.drop(1)).shown())
    }
}
