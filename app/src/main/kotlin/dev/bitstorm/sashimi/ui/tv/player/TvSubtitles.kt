package dev.bitstorm.sashimi.ui.tv.player

import android.content.res.Resources
import android.util.TypedValue
import android.view.View
import android.view.accessibility.CaptioningManager
import androidx.annotation.OptIn
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.getSystemService
import androidx.core.view.children
import androidx.core.view.updatePadding
import androidx.media3.common.Player
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import androidx.media3.ui.R
import androidx.media3.ui.SubtitleView
import dev.bitstorm.sashimi.ui.tv.TvMargins
import kotlin.math.roundToInt

/** Just above the buttons row. */
private val ControlsHeight = 153.dp

/**
 * Keeps a [PlayerView]'s subtitles off the foot of the screen, which a TV may cut
 * off, and above the controls while they show.
 *
 * Text is given less room, from below: Media3's own margin doesn't count for
 * subtitles that name a line, as converted ones do. The room is taken inside the
 * view that draws, whose full height styled text is sized by. An image (PGS,
 * VobSub, DVB) would be squashed by it, so those are laid out against it and
 * moved up instead.
 */
@OptIn(UnstableApi::class)
internal class TvSubtitles(
    private val view: PlayerView,
) {
    private val words = checkNotNull(view.subtitleView)

    /** What the words are laid out in: the picture, which can be smaller or larger than the screen. */
    private val picture: View = view.findViewById(R.id.exo_content_frame)

    private var cues = emptyList<Cue>()

    /** The controls are over the foot of the picture. */
    var areCovered = false
        set(value) {
            if (field == value) return
            field = value
            place()
        }

    /** After the view's own listener, which sets them as they come. */
    private val listener =
        object : Player.Listener {
            override fun onCues(cueGroup: CueGroup) = show(cueGroup.cues)
        }

    init {
        // Posted: a padding set while things are being laid out is lost.
        picture.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> view.post(::place) }
        view.addOnAttachStateChangeListener(
            object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {
                    val player = view.player ?: return
                    player.addListener(listener)
                    show(player.currentCues.cues)
                }

                override fun onViewDetachedFromWindow(v: View) {
                    view.player?.removeListener(listener)
                }
            },
        )
    }

    /** Shows [cues] in the place of the view's own. */
    fun show(cues: List<Cue>) {
        this.cues = cues
        place()
    }

    private fun place() {
        val height = picture.height
        if (height == 0) return
        val clear = (if (areCovered) ControlsHeight else TvMargins.Vertical).toPx(view.resources)
        val padding = (clear - (view.height - picture.bottom)).coerceIn(0, height - 1)
        words.children.forEach { it.updatePadding(bottom = padding) }
        // Fixed, or it would shrink with the room it is given.
        val size = SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * minOf(height, view.height) * viewersScale()
        words.setFixedTextSize(TypedValue.COMPLEX_UNIT_PX, size)
        words.setCues(movedUp(cues, picture.width, height, -picture.top, padding))
    }

    /** The size chosen in the TV's own caption settings. */
    private fun viewersScale(): Float =
        view.context
            .getSystemService<CaptioningManager>()
            ?.takeIf { it.isEnabled }
            ?.fontScale ?: 1f
}

private fun Dp.toPx(resources: Resources): Int = (value * resources.displayMetrics.density).roundToInt()

/**
 * [cues] with the images among them clear of the lowest [padding] pixels, in their
 * own shape. Those in the lower half move together, as far as the lowest needs to
 * and the highest can; those above stay. Media3 measures an image's place and
 * height by the room without the padding, so both are given in those terms.
 * A zoomed picture has its first [hidden] pixels above the screen.
 */
@OptIn(UnstableApi::class)
private fun movedUp(
    cues: List<Cue>,
    width: Int,
    height: Int,
    hidden: Int,
    padding: Int,
): List<Cue> {
    if (padding == 0 || cues.none { it.bitmap != null }) return cues
    val spans = cues.map { it.imageSpan(width, height) }
    val low = spans.filterNotNull().filter { (it.start + it.endInclusive) / 2 > height / 2f }
    val room = (height - padding).toFloat()
    val up =
        if (low.isEmpty()) {
            0f
        } else {
            (low.maxOf { it.endInclusive } - room).coerceIn(
                0f,
                (
                    low.minOf { it.start } -
                        hidden.coerceAtLeast(0)
                ).coerceAtLeast(0f),
            )
        }
    return cues.zip(spans) { cue, span ->
        if (span == null) return@zip cue
        val top = if (span in low) span.start - up else span.start
        cue
            .buildUpon()
            .setLine(top / room, Cue.LINE_TYPE_FRACTION)
            .setLineAnchor(Cue.ANCHOR_TYPE_START)
            .setBitmapHeight((span.endInclusive - span.start) / room)
            .build()
    }
}

/** From the top to the foot of an image, in pixels of a picture [width] by [height]; null for text. */
@OptIn(UnstableApi::class)
private fun Cue.imageSpan(
    width: Int,
    height: Int,
): ClosedFloatingPointRange<Float>? {
    val image = bitmap ?: return null
    val tall = if (bitmapHeight != Cue.DIMEN_UNSET) height * bitmapHeight else width * size * image.height / image.width
    val anchor = height * line
    val top =
        when (lineAnchor) {
            Cue.ANCHOR_TYPE_END -> anchor - tall
            Cue.ANCHOR_TYPE_MIDDLE -> anchor - tall / 2
            else -> anchor
        }
    return top..top + tall
}
