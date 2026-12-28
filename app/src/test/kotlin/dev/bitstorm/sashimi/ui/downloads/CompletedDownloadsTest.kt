package dev.bitstorm.sashimi.ui.downloads

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.bitstorm.sashimi.core.downloads.DownloadFoldStore
import dev.bitstorm.sashimi.core.downloads.DownloadFolds
import dev.bitstorm.sashimi.core.downloads.DownloadKey
import dev.bitstorm.sashimi.core.downloads.DownloadStatus
import dev.bitstorm.sashimi.core.downloads.DownloadedItemEntity
import dev.bitstorm.sashimi.core.downloads.DownloadedShows
import dev.bitstorm.sashimi.core.downloads.key
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.ui.theme.SashimiBackground
import dev.bitstorm.sashimi.ui.theme.SashimiTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** The finished downloads on the phone and tablet, folded and unfolded. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CompletedDownloadsTest {
    @get:Rule
    val compose = createComposeRule()

    private val folds =
        DownloadFolds(
            object : DownloadFoldStore {
                override fun load() = emptySet<String>()

                override fun save(folded: Set<String>) = Unit
            },
        )
    private val list = LazyListState()
    private var fontScale by mutableStateOf(1f)
    private var items by mutableStateOf(show("Low Water", 1..2, 1..3) + show("Glass Harbour", 1..1, 1..2))
    private var servers by mutableStateOf(listOf(server("one"), server("two")))
    private val deleted = mutableListOf<String>()
    private val played = mutableListOf<DownloadKey>()

    private fun show(
        name: String,
        seasons: IntRange,
        episodes: IntRange,
        server: String = "one",
    ) = seasons.flatMap { season ->
        episodes.map { number ->
            DownloadedItemEntity(
                serverId = server,
                itemId = "$name-$season-$number",
                name = "Part $number",
                seriesName = name,
                seriesId = name,
                seasonNumber = season,
                episodeNumber = number,
                itemType = ItemType.EPISODE.wireName,
                status = DownloadStatus.COMPLETED.wireName,
                totalBytes = 1_500_000_000,
            )
        }
    }

    private fun server(
        id: String,
        name: String = "Server $id",
        user: String = "maple",
    ) = ServerConfig(id, name, "https://$id.example", user, user)

    private fun setContent() =
        compose.setContent {
            val folded by folds.folded.collectAsState()
            SashimiTheme {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                    LazyColumn(
                        Modifier.fillMaxSize().background(SashimiBackground),
                        state = list,
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        completedDownloads(
                            lines = DownloadedShows.lines(items, folded),
                            servers = servers,
                            onFold = folds::toggle,
                            lowQuality = emptySet(),
                            onRedownload = null,
                            onPlay = { played += it.key },
                            onDelete = { deleted += it.itemId },
                            posterOf = { null },
                            showPosterOf = { null },
                        )
                    }
                }
            }
        }

    private fun row(title: String) = compose.onNodeWithText(title)

    private fun SemanticsNodeInteraction.isRead() =
        fetchSemanticsNode().config.let { it[SemanticsProperties.StateDescription] to it[SemanticsActions.OnClick].label }

    private fun top(title: String) = row(title).getUnclippedBoundsInRoot().top

    @Test
    fun `a tap folds a season or the whole show, and the row says which it is`() {
        setContent()
        row("Season 1").assertHeightIsAtLeast(48.dp)
        assertEquals("Unfolded" to "Fold", row("Season 1").isRead())
        row("Season 1").performClick()
        row("S1 E1 · Part 1").assertExists() // Glass Harbour's: it has one season, so no row for it.
        assertEquals("Folded" to "Unfold", row("Season 1").isRead())
        assertEquals(listOf("Season 1", "3 episodes · 4.5 GB"), row("Season 1").texts())
        row("S2 E1 · Part 1").assertExists()
        screenshot("phone-downloads-season-folded")

        row("Low Water").performClick()
        row("Season 2").assertDoesNotExist()
        row("S2 E1 · Part 1").assertDoesNotExist()
        assertEquals(listOf("Low Water", "6 episodes · 9.0 GB"), row("Low Water").texts())
        row("Low Water").performClick()
        assertEquals("as it was", "Folded" to "Unfold", row("Season 1").isRead())
    }

    @Test
    fun `a tap plays it, each server's own`() {
        val film = DownloadedItemEntity(serverId = "one", itemId = "7", name = "Tall Pines", status = DownloadStatus.COMPLETED.wireName)
        items = listOf(film, film.copy(serverId = "two", name = "Other Pines")) + show("Low Water", 1..1, 1..1)
        setContent()
        for (title in listOf("Tall Pines", "Other Pines", "S1 E1 · Part 1")) {
            assertEquals("Play", row(title).fetchSemanticsNode().config[SemanticsActions.OnClick].label)
            row(title).performClick()
        }
        assertEquals(listOf(DownloadKey("one", "7"), DownloadKey("two", "7"), DownloadKey("one", "Low Water-1-1")), played)
        assertEquals(emptyList<String>(), deleted)
    }

    @Test
    fun `an episode is deleted from its own row, and folding deletes nothing`() {
        items = show("Low Water", 1..1, 1..3)
        setContent()
        compose.onAllNodesWithContentDescription("Delete")[1].performClick()
        assertEquals(listOf("Low Water-1-2"), deleted)
        row("Low Water").performClick()
        compose.onAllNodesWithContentDescription("Delete").fetchSemanticsNodes().let { assertTrue(it.isEmpty()) }
        assertEquals(1, deleted.size)
    }

    @Test
    fun `the row that was tapped stays where it is`() {
        items = show("Low Water", 1..4, 1..12)
        setContent()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Season 3"))
        val before = top("Season 3")
        row("Season 3").performClick()
        assertEquals("folded", before, top("Season 3"))
        row("Season 4").assertExists()
        row("Season 3").performClick()
        assertEquals("unfolded", before, top("Season 3"))
    }

    @Test
    fun `an episode that finishes further up moves nothing, in a folded season or not`() {
        items = show("Low Water", 1..4, 2..12)
        setContent()
        row("Season 1").performClick()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Season 3"))
        val before = top("Season 3")
        val first = list.firstVisibleItemIndex
        for ((season, added) in listOf(1 to 0, 2 to 1)) {
            items = show("Low Water", season..season, 1..1) + items
            compose.waitForIdle()
            assertEquals("in season $season", before, top("Season 3"))
            assertEquals("rows added above", first + added, list.firstVisibleItemIndex)
        }
    }

    @Test
    fun `only shows with the same title name their server`() {
        items = show("Low Water", 1..1, 1..1) + show("Low Water", 1..1, 1..1, server = "two") + show("Glass Harbour", 1..1, 1..1)
        setContent()
        row("Server one").assertExists()
        row("Server two").performClick()
        assertEquals("Folded" to "Unfold", row("Server two").isRead())
        assertEquals("Unfolded" to "Fold", row("Server one").isRead())
        assertEquals(listOf("Glass Harbour", "1 episode · 1.5 GB"), row("Glass Harbour").texts())
        screenshot("phone-downloads-two-servers")
    }

    @Test
    fun `a server that was signed out of, or saved twice, still gets a line of its own`() {
        items = show("Low Water", 1..1, 1..1) + show("Low Water", 1..1, 1..1, server = "two")
        servers = listOf(server("two"))
        setContent()
        row("Server no longer saved").assertExists()
        row("Server two").assertExists()
        servers = listOf(server("one", "Fable House", "maple"), server("two", "Fable House", "rowan"))
        row("Fable House · maple").assertExists()
        row("Fable House · rowan").assertExists()
        servers = listOf(server("one", "Fable House"), server("two", "Fable House"))
        row("Fable House · maple · one.example").assertExists()
        row("Fable House · maple · two.example").assertExists()
    }

    @Test
    fun `very large text makes the rows taller and cuts nothing off`() {
        fontScale = 2f
        setContent()
        for (title in listOf("Low Water", "Season 1")) {
            val bounds = row(title).getUnclippedBoundsInRoot()
            val summary = compose.onNodeWithText(title, useUnmergedTree = true).getUnclippedBoundsInRoot()
            assertTrue("$title: the title is inside its row", summary.top >= bounds.top && summary.bottom <= bounds.bottom)
        }
        row("Season 1").assertHeightIsAtLeast(72.dp)
        screenshot("phone-downloads-large-text")
    }

    private fun SemanticsNodeInteraction.texts() = fetchSemanticsNode().config[SemanticsProperties.Text].map { it.text }

    private fun screenshot(name: String) =
        File("build/tv-screenshots/$name.png").apply { parentFile?.mkdirs() }.outputStream().use {
            compose
                .onRoot()
                .captureToImage()
                .asAndroidBitmap()
                .compress(Bitmap.CompressFormat.PNG, 100, it)
        }
}
