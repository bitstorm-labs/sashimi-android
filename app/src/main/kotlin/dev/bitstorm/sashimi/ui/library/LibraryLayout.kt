package dev.bitstorm.sashimi.ui.library

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.ViewModule
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.bitstorm.sashimi.core.browse.LibraryLook
import dev.bitstorm.sashimi.core.browse.LibraryPictureSize
import dev.bitstorm.sashimi.core.browse.LibraryViewMode
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.time.Ticks
import dev.bitstorm.sashimi.ui.components.GridMetrics
import dev.bitstorm.sashimi.ui.components.gridMetrics
import dev.bitstorm.sashimi.ui.util.Formatting
import java.util.Locale
import kotlin.math.roundToInt

private val GridSpacing = 16.dp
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

/** The sizes worth offering: a small screen has no room for some to differ. */
internal fun sizesFor(columns: (LibraryPictureSize) -> Int): List<LibraryPictureSize> =
    LibraryPictureSize.entries.filter { it == LibraryPictureSize.MEDIUM || columns(it) != columns(LibraryPictureSize.MEDIUM) }

/** A title's year, runtime and rating, without what it doesn't have. */
internal class LibraryFacts(
    item: BaseItemDto,
    showsRating: Boolean,
) {
    private val year = item.displayYear?.toString()
    private val runtime = item.runTimeTicks?.takeIf { it > 0 }
    private val rating = item.communityRating?.takeIf { showsRating && it > 0 }?.let { String.format(Locale.US, "%.1f", it) }

    /** "2016 · 1h 56m · 7.9" */
    val shown = listOfNotNull(year, runtime?.let(Formatting::runtime), rating).joinToString(" · ")

    /** The same for a screen reader, which takes "56m" for metres. */
    val spoken =
        listOfNotNull(
            year,
            runtime?.let { Formatting.spoken(it / Ticks.PER_SECOND / 60 * 60) },
            rating?.let { "rated $it" },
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
