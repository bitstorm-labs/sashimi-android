package dev.bitstorm.sashimi.ui.library

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.browse.AlphabetStripLayout
import dev.bitstorm.sashimi.core.browse.FastScrollDetector
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiCard
import dev.bitstorm.sashimi.ui.theme.SashimiOnAccent
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

private val STRIP_WIDTH = 14.dp
private val TOUCH_WIDTH = 28.dp
private val BUBBLE_SIZE = 64.dp

/** Below this per-letter height the strip draws every other letter (dots between). */
private val MIN_LABEL_SLOT = 14.dp
private const val MAX_LETTER_SP = 11f
private const val HIDE_AFTER_MS = 1_500L

/**
 * Side alphabet index for a name-sorted grid, like Android's fast-scroll: it
 * fades in on a quick scroll, a touch or drag on it calls [onLetter] for each
 * new letter under the finger (with a bubble showing that letter), and it fades
 * out once the grid has been idle a moment. Between scrolls it is gone and
 * takes no touches.
 *
 * [currentLetter] is the letter at the top of the grid, highlighted while the
 * grid scrolls on its own.
 *
 * In a grid that scrolls sideways the strip lies over the covers, so only a
 * drag up or down picks letters. A drag to the side still scrolls the grid, and a touch does nothing.
 */
@Composable
fun AlphabetFastScroller(
    gridState: LazyGridState,
    letters: List<Char>,
    currentLetter: () -> Char?,
    onLetter: (Char) -> Unit,
    modifier: Modifier = Modifier,
    isSideways: Boolean = false,
) {
    val indexLabel = stringResource(R.string.library_alphabet_index)
    val haptics = LocalHapticFeedback.current
    val latestOnLetter by rememberUpdatedState(onLetter)
    var fastScrolling by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }
    var touchedLetter by remember { mutableStateOf<Char?>(null) }
    var touchY by remember { mutableFloatStateOf(0f) }
    var stripHeight by remember { mutableFloatStateOf(1f) }
    val detector = remember { FastScrollDetector() }
    val minSlotPx = with(LocalDensity.current) { MIN_LABEL_SLOT.toPx() }
    val layout = remember(stripHeight, letters, minSlotPx) { AlphabetStripLayout.of(stripHeight, letters, minSlotPx) }
    val latestLayout by rememberUpdatedState(layout)

    LaunchedEffect(gridState) {
        snapshotFlow { gridState.firstVisibleItemIndex }.collect { index ->
            val perScreen = gridState.layoutInfo.visibleItemsInfo.size
            if (gridState.isScrollInProgress && detector.onScroll(System.currentTimeMillis(), index, perScreen)) {
                fastScrolling = true
            }
        }
    }
    LaunchedEffect(fastScrolling, dragging, gridState.isScrollInProgress) {
        if (fastScrolling && !dragging && !gridState.isScrollInProgress) {
            delay(HIDE_AFTER_MS)
            fastScrolling = false
            touchedLetter = null
            detector.reset()
        }
    }

    AnimatedVisibility(
        visible = fastScrolling || dragging,
        enter = fadeIn(tween(150)),
        exit = fadeOut(tween(300)),
        modifier = modifier.fillMaxHeight(),
    ) {
        Row(Modifier.fillMaxHeight()) {
            // The bubble rides beside the finger while it is on the strip.
            Box(Modifier.fillMaxHeight().width(BUBBLE_SIZE + 8.dp)) {
                val shown = touchedLetter
                if (dragging && shown != null) {
                    val half = with(LocalDensity.current) { (BUBBLE_SIZE / 2).toPx() }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier =
                            Modifier
                                .offset { IntOffset(0, (touchY - half).coerceIn(0f, stripHeight - 2 * half).roundToInt()) }
                                .size(BUBBLE_SIZE)
                                .background(SashimiAccent, CircleShape),
                    ) {
                        Text(shown.toString(), color = SashimiOnAccent, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            // The touch area is a little wider than the drawn strip, which sits inside the
            // 16dp edge padding of a grid that scrolls down, so it covers no badges there.
            Box(
                modifier =
                    Modifier
                        .fillMaxHeight()
                        .width(TOUCH_WIDTH)
                        .onSizeChanged { stripHeight = it.height.toFloat().coerceAtLeast(1f) }
                        .clearAndSetSemantics { contentDescription = indexLabel }
                        .pointerInput(isSideways) {
                            fun select(y: Float) {
                                touchY = y
                                // The same layout the letters are drawn from.
                                val letter = latestLayout.letterAt(y)
                                if (letter != touchedLetter) {
                                    touchedLetter = letter
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    latestOnLetter(letter)
                                }
                            }
                            awaitEachGesture {
                                val start = if (isSideways) awaitDragUpOrDown() else awaitFirstDown().also { it.consume() }
                                if (start == null) return@awaitEachGesture
                                val pass = if (isSideways) PointerEventPass.Initial else PointerEventPass.Main
                                dragging = true
                                touchedLetter = null
                                select(start.position.y)
                                try {
                                    do {
                                        val event = awaitPointerEvent(pass)
                                        event.changes.forEach { change ->
                                            if (change.pressed) select(change.position.y)
                                            change.consume()
                                        }
                                    } while (event.changes.any { it.pressed })
                                } finally {
                                    dragging = false
                                }
                            }
                        }.scrollable(
                            gridState,
                            Orientation.Horizontal,
                            enabled = isSideways,
                            reverseDirection =
                                ScrollableDefaults.reverseDirection(LocalLayoutDirection.current, Orientation.Horizontal, false),
                        ),
            ) {
                val highlighted = if (dragging) touchedLetter else currentLetter()
                Box(
                    Modifier
                        .align(Alignment.CenterEnd)
                        .fillMaxHeight()
                        .width(STRIP_WIDTH)
                        .background(SashimiCard.copy(alpha = 0.85f), RoundedCornerShape(STRIP_WIDTH / 2)),
                ) {
                    StripLetters(layout, highlighted)
                }
            }
        }
    }
}

/**
 * Waits for a finger to drag up or down, and is null when it lifts or goes to the side first. It looks at each touch before
 * the scrolling does: that takes one at once, and for good, while the grid is still moving.
 */
private suspend fun AwaitPointerEventScope.awaitDragUpOrDown(): PointerInputChange? {
    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
    while (true) {
        val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
        if (change == null || !change.pressed) return null
        val moved = change.position - down.position
        if (maxOf(abs(moved.x), abs(moved.y)) > viewConfiguration.touchSlop) {
            return change.takeIf { abs(moved.y) > abs(moved.x) }?.also { it.consume() }
        }
    }
}

/** Places each letter (or dot) centred on its [AlphabetStripLayout] slot. */
@Composable
private fun StripLetters(
    layout: AlphabetStripLayout,
    highlighted: Char?,
) {
    val density = LocalDensity.current
    val fontSize = with(density) { (layout.labelRoom * 0.7f).toSp() }.value.coerceAtMost(MAX_LETTER_SP).sp
    val style = TextStyle(fontSize = fontSize, lineHeight = fontSize, platformStyle = PlatformTextStyle(includeFontPadding = false))
    Layout(
        content = {
            layout.entries.forEach { entry ->
                val on = entry.letter == highlighted
                if (entry.isLabel) {
                    Text(
                        entry.letter.toString(),
                        style = style,
                        color = if (on) SashimiAccent else SashimiTextSecondary,
                        fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                    )
                } else {
                    Box(Modifier.size(3.dp).background(if (on) SashimiAccent else SashimiTextSecondary, CircleShape))
                }
            }
        },
        modifier = Modifier.fillMaxSize(),
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val placeables = measurables.map { it.measure(loose) }
        layout(constraints.maxWidth, constraints.maxHeight) {
            placeables.forEachIndexed { i, p ->
                val centre = layout.entries[i].centerY
                p.place((constraints.maxWidth - p.width) / 2, (centre - p.height / 2f).roundToInt())
            }
        }
    }
}
