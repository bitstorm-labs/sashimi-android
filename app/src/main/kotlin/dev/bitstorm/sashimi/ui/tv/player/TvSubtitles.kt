package dev.bitstorm.sashimi.ui.tv.player

import android.content.res.Resources
import android.util.TypedValue
import android.view.View
import android.view.accessibility.CaptioningManager
import androidx.annotation.OptIn
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.getSystemService
import androidx.media3.common.text.Cue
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
 * off, and above the controls while they show. A padding, because Media3's own
 * margin doesn't count for subtitles that name a line, as converted ones do.
 */
@OptIn(UnstableApi::class)
internal class TvSubtitles(
    private val view: PlayerView,
) {
    private val words = checkNotNull(view.subtitleView)

    /** What the words are laid out in: the picture, which can be smaller or larger than the screen. */
    private val picture: View = view.findViewById(R.id.exo_content_frame)

    /** The controls are over the foot of the picture. */
    var areCovered = false
        set(value) {
            if (field == value) return
            field = value
            place()
        }

    /** Shows [cues] in the place of the view's own. */
    fun show(cues: List<Cue>) = words.setCues(cues)

    init {
        // Posted: a padding set while things are being laid out is lost.
        picture.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> view.post(::place) }
    }

    private fun place() {
        if (picture.height == 0) return
        val clear = (if (areCovered) ControlsHeight else TvMargins.Vertical).toPx(view.resources)
        val padding = (clear - (view.height - picture.bottom)).coerceAtLeast(0)
        if (words.paddingBottom != padding) words.setPadding(0, 0, 0, padding)
        // Fixed, or they would shrink with the room they are given.
        val size = SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * minOf(picture.height, view.height) * viewersScale()
        words.setFixedTextSize(TypedValue.COMPLEX_UNIT_PX, size)
    }

    /** The size chosen in the TV's own caption settings. */
    private fun viewersScale(): Float =
        view.context
            .getSystemService<CaptioningManager>()
            ?.takeIf { it.isEnabled }
            ?.fontScale ?: 1f
}

private fun Dp.toPx(resources: Resources): Int = (value * resources.displayMetrics.density).roundToInt()
