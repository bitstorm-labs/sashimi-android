package dev.bitstorm.sashimi.ui.wrapped

import android.animation.ValueAnimator
import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.wrapped.StoryMove
import dev.bitstorm.sashimi.core.wrapped.StoryPosition
import dev.bitstorm.sashimi.core.wrapped.Wrapped
import dev.bitstorm.sashimi.core.wrapped.WrappedCard
import dev.bitstorm.sashimi.core.wrapped.WrappedStory
import dev.bitstorm.sashimi.core.wrapped.posterRef
import dev.bitstorm.sashimi.core.wrapped.posterSource
import dev.bitstorm.sashimi.core.wrapped.wrappedCards
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.util.ImageUrls
import dev.bitstorm.sashimi.ui.util.isTelevision
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val ENTRANCE_MS = 450
private val ENTRANCE_LIFT = 24.dp
private val SWIPE_CLOSE_DISTANCE = 120.dp
private val PROGRESS_HEIGHT = 3.dp
private const val PROGRESS_TRACK_ALPHA = 0.3f
private const val DRAG_FADE = 0.5f
private val MAX_CONTENT_WIDTH = 480.dp
private const val PALETTE_POSTER_WIDTH = 300

/** For `rememberSaveable`: where a story is. */
internal val StoryPositionSaver =
    listSaver<StoryPosition, Float>(
        save = { listOf(it.index.toFloat(), it.progress) },
        restore = { StoryPosition(it[0].toInt(), it[1]) },
    )

/**
 * The full-screen Wrapped story. Tap the right or left half for next or previous, hold to pause,
 * drag down or press the X to close; D-pad left/right/center/enter step through the cards, and
 * Back is left to the system. Cards advance every [WrappedStory.CARD_MILLIS] on the frame clock
 * (so also with animations off) and the summary stays up; with TalkBack touch exploration on they
 * never auto-advance. All navigation lives in [WrappedStory].
 */
@Composable
fun WrappedStoryScreen(
    wrapped: Wrapped,
    posterUrl: (String?, Int) -> String?,
    showShare: Boolean,
    onClose: () -> Unit,
    onShare: (ImageBitmap) -> Unit,
) {
    val cards = remember(wrapped) { wrappedCards(wrapped) }
    val close by rememberUpdatedState(onClose)
    if (cards.isEmpty()) {
        LaunchedEffect(Unit) { close() }
        return
    }
    val lastIndex = cards.lastIndex
    val context = LocalContext.current
    val reduceMotion = remember { !ValueAnimator.areAnimatorsEnabled() }
    val swipeClosePx = with(LocalDensity.current) { SWIPE_CLOSE_DISTANCE.toPx() }

    var position by rememberSaveable(stateSaver = StoryPositionSaver) { mutableStateOf(StoryPosition()) }
    // Held (a press) and dragging are separate: a drag cancels the press, which would unpause.
    var held by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }
    // TalkBack's touch exploration reads a card slower than the timer runs, so it steps manually.
    val touchExploring = rememberTouchExplorationEnabled()
    val paused = held || dragging || touchExploring
    var dragY by remember { mutableFloatStateOf(0f) }
    val index = position.index.coerceIn(0, lastIndex)
    val card = cards[index]

    fun apply(move: StoryMove) {
        when (move) {
            is StoryMove.To -> position = move.position
            StoryMove.Close -> close()
            StoryMove.Unhandled -> Unit
        }
    }

    StoryClock({ position }, index, lastIndex, paused) { position = it }

    // The card alone (no bars, X or Share) is recorded here for sharing.
    val shareLayer = rememberGraphicsLayer()
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    val colors = rememberStoryColors(wrapped, card, posterUrl)
    CompositionLocalProvider(LocalWrappedColors provides colors) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(colors.background)
                    // onKeyEvent, not onPreviewKeyEvent: a focused X or Share button handles
                    // Enter/Centre first, and only keys it leaves reach the story.
                    .onKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                        val move = WrappedStory.onKey(event.nativeKeyEvent.keyCode, position, lastIndex)
                        apply(move)
                        move != StoryMove.Unhandled
                    }.focusRequester(focus)
                    .focusable()
                    .pointerInput(lastIndex) {
                        detectTapGestures(
                            onPress = {
                                held = true
                                tryAwaitRelease()
                                held = false
                            },
                            // A hold only pauses: without onLongPress its release would count as a tap.
                            onLongPress = { },
                            onTap = { offset ->
                                if (offset.x < size.width / 2f) {
                                    apply(StoryMove.To(WrappedStory.previous(position)))
                                } else {
                                    apply(WrappedStory.next(position, lastIndex))
                                }
                            },
                        )
                    }.pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragStart = { dragging = true },
                            onDragEnd = {
                                dragging = false
                                if (dragY > swipeClosePx) close() else dragY = 0f
                            },
                            onDragCancel = {
                                dragging = false
                                dragY = 0f
                            },
                        ) { change, amount ->
                            change.consume()
                            dragY = (dragY + amount).coerceAtLeast(0f)
                        }
                    }.graphicsLayer {
                        translationY = dragY
                        alpha = 1f - (dragY / size.height).coerceIn(0f, 1f) * DRAG_FADE
                    },
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing),
                contentAlignment = Alignment.TopCenter,
            ) {
                Box(Modifier.fillMaxHeight().widthIn(max = MAX_CONTENT_WIDTH).fillMaxWidth()) {
                    StoryEntrance(key = index, still = reduceMotion) {
                        val capture =
                            if (card == WrappedCard.SUMMARY) {
                                Modifier.drawWithContent {
                                    shareLayer.record { this@drawWithContent.drawContent() }
                                    drawLayer(shareLayer)
                                }
                            } else {
                                Modifier
                            }
                        Box(
                            Modifier.fillMaxSize().then(capture).background(colors.background),
                        ) { WrappedCardContent(card, wrapped, posterUrl) }
                    }
                    ProgressBars(
                        count = cards.size,
                        current = index,
                        progress = position.progress,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                    IconButton(onClick = close, modifier = Modifier.align(Alignment.TopEnd).padding(top = 16.dp)) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.common_close), tint = colors.text)
                    }
                    if (card == WrappedCard.SUMMARY && showShare) {
                        Button(
                            onClick = {
                                scope.launch {
                                    try {
                                        onShare(shareLayer.toImageBitmap())
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        WrappedShare.failed(context, e)
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = colors.text, contentColor = colors.background),
                            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 32.dp),
                        ) {
                            Icon(Icons.Filled.Share, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.wrapped_share), style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
            }
        }
    }
}

/** Turns the cards on the frame clock, so also with animations off; stops once the last one's bar is full. */
@Composable
internal fun StoryClock(
    position: () -> StoryPosition,
    index: Int,
    lastIndex: Int,
    isPaused: Boolean,
    onMove: (StoryPosition) -> Unit,
) = LaunchedEffect(index, isPaused, lastIndex) {
    if (isPaused) return@LaunchedEffect
    var last = withFrameMillis { it }
    while (true) {
        val now = withFrameMillis { it }
        val next = WrappedStory.tick(position(), now - last, lastIndex)
        last = now
        if (next == position()) break
        onMove(next)
    }
}

/** [card]'s colours. One card takes them from its poster, and has the fixed ones until (or unless) that loads. */
@Composable
internal fun rememberStoryColors(
    wrapped: Wrapped,
    card: WrappedCard,
    posterUrl: (String?, Int) -> String?,
): WrappedCardColors {
    val context = LocalContext.current
    val source = remember(wrapped) { posterSource(wrapped) }
    val posterColors by produceState<WrappedCardColors?>(null, source) {
        value = source?.let { posterUrl(it.itemId, PALETTE_POSTER_WIDTH) }?.let { loadPosterColors(context, it) }
    }
    return wrappedCardColors(card, posterColors, source?.card)
}

/** A 450 ms fade and lift per card; none when animations are off. */
@Composable
internal fun StoryEntrance(
    key: Int,
    still: Boolean,
    content: @Composable () -> Unit,
) {
    val appear = remember(key) { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(key) { if (!still) appear.animateTo(1f, tween(ENTRANCE_MS)) }
    val liftPx = with(LocalDensity.current) { ENTRANCE_LIFT.toPx() }
    Box(
        Modifier.fillMaxSize().graphicsLayer {
            alpha = appear.value
            translationY = (1f - appear.value) * liftPx
        },
    ) { content() }
}

@Composable
private fun ProgressBars(
    count: Int,
    current: Int,
    progress: Float,
    modifier: Modifier,
) {
    val text = LocalWrappedColors.current.text
    Row(modifier) {
        repeat(count) { i ->
            val fill =
                when {
                    i < current -> 1f
                    i == current -> progress.coerceIn(0f, 1f)
                    else -> 0f
                }
            Box(
                Modifier
                    .weight(1f)
                    .padding(horizontal = 2.dp)
                    .height(PROGRESS_HEIGHT)
                    .clip(RoundedCornerShape(PROGRESS_HEIGHT))
                    .background(text.copy(alpha = PROGRESS_TRACK_ALPHA)),
            ) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(fill).background(text))
            }
        }
    }
}

/**
 * [story] over the signed-in session's Wrapped. With none in memory (process death) it fetches once
 * and closes if there is still none. A past [year] plays the copy the Home row loaded; with none in
 * memory it fetches that year once and closes on any failure.
 */
@Composable
internal fun WrappedOfYear(
    year: Int?,
    onClose: () -> Unit,
    story: @Composable (Wrapped) -> Unit,
) {
    val service = ServiceLocator.wrapped
    val wrapped by service.current.collectAsStateWithLifecycle()
    val close by rememberUpdatedState(onClose)
    val past = year?.takeIf { it != wrapped?.year }
    var pastWrapped by remember(past) { mutableStateOf(past?.let { service.cachedYear(it) }) }
    val w = if (past == null) wrapped else pastWrapped
    if (w == null) {
        LaunchedEffect(past) {
            if (past == null) {
                service.refresh()
                if (service.current.value == null) close()
            } else {
                pastWrapped =
                    try {
                        service.loadYear(past)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        null
                    }
                if (pastWrapped == null) close()
            }
        }
        Box(Modifier.fillMaxSize().background(WrappedPurple.background))
        return
    }
    story(w)
}

internal val storyPosterUrl: (String?, Int) -> String? = { id, px -> posterRef(id)?.let { ImageUrls.url(it, px) } }

/** The [WrappedStoryScreen] destination: see [WrappedOfYear]. */
@Composable
fun WrappedStoryRoute(
    year: Int?,
    onClose: () -> Unit,
) = WrappedOfYear(year, onClose) { w ->
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val showShare = remember(context) { !isTelevision(context) }
    WrappedStoryScreen(
        wrapped = w,
        posterUrl = storyPosterUrl,
        showShare = showShare,
        onClose = onClose,
        onShare = { bmp ->
            scope.launch {
                try {
                    val uri = withContext(Dispatchers.IO) { WrappedShare.prepare(context, bmp, w.year) }
                    WrappedShare.launch(context, uri)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    WrappedShare.failed(context, e)
                }
            }
        },
    )
}

/** Whether TalkBack-style touch exploration is on, updated while it changes. */
@Composable
internal fun rememberTouchExplorationEnabled(context: Context = LocalContext.current): Boolean {
    val manager = remember(context) { context.getSystemService(AccessibilityManager::class.java) }
    var enabled by remember(manager) { mutableStateOf(manager?.isTouchExplorationEnabled == true) }
    DisposableEffect(manager) {
        val listener = AccessibilityManager.TouchExplorationStateChangeListener { enabled = it }
        manager?.addTouchExplorationStateChangeListener(listener)
        enabled = manager?.isTouchExplorationEnabled == true
        onDispose { manager?.removeTouchExplorationStateChangeListener(listener) }
    }
    return enabled
}
