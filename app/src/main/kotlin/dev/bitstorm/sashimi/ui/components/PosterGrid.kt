package dev.bitstorm.sashimi.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.core.browse.LibraryGroup
import dev.bitstorm.sashimi.core.browse.LibraryLook
import dev.bitstorm.sashimi.core.browse.LibraryViewMode
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.YouTubeLibrary
import dev.bitstorm.sashimi.ui.library.LibraryGroupRow
import dev.bitstorm.sashimi.ui.library.LibraryGroupTile
import dev.bitstorm.sashimi.ui.library.LibraryRow
import dev.bitstorm.sashimi.ui.library.libraryColumns
import dev.bitstorm.sashimi.ui.library.rememberLineHeights
import dev.bitstorm.sashimi.ui.library.sidewaysRows
import dev.bitstorm.sashimi.ui.theme.SashimiTextTertiary

/** The line that says how many titles there are. */
internal val COUNT_SIZE = 12.sp

/**
 * Adaptive poster grid shared by the library browse, search, and See All
 * screens. Column count comes from [gridMetrics] (identical to the Swift
 * gridMetrics) so covers fill their column; an optional [headerText] (count
 * line) spans the full width.
 */
@Composable
fun PosterGrid(
    items: List<BaseItemDto>,
    isCompact: Boolean,
    onOpenDetail: (itemId: String, libraryName: String?) -> Unit,
    modifier: Modifier = Modifier,
    /** Hoisted when the caller scrolls the grid itself (the library's alphabet index). */
    state: LazyGridState = rememberLazyGridState(),
    libraryName: String? = null,
    headerText: String? = null,
    badgeCounts: Map<String, Int> = emptyMap(),
    /** After a long-press action on that card, so the host can refresh just it. */
    onItemAction: (BaseItemDto) -> Unit = {},
    /** A full-width section after the items (Search's "Not in your library" row). */
    footer: (@Composable () -> Unit)? = null,
    look: LibraryLook = LibraryLook(),
) = PosterCells(
    items,
    key = { it.id },
    isCompact,
    modifier,
    state,
    headerText,
    footer,
    metrics = { libraryColumns(look, it, isCompact) },
    sideways = sideways(look, isCompact, hasCount = headerText != null, hasTitles = true, YouTubeLibrary.matches(libraryName)),
    rowSpacing = if (look.mode.isRows) 0.dp else 16.dp,
) { item, width ->
    ContextMenuBox(
        item = item,
        onClick = { onOpenDetail(item.id, libraryName) },
        onAction = { onItemAction(item) },
    ) {
        LibraryCell(item, width, look.mode, libraryName, badgeCounts[item.seriesId ?: item.id])
    }
}

/** A library's groups, laid out as its titles would be. */
@Composable
internal fun LibraryGroupGrid(
    groups: List<LibraryGroup>,
    look: LibraryLook,
    isCompact: Boolean,
    state: LazyGridState,
    onOpen: (LibraryGroup) -> Unit,
    footer: (@Composable () -> Unit)? = null,
) = PosterCells(
    groups,
    key = { it.name },
    isCompact,
    state = state,
    footer = footer,
    metrics = { libraryColumns(look, it, isCompact) },
    sideways = sideways(look, isCompact, hasCount = false, hasTitles = false),
    rowSpacing = if (look.mode.isRows) 0.dp else 16.dp,
) { group, width ->
    Box(Modifier.clickable { onOpen(group) }) {
        if (look.mode.isRows) {
            LibraryGroupRow(group, isDetailed = look.mode == LibraryViewMode.INFO_LIST)
        } else {
            LibraryGroupTile(group, width, isWide = look.mode == LibraryViewMode.THUMBNAILS)
        }
    }
}

@Composable
internal fun LibraryCell(
    item: BaseItemDto,
    width: Dp,
    mode: LibraryViewMode,
    libraryName: String?,
    badgeCount: Int? = null,
) {
    // Per card, so a media path can say YouTube too, as on the detail
    // page; only inside a library (not Search), see gridCardMatches.
    val isChannel = YouTubeLibrary.gridCardMatches(libraryName, item.path)
    if (mode.isRows) {
        LibraryRow(item, isDetailed = mode == LibraryViewMode.INFO_LIST, isCircular = isChannel)
    } else {
        val isWide = mode == LibraryViewMode.THUMBNAILS
        PosterCard(
            item = item,
            width = width,
            libraryName = libraryName,
            isCircular = isChannel && !isWide,
            isWide = isWide,
            badgeCount = badgeCount,
        )
    }
}

/** Rows and picture width in a page of a given size, or null for a [look] that scrolls down. */
@Composable
internal fun sideways(
    look: LibraryLook,
    isCompact: Boolean,
    hasCount: Boolean,
    hasTitles: Boolean,
    isRound: Boolean = false,
): ((DpSize) -> GridMetrics)? {
    if (!look.isSideways) return null
    val lines = rememberLineHeights()
    return { sidewaysRows(look, it, isCompact, lines.count.takeIf { hasCount }, lines.title.takeIf { hasTitles }, isRound) }
}

/** The grid itself, whatever its cells hold. */
@Composable
internal fun <T> PosterCells(
    items: List<T>,
    key: (T) -> String,
    isCompact: Boolean,
    modifier: Modifier = Modifier,
    state: LazyGridState = rememberLazyGridState(),
    headerText: String? = null,
    footer: (@Composable () -> Unit)? = null,
    metrics: (width: Dp) -> GridMetrics = { gridMetrics(it, isCompact) },
    /** Scrolls sideways when there is one. The [headerText] then stays above the grid and isn't one of its items. */
    sideways: ((page: DpSize) -> GridMetrics)? = null,
    rowSpacing: Dp = 16.dp,
    cell: @Composable (item: T, width: Dp) -> Unit,
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        if (sideways != null) {
            val (rows, cardWidth) = sideways(DpSize(maxWidth, maxHeight))
            Column {
                if (headerText != null) CountLine(headerText, Modifier.padding(start = 16.dp, top = 16.dp))
                LazyHorizontalGrid(
                    rows = GridCells.Fixed(rows),
                    state = state,
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(items, key = key) { item -> Column { cell(item, cardWidth) } }
                    if (footer != null) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Box(Modifier.fillMaxHeight().widthIn(max = 360.dp), Alignment.Center) { footer() }
                        }
                    }
                }
            }
            return@BoxWithConstraints
        }
        val (columns, cardWidth) = metrics(maxWidth)
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            state = state,
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(rowSpacing),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (headerText != null) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    CountLine(headerText)
                }
            }
            items(items, key = key) { item -> Column { cell(item, cardWidth) } }
            if (footer != null) {
                item(span = { GridItemSpan(maxLineSpan) }) { footer() }
            }
        }
    }
}

@Composable
private fun CountLine(
    text: String,
    modifier: Modifier = Modifier,
) = Text(text, modifier, color = SashimiTextTertiary, fontSize = COUNT_SIZE, maxLines = 1)
