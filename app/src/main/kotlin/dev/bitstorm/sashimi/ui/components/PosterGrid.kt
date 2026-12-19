package dev.bitstorm.sashimi.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.YouTubeLibrary
import dev.bitstorm.sashimi.ui.theme.SashimiTextTertiary

/**
 * Adaptive poster grid shared by the library browse, search, and See All
 * screens. Column count comes from [gridMetrics] (identical to the Swift
 * gridMetrics) so covers fill their column; an optional [headerText] (count
 * line) spans the full width and an optional [caption] renders under each card.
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
    caption: ((BaseItemDto) -> String?)? = null,
    /** A full-width section after the items (Search's "Not in your library" row). */
    footer: (@Composable () -> Unit)? = null,
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val metrics = gridMetrics(maxWidth, isCompact)
        LazyVerticalGrid(
            columns = GridCells.Fixed(metrics.columns),
            state = state,
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (headerText != null) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(headerText, color = SashimiTextTertiary, fontSize = 12.sp)
                }
            }
            items(items, key = { it.id }) { item ->
                Column {
                    ContextMenuBox(
                        item = item,
                        onClick = { onOpenDetail(item.id, libraryName) },
                        onAction = { onItemAction(item) },
                    ) {
                        PosterCard(
                            item = item,
                            width = metrics.cardWidth,
                            libraryName = libraryName,
                            // Per card, so a media path can say YouTube too, as on the detail
                            // page; only inside a library (not Search), see gridCardMatches.
                            isCircular = YouTubeLibrary.gridCardMatches(libraryName, item.path),
                            badgeCount = badgeCounts[item.seriesId ?: item.id],
                        )
                    }
                    val captionText = caption?.invoke(item)
                    if (captionText != null) {
                        Text(
                            captionText,
                            color = SashimiTextTertiary,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp).width(metrics.cardWidth),
                        )
                    }
                }
            }
            if (footer != null) {
                item(span = { GridItemSpan(maxLineSpan) }) { footer() }
            }
        }
    }
}
