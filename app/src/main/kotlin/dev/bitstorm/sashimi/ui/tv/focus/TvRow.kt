package dev.bitstorm.sashimi.ui.tv.focus

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.bitstorm.sashimi.ui.tv.TvMargins

private const val PIVOT = 0.3f

/**
 * Holds the focused card at the same place on screen, 30% in, while the row
 * moves under it. Compose picks this by itself on a device that reports
 * Leanback; stating it covers the ones that don't.
 */
@OptIn(ExperimentalFoundationApi::class)
object TvBringIntoViewSpec : BringIntoViewSpec {
    override fun calculateScrollDistance(
        offset: Float,
        size: Float,
        containerSize: Float,
    ): Float {
        val pivot = containerSize * PIVOT
        // Something too big to start at the pivot is lined up with the far edge instead.
        val start = if (size <= containerSize && containerSize - pivot < size) containerSize - size else pivot
        return offset - start
    }
}

/** A row that takes focus back at the card it was left on. Give items stable keys, or a reload loses the place. */
@Composable
fun TvRow(
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(horizontal = TvMargins.Side),
    spacing: Dp = 20.dp,
    content: LazyListScope.() -> Unit,
) = LazyRow(
    modifier = modifier.focusRestorer(),
    state = state,
    contentPadding = contentPadding,
    horizontalArrangement = Arrangement.spacedBy(spacing),
    verticalAlignment = Alignment.Top,
    content = content,
)
