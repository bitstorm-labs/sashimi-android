package dev.bitstorm.sashimi.ui.library

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import dev.bitstorm.sashimi.HeldServer
import dev.bitstorm.sashimi.core.browse.LibraryGrouping
import dev.bitstorm.sashimi.core.browse.LibraryGroups
import dev.bitstorm.sashimi.core.browse.LibraryLook
import dev.bitstorm.sashimi.core.browse.LibraryPictureSize
import dev.bitstorm.sashimi.core.browse.LibraryScroll
import dev.bitstorm.sashimi.core.browse.LibraryViewMode
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.model.UserItemDataDto
import dev.bitstorm.sashimi.ui.components.LibraryCell
import dev.bitstorm.sashimi.ui.components.LibraryGroupGrid
import dev.bitstorm.sashimi.ui.components.PosterCells
import dev.bitstorm.sashimi.ui.components.gridMetrics
import dev.bitstorm.sashimi.ui.theme.SashimiBackground
import dev.bitstorm.sashimi.ui.theme.SashimiTheme
import dev.bitstorm.sashimi.ui.util.ImageUrlBuilder
import dev.bitstorm.sashimi.ui.util.LocalImageUrls
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** A library's layouts on the phone and tablet. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LibraryLayoutTest {
    @get:Rule
    val compose = createComposeRule()

    private val server = HeldServer()
    private var look by mutableStateOf(LibraryLook())

    private val lowWater =
        BaseItemDto(
            id = "low",
            name = "Low Water",
            type = ItemType.MOVIE,
            productionYear = 2016,
            runTimeTicks = 116 * 600_000_000L,
            communityRating = 7.94,
            overview = "A lighthouse keeper finds that the tide has stopped coming in, and that nobody else has noticed.",
            userData = UserItemDataDto(played = true),
        )
    private val bare = BaseItemDto(id = "bare", name = "The Paper Orchard", type = ItemType.MOVIE)

    private fun show() =
        compose.setContent {
            val images = ImageUrlBuilder { server.client }
            SashimiTheme {
                CompositionLocalProvider(LocalImageUrls provides images) {
                    Box(Modifier.fillMaxSize().background(SashimiBackground)) {
                        PosterCells(
                            (0..11).map { (if (it % 3 == 1) bare else lowWater).copy(id = "$it") },
                            key = { it.id },
                            isCompact = true,
                            metrics = { libraryColumns(look, it, isCompact = true) },
                            rowSpacing = if (look.mode.isRows) 0.dp else 16.dp,
                        ) { item, width -> LibraryCell(item, width, look.mode, "Movies") }
                    }
                }
            }
        }

    private fun columns(
        width: Int,
        isCompact: Boolean,
        mode: LibraryViewMode,
    ) = LibraryPictureSize.entries.map { libraryColumns(LibraryLook(mode, it), width.dp, isCompact).columns }

    @Test
    fun `each size has its own columns, and one cover never fills a screen`() {
        assertEquals("small phone", listOf(3, 2, 2), columns(300, true, LibraryViewMode.POSTER))
        assertEquals("phone", listOf(4, 3, 2), columns(430, true, LibraryViewMode.POSTER))
        assertEquals("phone, 16:9", listOf(3, 2, 1), columns(411, true, LibraryViewMode.THUMBNAILS))
        assertEquals("tablet", listOf(8, 6, 4), columns(1280, false, LibraryViewMode.POSTER))
        assertEquals("rows", listOf(1, 1, 1), columns(1280, false, LibraryViewMode.LIST))
        assertEquals("as before", gridMetrics(411.dp, true), libraryColumns(LibraryLook(), 411.dp, true))
        val narrow = { size: LibraryPictureSize -> libraryColumns(LibraryLook(size = size), 300.dp, true).columns }
        assertEquals(listOf(LibraryPictureSize.SMALL, LibraryPictureSize.MEDIUM), sizesFor(narrow))
    }

    @Test
    fun `the facts leave out what a title doesn't have, and are read out in words`() {
        val resources = ApplicationProvider.getApplicationContext<Context>().resources
        val facts = LibraryFacts(lowWater, showsRating = true, resources)
        assertEquals("2016 · 1h 56m · 7.9", facts.shown)
        assertEquals("2016, 1 hour 56 minutes, rated 7.9", facts.spoken)
        assertEquals("2016 · 1h 56m", LibraryFacts(lowWater, showsRating = false, resources).shown)
        assertEquals("", LibraryFacts(bare, showsRating = true, resources).shown)
    }

    @Test
    fun `a size is offered for pictures only, and what is chosen is ticked`() {
        look = LibraryLook(LibraryViewMode.THUMBNAILS)
        compose.setContent { SashimiTheme { ViewMenu(look, LibraryPictureSize.entries) { look = it } } }

        fun open() = compose.onNodeWithContentDescription("View").performClick()
        open()
        compose.onNodeWithText("Thumbnails").assertIsSelected()
        compose.onNodeWithText("Medium").assertIsSelected()
        compose.onNodeWithText("Large").performClick()
        assertEquals(LibraryLook(LibraryViewMode.THUMBNAILS, LibraryPictureSize.LARGE), look)
        open()
        compose.onNodeWithText("Info List").performClick()
        open()
        compose.onNodeWithText("Info List").assertIsSelected()
        compose.onNodeWithText("Large").assertDoesNotExist()
        compose.onNodeWithText("Sideways").assertDoesNotExist()
        compose.onNodeWithText("Poster").performClick()
        assertEquals("the size is still there", LibraryLook(LibraryViewMode.POSTER, LibraryPictureSize.LARGE), look)
        open()
        compose.onNodeWithText("Up and Down").assertIsSelected()
        compose.onNodeWithText("Sideways").performClick()
        assertEquals(LibraryLook(LibraryViewMode.POSTER, LibraryPictureSize.LARGE, scroll = LibraryScroll.SIDEWAYS), look)
        open()
        compose.onNodeWithText("Sideways").assertIsSelected()
    }

    @Test
    fun `a YouTube channel is round as a poster only`() {
        val images = ImageUrlBuilder { server.client }
        compose.setContent {
            CompositionLocalProvider(LocalImageUrls provides images) { LibraryCell(lowWater, 160.dp, look.mode, "YouTube") }
        }
        // A round picture has no room for the rating.
        compose.onNodeWithText("7.9").assertDoesNotExist()
        look = LibraryLook(LibraryViewMode.THUMBNAILS)
        compose.onNodeWithText("7.9").assertExists()
    }

    @Test
    fun `a group is a button with its name and how many titles it has`() {
        val opened = mutableListOf<String>()
        val films = (0..11).map { lowWater.copy(id = "$it", productionYear = 2025 - it * 3) }
        look = LibraryLook(grouping = LibraryGrouping.DECADE)
        compose.setContent {
            val images = ImageUrlBuilder { server.client }
            SashimiTheme {
                CompositionLocalProvider(LocalImageUrls provides images) {
                    Box(Modifier.fillMaxSize().background(SashimiBackground)) {
                        val groups = LibraryGroups.of(films, look.grouping)
                        LibraryGroupGrid(groups, look, isCompact = true, rememberLazyGridState(), onOpen = { opened += it.name })
                    }
                }
            }
        }
        for (mode in LibraryViewMode.entries) {
            look = look.copy(mode = mode)
            compose.waitForIdle()
            screenshot("phone-library-groups-${mode.wire}")
            val group = compose.onNodeWithText("2010s")
            assertEquals(listOf("2010s", "4 titles"), group.fetchSemanticsNode().config[SemanticsProperties.Text].map { it.text })
            group.performClick()
        }
        assertEquals(List(4) { "2010s" }, opened)
    }

    @Test
    fun screenshots() {
        show()
        for (mode in LibraryViewMode.entries) {
            look = LibraryLook(mode)
            compose.waitForIdle()
            screenshot("phone-library-${mode.wire}")
        }
    }

    private fun screenshot(name: String) =
        File("build/tv-screenshots/$name.png").apply { parentFile?.mkdirs() }.outputStream().use {
            compose
                .onRoot()
                .captureToImage()
                .asAndroidBitmap()
                .compress(Bitmap.CompressFormat.PNG, 100, it)
        }
}
