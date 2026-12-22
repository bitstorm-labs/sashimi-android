package dev.bitstorm.sashimi.ui.detail

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType

/**
 * True when the item has no landscape backdrop, so `ItemImages.detailBackdrop`
 * falls back to its portrait poster.
 */
internal fun isPosterFallback(item: BaseItemDto): Boolean =
    item.type != ItemType.EPISODE &&
        item.type != ItemType.SEASON &&
        item.backdropImageTags?.isNotEmpty() != true &&
        !(item.parentBackdropImageTags?.isNotEmpty() == true && item.seriesId != null)

/** The window width, for full-width pictures sized before layout. */
@Composable
internal fun screenWidth(): Dp =
    with(LocalDensity.current) {
        LocalWindowInfo.current.containerSize.width
            .toDp()
    }
