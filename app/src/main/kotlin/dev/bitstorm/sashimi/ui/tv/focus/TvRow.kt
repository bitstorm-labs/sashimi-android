package dev.bitstorm.sashimi.ui.tv.focus

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.bitstorm.sashimi.ui.tv.TvMargins
import kotlin.math.roundToInt

internal const val PIVOT = 0.3f
private const val CARDS_BEFORE_START = 3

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

/** Scrolls to the card at [index] if any of it is out of view, to where moving there by remote would put it. */
private suspend fun LazyListState.bringIntoView(index: Int) {
    // The new order is laid out in the frame after it is composed.
    withFrameNanos {}
    val info = layoutInfo
    val card = info.visibleItemsInfo.firstOrNull { it.index == index }
    val isInView = card != null && card.offset >= info.viewportStartOffset && card.offset + card.size <= info.viewportEndOffset
    if (isInView) return
    // Offsets count from the end of the padding, the pivot from the row's edge.
    val pivot = (info.viewportSize.width * PIVOT).roundToInt() - info.beforeContentPadding
    scrollToItem(index, -pivot)
}

/** For a page that places its rows itself: focus never scrolls it. */
@OptIn(ExperimentalFoundationApi::class)
object TvNoBringIntoView : BringIntoViewSpec {
    override fun calculateScrollDistance(
        offset: Float,
        size: Float,
        containerSize: Float,
    ): Float = 0f
}

/**
 * A row of cards that keeps its place. Focus comes back to the card it was left
 * on, also after opening a title and returning. When that card goes away (removed,
 * or dropped by a refresh) its neighbour takes over instead of leaving the remote
 * with nothing. [card] must put the modifier it is given on what takes focus.
 */
@Composable
fun <T> TvRow(
    items: List<T>,
    key: (T) -> String,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester = remember { FocusRequester() },
    contentPadding: PaddingValues = PaddingValues(horizontal = TvMargins.Side),
    spacing: Dp = 20.dp,
    /** Where focus first enters, before the viewer has been here: the selected season, the next episode. */
    startKey: String? = null,
    card: @Composable (item: T, modifier: Modifier) -> Unit,
) {
    val keys = items.map(key)
    var lastKey by rememberSaveable { mutableStateOf("") }
    var lastIndex by rememberSaveable { mutableIntStateOf(0) }
    var hasFocus by remember { mutableStateOf(false) }
    val target = remember { FocusRequester() }
    val targetKey =
        when {
            lastKey in keys -> lastKey
            lastKey.isEmpty() && startKey in keys -> startKey
            else -> keys.getOrNull(lastIndex.coerceAtMost(keys.lastIndex))
        }
    // A starting card far along must be in view, or there is nothing to focus. The ones before it show too.
    val state = rememberLazyListState((keys.indexOf(targetKey) - CARDS_BEFORE_START).coerceAtLeast(0))
    // Noted while composing: once the change is applied, the removed card has taken focus with it.
    val lostItsCard = remember(keys) { hasFocus && lastKey !in keys }
    LaunchedEffect(keys) {
        if (lastKey in keys && keys.indexOf(lastKey) != lastIndex) {
            // A refresh moved it, and the row stays where the cards around it went.
            lastIndex = keys.indexOf(lastKey)
            state.bringIntoView(lastIndex)
        }
        if (lostItsCard) target.requestFocusWhenPlaced()
    }
    // Where to start can be known late, as the selected season is: it must be in view, or there is
    // nothing there to focus. Once the viewer has been here the row is theirs.
    LaunchedEffect(targetKey) {
        if (lastKey.isEmpty() && !hasFocus && targetKey != null) state.bringIntoView(keys.indexOf(targetKey))
    }
    LazyRow(
        modifier =
            modifier
                .focusRequester(focusRequester)
                .onFocusChanged { hasFocus = it.hasFocus }
                .focusProperties { onEnter = { target.requestFocus() } }
                .focusGroup(),
        state = state,
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(spacing),
        verticalAlignment = Alignment.Top,
    ) {
        itemsIndexed(items, key = { _, item -> key(item) }) { index, item ->
            val itemKey = key(item)
            card(
                item,
                Modifier
                    .then(if (itemKey == targetKey) Modifier.focusRequester(target) else Modifier)
                    .onFocusChanged {
                        if (it.isFocused) {
                            lastKey = itemKey
                            lastIndex = index
                        }
                    },
            )
        }
    }
}
