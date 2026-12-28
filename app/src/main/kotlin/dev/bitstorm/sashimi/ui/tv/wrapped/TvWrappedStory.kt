package dev.bitstorm.sashimi.ui.tv.wrapped

import android.animation.ValueAnimator
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.wrapped.StoryMove
import dev.bitstorm.sashimi.core.wrapped.StoryPosition
import dev.bitstorm.sashimi.core.wrapped.Wrapped
import dev.bitstorm.sashimi.core.wrapped.WrappedStory
import dev.bitstorm.sashimi.core.wrapped.wrappedCards
import dev.bitstorm.sashimi.ui.tv.TvMargins
import dev.bitstorm.sashimi.ui.tv.focus.OkKeys
import dev.bitstorm.sashimi.ui.tv.focus.TvFirstFocus
import dev.bitstorm.sashimi.ui.wrapped.LocalWrappedColors
import dev.bitstorm.sashimi.ui.wrapped.StoryClock
import dev.bitstorm.sashimi.ui.wrapped.StoryEntrance
import dev.bitstorm.sashimi.ui.wrapped.StoryPositionSaver
import dev.bitstorm.sashimi.ui.wrapped.WrappedOfYear
import dev.bitstorm.sashimi.ui.wrapped.rememberStoryColors
import dev.bitstorm.sashimi.ui.wrapped.rememberTouchExplorationEnabled
import dev.bitstorm.sashimi.ui.wrapped.storyPosterUrl

/** The Wrapped story on a TV; see [WrappedOfYear] for which one. */
@Composable
fun TvWrappedRoute(
    year: Int?,
    onClose: () -> Unit,
) = WrappedOfYear(year, onClose) { TvWrappedStory(it, storyPosterUrl, onClose) }

/**
 * The year in cards, over the whole screen. They turn by themselves, except with a screen reader,
 * and the last one stays. Left and Right move between them, OK goes on and closes after the last,
 * Play/Pause pauses. A pointer clicks the right half to go on and the left half to go back. Back is the page's own. One press is one card: a held key doesn't run through them,
 * and the last card closes when OK is let go: closed any sooner, the page below would get the rest of the press.
 */
@Composable
internal fun TvWrappedStory(
    wrapped: Wrapped,
    posterUrl: (String?, Int) -> String?,
    onClose: () -> Unit,
) {
    val cards = remember(wrapped) { wrappedCards(wrapped) }
    val close by rememberUpdatedState(onClose)
    if (cards.isEmpty()) {
        LaunchedEffect(Unit) { close() }
        return
    }
    var position by rememberSaveable(stateSaver = StoryPositionSaver) { mutableStateOf(StoryPosition()) }
    var isPaused by rememberSaveable { mutableStateOf(false) }
    val index = position.index.coerceIn(0, cards.lastIndex)
    StoryClock({ position }, index, cards.lastIndex, isPaused || rememberTouchExplorationEnabled()) { position = it }

    fun next() {
        when (val move = WrappedStory.next(position, cards.lastIndex)) {
            is StoryMove.To -> position = move.position
            else -> close()
        }
    }

    var closesOnRelease by remember { mutableStateOf(false) }

    fun onKey(event: KeyEvent): Boolean {
        val isOk = event.key in OkKeys
        val action: () -> Unit =
            when (event.key) {
                in OkKeys -> ({ if (index < cards.lastIndex) next() })
                Key.DirectionRight -> ({ if (index < cards.lastIndex) next() })
                Key.DirectionLeft -> ({ position = WrappedStory.previous(position) })
                Key.MediaPlayPause -> ({ isPaused = !isPaused })
                Key.MediaPlay -> ({ isPaused = false })
                Key.MediaPause -> ({ isPaused = true })
                else -> return false
            }
        if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
            closesOnRelease = isOk && index == cards.lastIndex
            action()
        }
        if (event.type == KeyEventType.KeyUp && isOk && closesOnRelease) close()
        return true
    }

    val onClickAt by rememberUpdatedState { isLeft: Boolean -> if (isLeft) position = WrappedStory.previous(position) else next() }
    val focus = remember { FocusRequester() }
    TvFirstFocus(focus)
    val isStill = remember { !ValueAnimator.areAnimatorsEnabled() }
    val colors = rememberStoryColors(wrapped, cards[index], posterUrl)
    val nextLabel = stringResource(R.string.wrapped_next)
    val closeLabel = stringResource(R.string.common_close)
    CompositionLocalProvider(LocalWrappedColors provides colors) {
        Box(
            Modifier
                .fillMaxSize()
                .background(colors.background)
                .pointerInput(Unit) { detectTapGestures { onClickAt(it.x < size.width / 2) } }
                .onKeyEvent(::onKey)
                .focusRequester(focus)
                .focusable()
                .semantics(mergeDescendants = true) {
                    liveRegion = LiveRegionMode.Polite
                    // A screen reader keeps the keys, and the cards don't turn by themselves then.
                    onClick(if (index < cards.lastIndex) nextLabel else closeLabel) {
                        next()
                        true
                    }
                },
        ) {
            StoryEntrance(index, isStill) { TvWrappedCardContent(cards[index], wrapped, posterUrl) }
            Bars(cards.size, index, position.progress)
            if (isPaused) PausedPill(Modifier.align(Alignment.TopEnd))
        }
    }
}

@Composable
private fun Bars(
    count: Int,
    current: Int,
    progress: Float,
) = Row(Modifier.padding(horizontal = TvMargins.Side).padding(top = 30.dp), Arrangement.spacedBy(5.dp)) {
    val color = LocalWrappedColors.current.text
    repeat(count) { i ->
        val fill =
            when {
                i < current -> 1f
                i == current -> progress.coerceIn(0f, 1f)
                else -> 0f
            }
        val bar = Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(2.dp))
        Box(bar.background(color.copy(alpha = 0.25f))) { Box(Modifier.fillMaxWidth(fill).fillMaxHeight().background(color)) }
    }
}

@Composable
private fun PausedPill(modifier: Modifier) {
    val color = LocalWrappedColors.current.text
    Row(
        modifier
            .padding(top = 46.dp, end = TvMargins.Side)
            .height(26.dp)
            .background(color.copy(alpha = 0.15f), CircleShape)
            .padding(horizontal = 11.dp),
        Arrangement.spacedBy(5.dp),
        Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Pause, contentDescription = null, Modifier.size(14.dp), tint = color)
        Text(stringResource(R.string.wrapped_paused), color = color, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}
