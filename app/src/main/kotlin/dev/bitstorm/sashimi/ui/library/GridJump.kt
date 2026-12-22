package dev.bitstorm.sashimi.ui.library

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first

/** Scrolls to [index], which may just have been loaded: the grid knows only the items it was last drawn with. */
internal suspend fun LazyGridState.scrollToLoaded(index: Int) {
    // It would stop at the last item it has. Never waits for long: the items are already on their way to it.
    snapshotFlow { layoutInfo.totalItemsCount }.first { it > index }
    scrollToItem(index)
}
