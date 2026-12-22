package dev.bitstorm.sashimi.ui.library

import androidx.compose.foundation.lazy.grid.LazyGridState

/** Scrolls to [index], which may just have been loaded: the grid knows only the items it was last drawn with. */
internal suspend fun LazyGridState.scrollToLoaded(index: Int) {
    scrollToItem(index)
}
