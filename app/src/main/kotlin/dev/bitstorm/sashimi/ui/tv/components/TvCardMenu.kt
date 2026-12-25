package dev.bitstorm.sashimi.ui.tv.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import dev.bitstorm.sashimi.ui.tv.TvMargins
import dev.bitstorm.sashimi.ui.tv.focus.TvMenu
import dev.bitstorm.sashimi.ui.tv.focus.TvMenuRow
import kotlin.math.roundToInt

/**
 * The menu a held OK opens on a card, beside it. [near] is where the card is on
 * screen. [onClose] puts focus back on the card, before a choice runs: the
 * choice may take the card away, and then its row finds focus a new place.
 */
@Composable
fun TvCardMenu(
    title: String,
    rows: List<TvMenuRow>,
    near: Rect,
    onClose: () -> Unit,
) = TvMenu(
    title = title,
    rows =
        rows.map { row ->
            row.copy(onClick = {
                onClose()
                row.onClick()
            })
        },
    onDismiss = onClose,
    modifier = Modifier.beside(near),
)

/** Next to the card it belongs to, on whichever side has room, or over the end of a row as wide as the page. */
private fun Modifier.beside(near: Rect): Modifier =
    layout { measurable, constraints ->
        val panel = measurable.measure(Constraints(maxWidth = 235.dp.roundToPx(), maxHeight = constraints.maxHeight))
        layout(constraints.maxWidth, constraints.maxHeight) {
            // [near] is on the whole screen; this page starts to the right of the side menu.
            val page = coordinates?.positionInRoot() ?: Offset.Zero
            val gap = 12.dp.toPx()
            val right = near.right - page.x + gap
            val fits = right + panel.width <= constraints.maxWidth - TvMargins.Side.toPx()
            val left = near.left - page.x - gap - panel.width
            val x =
                when {
                    fits -> right
                    left >= 0 -> left
                    else -> near.right - page.x - gap - panel.width
                }
            val top = TvMargins.Vertical.toPx()
            val y = (near.top - page.y + 11.dp.toPx()).coerceIn(top, maxOf(top, constraints.maxHeight - top - panel.height))
            panel.place(x.roundToInt(), y.roundToInt())
        }
    }

/** Play/Pause on a card plays it at once, skipping its page. */
fun Modifier.playKey(onPlay: () -> Unit): Modifier =
    onPreviewKeyEvent { event ->
        val isPlay = event.key == Key.MediaPlayPause || event.key == Key.MediaPlay
        if (isPlay && event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) onPlay()
        isPlay
    }
