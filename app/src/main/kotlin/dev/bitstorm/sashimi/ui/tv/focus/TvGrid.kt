package dev.bitstorm.sashimi.ui.tv.focus

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.Dp
import dev.bitstorm.sashimi.ui.library.scrollToLoaded
import kotlin.math.roundToInt

/** Which card of a [TvGrid] the viewer is on, kept while a title opened from it is on screen. */
@Stable
class TvGridState internal constructor(
    internal val lazy: LazyGridState,
    lastKey: MutableState<String>,
    lastIndex: MutableState<Int>,
) {
    internal var lastKey by lastKey

    /** The card the viewer was last on. */
    var lastIndex by lastIndex
        internal set

    internal val target = FocusRequester()

    /** Where [target] is on screen now, which follows a move by a frame or two. */
    internal var targetIndex = -1

    /** The card the viewer was last on. */
    val focusRequester: FocusRequester get() = target

    /** To the card the viewer was last on. */
    fun requestFocus() = target.requestFocus()

    /** To the card at [index], wherever it is. False when it isn't there. */
    suspend fun moveTo(index: Int): Boolean {
        lazy.scrollToLoaded(index)
        lastKey = ""
        lastIndex = index
        repeat(FRAMES_TO_MOVE) { if (targetIndex != index) withFrameNanos {} }
        return targetIndex == index && target.requestFocusWhenPlaced()
    }

    /** Back to the top, for a new set of titles. */
    suspend fun reset() {
        lastKey = ""
        lastIndex = 0
        lazy.scrollToItem(0)
    }
}

private const val FRAMES_TO_MOVE = 10

/** Scrolls to the card at [index] if any of it is out of view, to where moving there by remote would put it. */
private suspend fun LazyGridState.bringIntoView(index: Int) {
    // The new order is laid out in the frame after it is composed.
    withFrameNanos {}
    val info = layoutInfo
    val card = info.visibleItemsInfo.firstOrNull { it.index == index }
    val isInView =
        card != null && card.offset.y >= info.viewportStartOffset && card.offset.y + card.size.height <= info.viewportEndOffset
    // Offsets count from the end of the padding, the pivot from the grid's edge.
    if (!isInView) scrollToItem(index, info.beforeContentPadding - (info.viewportSize.height * PIVOT).roundToInt())
}

/** Starts at the top again whenever [inputs] change. */
@Composable
fun rememberTvGridState(vararg inputs: Any?): TvGridState {
    val lazy = rememberSaveable(*inputs, saver = LazyGridState.Saver) { LazyGridState() }
    val lastKey = rememberSaveable(*inputs) { mutableStateOf("") }
    val lastIndex = rememberSaveable(*inputs) { mutableIntStateOf(0) }
    return remember(lazy, lastKey, lastIndex) { TvGridState(lazy, lastKey, lastIndex) }
}

/**
 * A grid of cards that keeps its place, as [TvRow] does: focus comes back to the
 * card it was left on, and a card that goes away hands focus to its neighbour.
 * [card] must put the modifier it is given on what takes focus.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun <T> TvGrid(
    items: List<T>,
    key: (T) -> String,
    columns: Int,
    state: TvGridState,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    columnSpacing: Dp,
    rowSpacing: Dp,
    /** Changes with the size or the shape of the cards. */
    layout: Any = columns,
    /** After the last card, across the whole width. */
    footer: (@Composable () -> Unit)? = null,
    card: @Composable (item: T, modifier: Modifier) -> Unit,
) {
    var hasFocus by remember { mutableStateOf(false) }
    val keys = remember(items) { items.map(key) }
    val lastKey = state.lastKey
    val found = remember(keys, lastKey) { keys.indexOf(lastKey) }
    val targetIndex = if (found >= 0) found else state.lastIndex.coerceAtMost(keys.lastIndex)
    SideEffect { state.targetIndex = targetIndex }
    // Noted while composing: once the change is applied, the removed card has taken focus with it.
    val lostItsCard = remember(keys) { hasFocus && lastKey.isNotEmpty() && lastKey !in keys }
    LaunchedEffect(keys) {
        if (found >= 0 && found != state.lastIndex) {
            // A refresh moved it, and the grid stays where the cards around it went.
            state.lastIndex = found
            state.lazy.bringIntoView(found)
        }
        if (lostItsCard) state.target.requestFocusWhenPlaced()
    }
    // Laid out another way, the card can be further down than the grid now shows.
    var shownLayout by remember { mutableStateOf(layout) }
    LaunchedEffect(layout) {
        if (layout != shownLayout && targetIndex >= 0) state.lazy.bringIntoView(targetIndex)
        shownLayout = layout
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides TvBringIntoViewSpec) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            modifier =
                modifier
                    .onFocusChanged { hasFocus = it.hasFocus }
                    .focusProperties { onEnter = { state.target.requestFocus() } }
                    .focusGroup(),
            state = state.lazy,
            contentPadding = contentPadding,
            horizontalArrangement = Arrangement.spacedBy(columnSpacing),
            verticalArrangement = Arrangement.spacedBy(rowSpacing),
        ) {
            itemsIndexed(items, key = { _, item -> key(item) }) { index, item ->
                card(
                    item,
                    Modifier
                        .then(if (index == targetIndex) Modifier.focusRequester(state.target) else Modifier)
                        .onFocusChanged {
                            if (it.isFocused) {
                                state.lastKey = key(item)
                                state.lastIndex = index
                            }
                        },
                )
            }
            if (footer != null) item(span = { GridItemSpan(maxLineSpan) }) { footer() }
        }
    }
}
