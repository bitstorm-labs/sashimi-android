package dev.bitstorm.sashimi.ui.library

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.core.browse.AlphabetIndex
import dev.bitstorm.sashimi.core.browse.FastScrollDetector
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiCard
import dev.bitstorm.sashimi.ui.theme.SashimiTextPrimary
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private val STRIP_WIDTH = 28.dp
private val BUBBLE_SIZE = 64.dp
private val MIN_LETTER_HEIGHT = 14.dp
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
 */
@Composable
fun AlphabetFastScroller(
    gridState: LazyGridState,
    letters: List<Char>,
    currentLetter: () -> Char?,
    onLetter: (Char) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val latestOnLetter by rememberUpdatedState(onLetter)
    var fastScrolling by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }
    var touchedLetter by remember { mutableStateOf<Char?>(null) }
    var touchY by remember { mutableFloatStateOf(0f) }
    var stripHeight by remember { mutableFloatStateOf(1f) }
    val detector = remember { FastScrollDetector() }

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
                        Text(shown.toString(), color = SashimiTextPrimary, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            BoxWithConstraints(
                modifier =
                    Modifier
                        .fillMaxHeight()
                        .width(STRIP_WIDTH)
                        .background(SashimiCard.copy(alpha = 0.85f), RoundedCornerShape(STRIP_WIDTH / 2))
                        .onSizeChanged { stripHeight = it.height.toFloat().coerceAtLeast(1f) }
                        .clearAndSetSemantics { contentDescription = "Alphabet index" }
                        .pointerInput(letters) {
                            fun select(y: Float) {
                                touchY = y
                                val letter = AlphabetIndex.letterAt(y / size.height, letters)
                                if (letter != touchedLetter) {
                                    touchedLetter = letter
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    latestOnLetter(letter)
                                }
                            }
                            awaitEachGesture {
                                val down = awaitFirstDown()
                                down.consume()
                                dragging = true
                                touchedLetter = null
                                select(down.position.y)
                                try {
                                    do {
                                        val event = awaitPointerEvent()
                                        event.changes.forEach { change ->
                                            if (change.pressed) select(change.position.y)
                                            change.consume()
                                        }
                                    } while (event.changes.any { it.pressed })
                                } finally {
                                    dragging = false
                                }
                            }
                        },
            ) {
                // A short strip (landscape phone) shows every other letter; the
                // touch still maps onto all of them.
                val step = if (maxHeight / letters.size < MIN_LETTER_HEIGHT) 2 else 1
                val highlighted = if (dragging) touchedLetter else currentLetter()
                Column(
                    verticalArrangement = Arrangement.SpaceEvenly,
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxHeight().padding(vertical = 4.dp).align(Alignment.Center),
                ) {
                    letters.forEachIndexed { i, letter ->
                        if (i % step == 0) {
                            val on = letter == highlighted
                            Text(
                                letter.toString(),
                                color = if (on) SashimiAccent else SashimiTextSecondary,
                                fontSize = 11.sp,
                                fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                            )
                        }
                    }
                }
            }
        }
    }
}
