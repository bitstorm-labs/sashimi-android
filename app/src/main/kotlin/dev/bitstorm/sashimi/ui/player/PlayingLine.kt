package dev.bitstorm.sashimi.ui.player

import android.os.Build
import android.view.Display
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.playback.BadgeWords
import dev.bitstorm.sashimi.core.playback.PictureRange
import dev.bitstorm.sashimi.core.playback.PlayingBadges

private val Room = 8.dp

/** The line for what [state] plays on a screen that shows [display]. */
internal fun playingBadges(
    state: PlayerUiState,
    display: Set<PictureRange>,
): PlayingBadges = PlayingBadges.make(state.playing.copy(display = display, speed = state.speed))

/**
 * "4K · Dolby Vision · Atmos" on one line, shorter where there is no room for all of it. Nothing with nothing to say.
 * The screen is asked again whenever the controls come up.
 */
@Composable
internal fun PlayingLine(
    state: PlayerUiState,
    modifier: Modifier = Modifier,
    display: Set<PictureRange> = rememberDisplayRanges(),
) {
    val badges = playingBadges(state, display)
    val resources = LocalResources.current
    val words =
        BadgeWords(
            mono = resources.getString(R.string.player_sound_mono),
            stereo = resources.getString(R.string.player_sound_stereo),
            surround = { resources.getString(R.string.player_sound_surround, it) },
            speed = { resources.getString(R.string.player_speed_spoken, it) },
        )
    val lengths =
        PlayingBadges.Detail.entries
            .mapNotNull { badges.text(words, it) }
            .distinct()
    if (lengths.isEmpty()) return
    val style = LocalTextStyle.current.merge(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum")
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier, contentAlignment = Alignment.CenterEnd) {
        val room = constraints.maxWidth - with(LocalDensity.current) { (Room * 2).roundToPx() }
        val text = lengths.firstOrNull { measurer.measure(it, style, maxLines = 1, softWrap = false).size.width <= room } ?: lengths.last()
        val spoken = badges.spoken(words)
        Text(
            text,
            Modifier
                .background(Color.White.copy(alpha = 0.18f), CircleShape)
                .padding(horizontal = Room, vertical = 2.dp)
                .clearAndSetSemantics { contentDescription = spoken },
            color = Color.White,
            style = style,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The ranges the screen the player is on can show now. */
@Composable
internal fun rememberDisplayRanges(): Set<PictureRange> {
    val view = LocalView.current
    val configuration = LocalConfiguration.current
    return remember(view, configuration) { view.display?.let(::displayRanges).orEmpty() }
}

/** Since Android 14 a screen's types go with its mode; the older list leaves out those the viewer switched off. */
@Suppress("DEPRECATION")
private fun displayRanges(display: Display): Set<PictureRange> {
    val listed = display.hdrCapabilities?.supportedHdrTypes
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return PictureRange.ofDisplay(listed ?: IntArray(0))
    val mode = PictureRange.ofDisplay(display.mode.supportedHdrTypes)
    return if (listed == null) mode else mode intersect PictureRange.ofDisplay(listed)
}
