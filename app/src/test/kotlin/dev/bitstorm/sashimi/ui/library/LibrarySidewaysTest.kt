package dev.bitstorm.sashimi.ui.library

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import dev.bitstorm.sashimi.HeldServer
import dev.bitstorm.sashimi.core.browse.AlphabetIndex
import dev.bitstorm.sashimi.core.browse.AlphabetStripLayout
import dev.bitstorm.sashimi.core.browse.LibraryGroup
import dev.bitstorm.sashimi.core.browse.LibraryKey
import dev.bitstorm.sashimi.core.browse.LibraryLook
import dev.bitstorm.sashimi.core.browse.LibraryLookStore
import dev.bitstorm.sashimi.core.browse.LibraryPictureSize
import dev.bitstorm.sashimi.core.browse.LibraryScroll
import dev.bitstorm.sashimi.core.browse.LibrarySortPersistence
import dev.bitstorm.sashimi.core.browse.LibrarySortStore
import dev.bitstorm.sashimi.core.browse.LibraryViewMode
import dev.bitstorm.sashimi.core.browse.SortDirection
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.shuffle.TvShuffleMode
import dev.bitstorm.sashimi.ui.components.LibraryGroupGrid
import dev.bitstorm.sashimi.ui.components.PosterGrid
import dev.bitstorm.sashimi.ui.theme.SashimiBackground
import dev.bitstorm.sashimi.ui.theme.SashimiTheme
import dev.bitstorm.sashimi.ui.util.ImageUrlBuilder
import dev.bitstorm.sashimi.ui.util.LocalImageUrls
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** A library that scrolls sideways, on the phone and tablet. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w1280dp-h1280dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LibrarySidewaysTest {
    @get:Rule
    val compose = createComposeRule()

    private val server = HeldServer()
    private var look by mutableStateOf(LibraryLook(scroll = LibraryScroll.SIDEWAYS))
    private var page by mutableStateOf(DpSize(411.dp, 650.dp))
    private var isCompact by mutableStateOf(true)
    private var fontScale by mutableStateOf(1f)
    private lateinit var grid: LazyGridState

    private val films = (0..199).map { BaseItemDto(id = "$it", name = "Film $it", type = ItemType.MOVIE, communityRating = 7.0) }

    /** What the grid has in the app: a phone upright and on its side, and a tablet both ways. */
    private val pages =
        listOf(
            DpSize(411.dp, 650.dp) to true,
            DpSize(320.dp, 480.dp) to true,
            DpSize(820.dp, 190.dp) to true,
            DpSize(800.dp, 1090.dp) to false,
            DpSize(1200.dp, 610.dp) to false,
        )

    private fun show(content: @Composable () -> Unit) =
        compose.setContent {
            val images = ImageUrlBuilder { server.client }
            SashimiTheme {
                CompositionLocalProvider(
                    LocalImageUrls provides images,
                    LocalDensity provides Density(LocalDensity.current.density, fontScale),
                ) {
                    Box(Modifier.size(page).background(SashimiBackground).testTag("page")) { content() }
                }
            }
        }

    private fun showFilms() =
        show {
            grid = rememberLazyGridState()
            PosterGrid(
                films,
                isCompact,
                onOpenDetail = { _, _ -> },
                state = grid,
                libraryName = "Movies",
                headerText = "200 items",
                footer = { Text("Try Again") },
                look = look,
            )
        }

    private fun scroller() = compose.onNode(hasScrollToIndexAction())

    private fun isSideways() = SemanticsProperties.HorizontalScrollAxisRange in scroller().fetchSemanticsNode().config

    @Test
    fun `whole pictures fill the height on every screen, at any size and font size`() {
        showFilms()
        val wrong = mutableListOf<String>()

        fun check(
            what: String,
            isRight: Boolean,
        ) {
            if (!isRight) wrong += what
        }
        for ((size, compact) in pages) {
            for (scale in listOf(1f, 1.5f, 2f)) {
                for (mode in listOf(LibraryViewMode.POSTER, LibraryViewMode.THUMBNAILS)) {
                    for (picture in LibraryPictureSize.entries) {
                        page = size
                        isCompact = compact
                        fontScale = scale
                        look = LibraryLook(mode, picture, scroll = LibraryScroll.SIDEWAYS)
                        compose.waitForIdle()
                        val case = "$size, font $scale, $mode, $picture"
                        val shown = grid.layoutInfo.visibleItemsInfo
                        val rows = shown.maxOf { it.row } + 1
                        val cards = (0 until rows).map { compose.onNodeWithText("Film $it").getUnclippedBoundsInRoot() }
                        cards.zipWithNext { a, b -> check("$case: one over the other", b.top >= a.bottom) }
                        check("$case: cut off at ${cards.last().bottom}", cards.last().bottom <= size.height - 15.dp)
                        check("$case: empty below ${cards.last().bottom}", cards.last().bottom >= size.height - 30.dp)
                        // A card too tall for its row loses its title's height, not its own.
                        val title = mutableListOf<TextLayoutResult>()
                        compose
                            .onNodeWithText(
                                "Film ${rows - 1}",
                                useUnmergedTree = true,
                            ).performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
                                it(title)
                            }
                        check(
                            "$case: the title is cut to ${title.single().size.height} of ${title.single().multiParagraph.height}",
                            title.single().size.height >= title.single().multiParagraph.height,
                        )
                        val width = cards.first().let { it.right - it.left }
                        check("$case: wider than the screen: $width", width <= size.width - 31.dp)
                        check("$case: starts at ${cards.first().left}", cards.first().left in 15.dp..17.dp)
                    }
                }
            }
        }
        assertEquals("", wrong.joinToString("\n"))
    }

    @Test
    fun `the pictures are about as big as they are up and down`() {
        val line = 28.dp
        for ((size, compact) in pages.filter { (size, _) -> size.height > 400.dp }) {
            for (picture in LibraryPictureSize.entries) {
                val chosen = LibraryLook(size = picture)
                val down = libraryColumns(chosen, size.width, compact).cardWidth
                val sideways = sidewaysRows(chosen, size, compact, count = 16.dp, title = line).cardWidth
                assertTrue("$size, $picture: $down and $sideways", sideways / down in 0.7f..1.45f)
            }
        }
        val smallToLarge =
            LibraryPictureSize.entries.map { sidewaysRows(LibraryLook(size = it), DpSize(411.dp, 650.dp), true, 16.dp, line).columns }
        assertEquals("a phone has as few sizes as up and down", listOf(3, 2, 2), smallToLarge)
        // Before the page has been measured.
        assertEquals(1, sidewaysRows(LibraryLook(), DpSize.Zero, true, 16.dp, line).columns)
    }

    @Test
    fun `it scrolls sideways to the last title and the notice, and the count stays`() {
        showFilms()
        assertTrue(isSideways())
        scroller().performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertTrue("scrolled to ${grid.firstVisibleItemIndex}", grid.firstVisibleItemIndex > 0)
        compose.onNodeWithText("200 items").assertIsDisplayed()
        scroller().performScrollToNode(hasText("Film 199"))
        compose.onNodeWithText("Film 199").assertIsDisplayed()
        scroller().performScrollToNode(hasText("Try Again"))
        compose.onNodeWithText("Try Again").assertIsDisplayed()
    }

    @Test
    fun `without the choice everything goes down as before, and so do rows`() {
        look = LibraryLook()
        showFilms()
        assertTrue("the default", !isSideways())
        assertEquals(
            "the count goes with the titles",
            0,
            grid.layoutInfo.visibleItemsInfo
                .first { it.key == "0" }
                .index - 1,
        )
        for (mode in LibraryViewMode.entries.filter { it.isRows }) {
            look = LibraryLook(mode, scroll = LibraryScroll.SIDEWAYS)
            compose.waitForIdle()
            assertTrue("$mode", !isSideways())
        }
    }

    @Test
    fun `groups go the same way`() {
        val groups = (1..30).map { LibraryGroup("Genre $it", films.take(it)) }
        show { LibraryGroupGrid(groups, look, isCompact, rememberLazyGridState().also { grid = it }, onOpen = {}) }
        assertTrue(isSideways())
        val rows = grid.layoutInfo.visibleItemsInfo.maxOf { it.row } + 1
        assertEquals(
            "fills the height",
            page.height.value - 16,
            compose
                .onNodeWithText("Genre $rows")
                .getUnclippedBoundsInRoot()
                .bottom.value,
            2f,
        )
        screenshot("sideways-groups")
    }

    @Test
    fun `a letter goes to its first title, whichever way the library scrolls`() {
        val names = ('a'..'z').flatMap { letter -> (1..(10 + letter.code % 4)).map { "$letter%02d".format(it) } }
        server.answer = { request ->
            val url = request.url
            val bound = url.queryParameter("NameLessThan")
            if (url.encodedPath == "/Genres") {
                """{"Items":[],"TotalRecordCount":0}"""
            } else if (bound != null) {
                """{"Items":[],"TotalRecordCount":${names.count { it < bound }}}"""
            } else {
                val start = url.queryParameter("StartIndex")?.toInt() ?: 0
                names
                    .drop(start)
                    .take(url.queryParameter("Limit")?.toInt() ?: 100)
                    .joinToString(prefix = """{"Items":[""", postfix = """],"TotalRecordCount":${names.size}}""") {
                        """{"Id":"$it","Name":"$it","SortName":"$it","Type":"Movie"}"""
                    }
            }
        }
        val vm =
            LibraryBrowseViewModel(
                server.client,
                LibraryKey("server", "films"),
                "movies",
                sortStore = LibrarySortStore(NoSavedSort),
                lookStore = LibraryLookStore(SavedLooks()),
                tvShuffleMode = { TvShuffleMode.entries.first() },
            )
        page = DpSize(411.dp, 860.dp)
        show { LibraryBrowseScreen("films", "Movies", "movies", isCompact = true, onBack = {}, onOpenDetail = { _, _ -> }, vm = vm) }
        for (scroll in LibraryScroll.entries) {
            compose.runOnUiThread { vm.setLook(LibraryLook(scroll = scroll)) }
            compose.waitUntil(20_000) { !vm.state.value.isLoading && compose.onAllNodesWithText("a01").fetchSemanticsNodes().isNotEmpty() }
            assertEquals(scroll == LibraryScroll.SIDEWAYS, isSideways())
            screenshot("library-${scroll.wire}")
            val edge = scroller().getUnclippedBoundsInRoot()
            scroller().performTouchInput {
                if (scroll ==
                    LibraryScroll.SIDEWAYS
                ) {
                    swipeLeft(durationMillis = 60)
                } else {
                    swipeUp(durationMillis = 60)
                }
            }
            compose.waitForIdle()

            val strip = compose.onNodeWithContentDescription("Alphabet index")
            val height =
                strip
                    .fetchSemanticsNode()
                    .size.height
                    .toFloat()
            val layout = AlphabetStripLayout.of(height, AlphabetIndex.letters(SortDirection.ASCENDING), 14f)
            if (scroll == LibraryScroll.SIDEWAYS) {
                // At the edge of the screen, where the letters lie over the covers.
                for (part in listOf(0.1f, 0.5f, 0.9f)) {
                    val before = firstShown(names)
                    scroller().performTouchInput { click(Offset(width - 10f, height * part)) }
                    compose.waitForIdle()
                    assertEquals("a touch at the edge picks no letter", before, firstShown(names))
                    scroller().performTouchInput { swipe(Offset(width - 10f, height * part), Offset(width - 200f, height * part), 400) }
                    compose.waitForIdle()
                    val gone = firstShown(names) - before
                    assertTrue("a flick at the edge scrolls: from $before by $gone", gone in 2..20)
                }
            }
            // While the titles are still moving, which is when the letters appear.
            compose.mainClock.autoAdvance = false
            scroller().performTouchInput {
                if (scroll ==
                    LibraryScroll.SIDEWAYS
                ) {
                    swipeLeft(durationMillis = 60)
                } else {
                    swipeUp(durationMillis = 60)
                }
            }
            compose.mainClock.advanceTimeBy(200)
            val passing = firstShown(names)
            compose.mainClock.advanceTimeBy(100)
            assertTrue("$scroll: the titles are still moving", firstShown(names) != passing)
            val touched = height * 5 / 24
            strip.performTouchInput { down(center.copy(y = height / 24)) }
            compose.mainClock.advanceTimeBy(50)
            strip.performTouchInput { moveTo(center.copy(y = touched)) }
            compose.mainClock.advanceTimeBy(50)
            strip.performTouchInput { up() }
            compose.mainClock.autoAdvance = true
            compose.waitForIdle()
            val picked = compose.onNodeWithText("${layout.letterAt(touched).lowercaseChar()}01").getUnclippedBoundsInRoot()
            val at = if (scroll == LibraryScroll.SIDEWAYS) picked.left - edge.left else picked.top - edge.top
            assertEquals("$scroll: a letter picked while the titles move", 16f, at.value, 1f)

            strip.performTouchInput { down(center.copy(y = height / 24)) }
            for (step in 2..18) {
                val y = height * step / 24
                strip.performTouchInput { moveTo(center.copy(y = y)) }
                compose.waitForIdle()
                val first = "${layout.letterAt(y).lowercaseChar()}01"
                val card = compose.onNodeWithText(first).getUnclippedBoundsInRoot()
                val from = if (scroll == LibraryScroll.SIDEWAYS) card.left - edge.left else card.top - edge.top
                assertEquals("$scroll, $first", 16f, from.value, 1f)
            }
            strip.performTouchInput { up() }
            scroller().performScrollToNode(hasText("a01"))
        }
    }

    private fun firstShown(names: List<String>) =
        names.indexOfFirst { name ->
            compose.onAllNodesWithText(name).fetchSemanticsNodes().any { it.boundsInRoot.width > 0 && it.boundsInRoot.left >= 0 }
        }

    @Test
    fun screenshots() {
        showFilms()
        pages.forEachIndexed { i, (size, compact) ->
            page = size
            isCompact = compact
            for (mode in listOf(LibraryViewMode.POSTER, LibraryViewMode.THUMBNAILS)) {
                look = LibraryLook(mode, scroll = LibraryScroll.SIDEWAYS)
                compose.waitForIdle()
                screenshot("sideways-$i-${mode.wire}")
            }
        }
    }

    private object NoSavedSort : LibrarySortPersistence {
        override fun load(key: String): String? = null

        override fun save(
            key: String,
            value: String,
        ) = Unit
    }

    private fun screenshot(name: String) =
        File("build/tv-screenshots/$name.png").apply { parentFile?.mkdirs() }.outputStream().use {
            compose
                .onNodeWithTag("page")
                .captureToImage()
                .asAndroidBitmap()
                .compress(Bitmap.CompressFormat.PNG, 100, it)
        }
}
