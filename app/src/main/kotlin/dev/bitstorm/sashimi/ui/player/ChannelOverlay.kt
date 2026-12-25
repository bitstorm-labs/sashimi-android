package dev.bitstorm.sashimi.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PictureInPicture
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.bitstorm.sashimi.core.channels.OnAir
import dev.bitstorm.sashimi.core.channels.TunedChannel
import dev.bitstorm.sashimi.core.channels.programmeDetail
import dev.bitstorm.sashimi.core.channels.programmeTitle
import dev.bitstorm.sashimi.ui.channels.ChannelLogo
import dev.bitstorm.sashimi.ui.channels.ChannelTag
import dev.bitstorm.sashimi.ui.channels.NewRed
import dev.bitstorm.sashimi.ui.channels.ProgrammeBar
import dev.bitstorm.sashimi.ui.channels.clockTime
import dev.bitstorm.sashimi.ui.channels.minutesLeft
import dev.bitstorm.sashimi.ui.channels.rememberNow
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiLink
import dev.bitstorm.sashimi.ui.util.LocalImageUrls
import dev.bitstorm.sashimi.ui.util.rememberImageWidth
import java.time.Duration
import java.time.Instant

internal const val SECOND_MS = 1_000L
private const val MINUTE_MS = 60_000L
private const val LOW_SCREEN_DP = 480

/** "Paused", "4 min behind live", or null for who watches along. */
internal fun behindLive(
    isPaused: Boolean,
    behindMs: Long,
): String? {
    val minutes = behindMs / MINUTE_MS
    return when {
        isPaused -> "PAUSED"
        minutes > 0 -> "$minutes min behind live"
        else -> null
    }
}

/** How much of what is on is over. */
internal fun OnAir.progress(now: Instant): Float {
    val all = Duration.between(start, end).toMillis()
    return if (all <= 0) 0f else (Duration.between(start, now).toMillis().toFloat() / all).coerceIn(0f, 1f)
}

/** "7:00 PM – 7:30 PM · 12 min left". */
internal fun OnAir.times(
    now: Instant,
    use24Hour: Boolean,
): String {
    val left = minutesLeft(end, now)
    val times = "${clockTime(start, use24Hour)} – ${clockTime(end, use24Hour)}"
    return if (left > 0) "$times · $left min left" else times
}

/** What the phone lays over a channel: no scrubber and no skipping, but the way to the next one. */
@Composable
internal fun ChannelOverlay(
    channel: ChannelUi?,
    showsControls: Boolean,
    isPaused: Boolean,
    behindLiveMs: () -> Long,
    use24Hour: Boolean,
    onClose: () -> Unit,
    onPip: () -> Unit,
    onOpenSettings: () -> Unit,
    onChannel: (up: Boolean) -> Unit,
    playPause: @Composable () -> Unit,
) = Box(Modifier.fillMaxSize()) {
    AnimatedVisibility(showsControls, Modifier.fillMaxSize(), fadeIn(), fadeOut()) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)).safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(12.dp), Arrangement.SpaceBetween) {
                OverlayButton(Icons.Filled.Close, "Close", onClose)
                Row {
                    OverlayButton(Icons.Filled.PictureInPicture, "Picture in picture", onPip)
                    OverlayButton(Icons.Filled.Settings, "Settings", onOpenSettings)
                }
            }
            Box(Modifier.align(Alignment.Center)) { playPause() }
            Column(
                Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 16.dp)
                    .background(Color.Black.copy(alpha = 0.55f), CircleShape)
                    .padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                OverlayButton(Icons.Filled.KeyboardArrowUp, "Channel up") { onChannel(true) }
                Text(
                    "CH",
                    Modifier.clearAndSetSemantics {},
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
                OverlayButton(Icons.Filled.KeyboardArrowDown, "Channel down") { onChannel(false) }
            }
        }
    }
    val showsBar = channel != null && channel.upNext == null && (showsControls || channel.showsBar)
    AnimatedVisibility(showsBar, Modifier.align(Alignment.BottomCenter), fadeIn(), fadeOut()) {
        if (channel != null) PhoneBar(channel, isPaused, behindLiveMs, use24Hour)
    }
}

@Composable
private fun OverlayButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
) = IconButton(onClick) { Icon(icon, description, tint = Color.White) }

@Composable
private fun PhoneBar(
    channel: ChannelUi,
    isPaused: Boolean,
    behindLiveMs: () -> Long,
    use24Hour: Boolean,
) {
    // A phone on its side: any higher and it would lie over the pause button.
    val isLow = LocalConfiguration.current.screenHeightDp < LOW_SCREEN_DP
    Column(
        Modifier
            .safeDrawingPadding()
            .padding(horizontal = 16.dp, vertical = if (isLow) 4.dp else 16.dp)
            .widthIn(max = 640.dp)
            .fillMaxWidth()
            .background(Color.Black.copy(alpha = 0.78f), RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = if (isLow) 8.dp else 14.dp),
        Arrangement.spacedBy(if (isLow) 4.dp else 6.dp),
    ) { BarWords(channel, isPaused, behindLiveMs, use24Hour, isLow) }
}

@Composable
private fun BarWords(
    channel: ChannelUi,
    isPaused: Boolean,
    behindLiveMs: () -> Long,
    use24Hour: Boolean,
    isLow: Boolean,
) {
    val now = rememberNow(SECOND_MS)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        ChannelLogo(channel.channel, if (isLow) 24.dp else 32.dp)
        Text(
            channel.channel.name.uppercase(),
            Modifier.weight(1f),
            color = Color.White,
            fontSize = 15.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 1.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        behindLive(isPaused, behindLiveMs())?.let { Text(it, color = SashimiLink, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
    }
    val onAir = channel.onAir ?: return
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        ChannelTag("NOW", SashimiAccent, 10.sp)
        Text(
            onAir.title,
            Modifier.weight(1f, fill = false),
            color = Color.White,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (isLow) onAir.detail?.let { Small(it, 0.75f, Modifier.weight(1f, fill = false)) }
        if (onAir.isNew) ChannelTag("NEW", NewRed, 10.sp)
    }
    if (!isLow) onAir.detail?.let { Small(it, 0.75f) }
    ProgrammeBar(onAir.progress(now), 4.dp, Modifier.padding(vertical = 2.dp))
    val times = onAir.times(now, use24Hour)
    val next = onAir.nextTitle?.let { "Next: $it" + onAir.nextStart?.let { start -> " · ${clockTime(start, use24Hour)}" }.orEmpty() }
    if (isLow) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Small(times, 0.8f)
            next?.let { Small(it, 0.7f, Modifier.weight(1f)) }
        }
    } else {
        Small(times, 0.8f)
        next?.let { Small(it, 0.7f) }
    }
}

@Composable
private fun Small(
    text: String,
    alpha: Float,
    modifier: Modifier = Modifier,
) = Text(text, modifier, color = Color.White.copy(alpha = alpha), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)

/** Between two programmes: what comes, and when. */
@Composable
internal fun ChannelBreak(
    next: TunedChannel,
    use24Hour: Boolean,
    modifier: Modifier = Modifier,
) = Box(modifier.fillMaxSize().background(Color.Black)) {
    AsyncImage(
        LocalImageUrls.current.continueWatching(next.item, rememberImageWidth(640.dp)),
        contentDescription = null,
        Modifier.fillMaxSize(),
        contentScale = ContentScale.Crop,
        alpha = 0.35f,
    )
    Column(
        Modifier.align(Alignment.Center).padding(horizontal = 48.dp),
        Arrangement.spacedBy(8.dp),
        Alignment.CenterHorizontally,
    ) {
        ChannelLogo(next.channel, 48.dp)
        Text("Up next on ${next.channel.name}", color = Color.White.copy(alpha = 0.8f), fontSize = 15.sp, textAlign = TextAlign.Center)
        Text(
            next.item.programmeTitle,
            color = Color.White,
            fontSize = 26.sp,
            lineHeight = 31.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        next.item.programmeDetail?.let { Small(it, 0.8f) }
        Text(
            "Starts at ${clockTime(next.now.start, use24Hour)}",
            color = SashimiLink,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}
