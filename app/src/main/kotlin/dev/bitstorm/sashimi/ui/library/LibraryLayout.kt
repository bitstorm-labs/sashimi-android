package dev.bitstorm.sashimi.ui.library

import android.content.res.Resources
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.ViewModule
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.browse.LibraryLook
import dev.bitstorm.sashimi.core.browse.LibraryPictureSize
import dev.bitstorm.sashimi.core.browse.LibraryViewMode
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.time.Ticks
import dev.bitstorm.sashimi.ui.components.CARD_TITLE_GAP
import dev.bitstorm.sashimi.ui.components.COUNT_SIZE
import dev.bitstorm.sashimi.ui.components.GridMetrics
import dev.bitstorm.sashimi.ui.components.MAX_TITLE_SIZE
import dev.bitstorm.sashimi.ui.components.MIN_TITLE_SIZE
import dev.bitstorm.sashimi.ui.components.gridMetrics
import dev.bitstorm.sashimi.ui.util.Formatting
import java.util.Locale
import kotlin.math.roundToInt

private val GridSpacing = 16.dp
private val MIN_PICTURE = 24.dp

/** Rows and pictures are whole pixels: without this a title could lose one. */
private val ROUNDING = 1.dp
private const val SMALLER = 1.35f
private const val LARGER = 0.7f

/** How many columns there are at [size], where a medium one has [medium]. */
internal fun columnsAt(
    size: LibraryPictureSize,
    medium: Int,
    /** A single cover would be taller than a phone's screen; a wide picture is fine. */
    atLeast: Int,
): Int =
    when (size) {
        LibraryPictureSize.SMALL -> (medium * SMALLER).roundToInt()
        LibraryPictureSize.MEDIUM -> medium
        LibraryPictureSize.LARGE -> (medium * LARGER).roundToInt()
    }.coerceAtLeast(atLeast)

/** The phone's and the tablet's columns for [look] in a page [width] wide. Medium posters are as everywhere else. */
internal fun libraryColumns(
    look: LibraryLook,
    width: Dp,
    isCompact: Boolean,
): GridMetrics {
    val isWide = look.mode == LibraryViewMode.THUMBNAILS
    val medium =
        if (isWide) gridMetrics(width, target = if (isCompact) 170.dp else 260.dp) else gridMetrics(width, isCompact)
    val columns =
        when {
            look.mode.isRows -> 1
            else -> columnsAt(look.size, medium.columns, atLeast = if (isWide) 1 else 2)
        }
    return GridMetrics(columns, (width - GridSpacing * 2 - GridSpacing * (columns - 1)) / columns)
}

/** The heights of a page's lines of text, which follow the font size the viewer has set. */
internal class LineHeights(
    /** How many titles there are, above the grid. */
    val count: Dp,
    /** Under a picture. */
    val title: Dp,
)

@Composable
internal fun rememberLineHeights(): LineHeights {
    val measurer = rememberTextMeasurer()
    val style = LocalTextStyle.current
    val density = LocalDensity.current
    return remember(measurer, style, density) {
        fun height(size: TextUnit) =
            with(density) {
                measurer
                    .measure("Ag", style.copy(fontSize = size))
                    .size.height
                    .toDp()
            }
        // With large fonts set, a line of small text can be taller than one of larger text.
        LineHeights(count = height(COUNT_SIZE), title = maxOf(height(MIN_TITLE_SIZE), height(MAX_TITLE_SIZE)) + CARD_TITLE_GAP + ROUNDING)
    }
}

/**
 * A grid that scrolls sideways and fills the height of [page]: its rows (as [GridMetrics.columns]) and the width of a
 * picture. As many rows as leave the pictures nearest to the size they have in a grid that scrolls down.
 */
internal fun sidewaysRows(
    look: LibraryLook,
    page: DpSize,
    isCompact: Boolean,
    /** The line above the grid, if there is one. */
    count: Dp?,
    /** The line under each picture, if there is one. */
    title: Dp?,
    isRound: Boolean = false,
): GridMetrics {
    val widest = page.width - GridSpacing * 2
    val room = page.height - GridSpacing * 2 - (count?.let { it + GridSpacing } ?: 0.dp)
    if (widest < MIN_PICTURE || room < MIN_PICTURE) return GridMetrics(1, MIN_PICTURE)
    val heightOfWidth =
        when {
            look.mode == LibraryViewMode.THUMBNAILS -> 9f / 16f
            isRound -> 1f
            else -> 3f / 2f
        }
    val line = title ?: 0.dp

    fun width(rows: Int): Dp = ((room - GridSpacing * (rows - 1)) / rows - line) / heightOfWidth
    val usual = libraryColumns(look, page.width, isCompact).cardWidth * heightOfWidth + line
    var rows = ((room + GridSpacing) / (usual + GridSpacing)).roundToInt().coerceAtLeast(1)
    // A picture wider than the screen could never be seen whole.
    while (width(rows) > widest) rows++
    return GridMetrics(rows, width(rows).coerceAtLeast(MIN_PICTURE))
}

/** The sizes worth offering: a small screen has no room for some to differ. */
internal fun sizesFor(columns: (LibraryPictureSize) -> Int): List<LibraryPictureSize> =
    LibraryPictureSize.entries.filter { it == LibraryPictureSize.MEDIUM || columns(it) != columns(LibraryPictureSize.MEDIUM) }

/** A title's year, runtime and rating, without what it doesn't have. */
internal class LibraryFacts(
    item: BaseItemDto,
    showsRating: Boolean,
    resources: Resources,
) {
    private val year = item.displayYear?.toString()
    private val runtime = item.runTimeTicks?.takeIf { it > 0 }
    private val rating = item.communityRating?.takeIf { showsRating && it > 0 }?.let { String.format(Locale.getDefault(), "%.1f", it) }

    /** "2016 · 1h 56m · 7.9" */
    val shown = listOfNotNull(year, runtime?.let { Formatting.runtime(it).resolve(resources) }, rating).joinToString(" · ")

    /** The same for a screen reader, which takes "56m" for metres. */
    val spoken =
        listOfNotNull(
            year,
            runtime?.let { Formatting.spoken(it / Ticks.PER_SECOND / 60 * 60).resolve(resources) },
            rating?.let { resources.getString(R.string.library_rated, it) },
        ).joinToString(", ")
}

internal val LibraryViewMode.icon: ImageVector
    get() =
        when (this) {
            LibraryViewMode.POSTER -> Icons.Filled.ViewModule
            LibraryViewMode.THUMBNAILS -> Icons.Filled.GridView
            LibraryViewMode.INFO_LIST -> Icons.AutoMirrored.Filled.ViewList
            LibraryViewMode.LIST -> Icons.AutoMirrored.Filled.List
        }
