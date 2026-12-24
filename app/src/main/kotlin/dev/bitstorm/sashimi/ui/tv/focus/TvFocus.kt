package dev.bitstorm.sashimi.ui.tv.focus

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.Interaction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow

private const val FOCUSED_SCALE = 1.05f
private val RingWidth = 2.dp
private val GlowRadius = 17.dp
private const val GLOW_SPREAD = 0.18f
private const val GLOW_ALPHA = 0.6f

/**
 * For anything a TV highlights. When what had the focus goes, Android at once gives it to
 * something that took its place, before that is collecting: an ordinary source would not tell
 * it, and it would have the focus without looking like it.
 */
@Stable
internal class TvInteractionSource : MutableInteractionSource {
    override val interactions = MutableSharedFlow<Interaction>(replay = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    override suspend fun emit(interaction: Interaction) = interactions.emit(interaction)

    override fun tryEmit(interaction: Interaction): Boolean = interactions.tryEmit(interaction)
}

/** Focused by the remote, or under the pointer of a remote that has one: both look the same. */
@Composable
fun MutableInteractionSource.isHighlighted(): Boolean {
    val focused by collectIsFocusedAsState()
    val hovered by collectIsHoveredAsState()
    return focused || hovered
}

/**
 * OK, or a pointer's click. Holding either runs [onLongClick], and letting go
 * after that does not click. No indication: the caller draws the highlight.
 */
fun Modifier.tvClickable(
    interactionSource: MutableInteractionSource,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    onClick: () -> Unit,
): Modifier =
    combinedClickable(
        interactionSource = interactionSource,
        indication = null,
        onLongClick = onLongClick,
        onLongClickLabel = onLongClickLabel,
        onClick = onClick,
    )

/** The slight growth of whatever is highlighted, drawn over its neighbours. */
@Composable
fun Modifier.tvFocusScale(highlighted: Boolean): Modifier {
    val scale by animateFloatAsState(if (highlighted) FOCUSED_SCALE else 1f, label = "tvFocusScale")
    return zIndex(if (highlighted) 1f else 0f).scale(scale)
}

/** The purple ring and glow of what has focus. */
fun Modifier.tvFocusRing(
    highlighted: Boolean,
    shape: Shape,
): Modifier = if (highlighted) tvRing(shape, SashimiAccent) else this

/** A ring and glow, drawn just outside [shape] so nothing inside moves or is covered. */
fun Modifier.tvRing(
    shape: Shape,
    color: Color,
    glowRadius: Dp = GlowRadius,
): Modifier =
    dropShadow(shape, Shadow(radius = glowRadius, spread = glowRadius * GLOW_SPREAD, color = color, alpha = GLOW_ALPHA))
        .drawBehind {
            val ring = RingWidth.toPx()
            val outline = shape.createOutline(Size(size.width + ring, size.height + ring), layoutDirection, this)
            translate(-ring / 2, -ring / 2) { drawOutline(outline, color, style = Stroke(ring)) }
        }

/** Left out by TalkBack: for a sign between words, or words that what is around them already says. */
internal fun Modifier.notSpoken(): Modifier = semantics { hideFromAccessibility() }

/**
 * Read out by TalkBack as it appears and when it changes, though the focus is elsewhere. Not a
 * paneTitle: TalkBack then says that alone, and not which button the focus is on. Of several that
 * appear together it says only one, so [words] is for all there is to say, in the place of its own text.
 */
internal fun Modifier.announced(vararg words: String?): Modifier =
    semantics {
        liveRegion = LiveRegionMode.Polite
        val sentences = words.filterNot { it.isNullOrBlank() }
        if (sentences.isNotEmpty()) contentDescription = sentences.joinToString(" ") { if (it!!.last() in ".?!…") it else "$it." }
    }

/**
 * For anything a held OK opens, such as an item menu. The key is still down when
 * the menu takes focus, so without this its repeats and its release would press
 * the first entry. OK does nothing here until it has been pressed afresh.
 */
fun Modifier.ignoreHeldOk(): Modifier =
    composed {
        var pressedHere by remember { mutableStateOf(false) }
        onPreviewKeyEvent { event ->
            if (event.key !in OkKeys) return@onPreviewKeyEvent false
            if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) pressedHere = true
            !pressedHere
        }
    }

internal val OkKeys = setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter)
