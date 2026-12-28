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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.bitstorm.sashimi.R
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
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.asString
import dev.bitstorm.sashimi.ui.util.episodeLetters
import dev.bitstorm.sashimi.ui.util.rememberImageWidth
import dev.bitstorm.sashimi.ui.util.uiText
import java.time.Duration
import java.time.Instant

internal const val SECOND_MS = 1_000L
private const val MINUTE_MS = 60_000L
private const val LOW_SCREEN_DP = 480

/** "Paused", "4 min behind live", or null for who watches along. */
internal fun behindLive(
    isPaused: Boolean,
    behindMs: Long,
): UiText? {
    val minutes = (behindMs / MINUTE_MS).toInt()
    return when {
        isPaused -> uiText(R.string.player_channel_paused)
        minutes > 0 -> uiText(R.string.player_channel_behind_live, minutes)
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
): UiText {
    val left = minutesLeft(end, now)
    val times = "${clockTime(start, use24Hour)} – ${clockTime(end, use24Hour)}"
    return if (left > 0) uiText(R.string.player_channel_times_left, times, left) else UiText.Raw(times)
}

/** "Next: Late Film · 7:30 PM", or null when nothing follows. */
internal fun OnAir.nextLine(use24Hour: Boolean): UiText? {
    val title = nextTitle ?: return null
    val start = nextStart ?: return uiText(R.string.player_channel_next, title)
    return uiText(R.string.player_channel_next_at, title, clockTime(start, use24Hour))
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
                OverlayButton(Icons.Filled.Close, stringResource(R.string.common_close), onClose)
                Row {
                    OverlayButton(Icons.Filled.PictureInPicture, stringResource(R.string.player_pip), onPip)
                    OverlayButton(Icons.Filled.Settings, stringResource(R.string.player_settings), onOpenSettings)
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
                OverlayButton(Icons.Filled.KeyboardArrowUp, stringResource(R.string.player_channel_up)) { onChannel(true) }
                Text(
                    stringResource(R.string.player_channel_abbreviation),
                    Modifier.clearAndSetSemantics {},
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
                OverlayButton(Icons.Filled.KeyboardArrowDown, stringResource(R.string.player_channel_down)) { onChannel(false) }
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
        behindLive(
            isPaused,
            behindLiveMs(),
        )?.let { Text(it.asString(), color = SashimiLink, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
    }
    val onAir = channel.onAir ?: return
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        ChannelTag(stringResource(R.string.player_channel_tag_now), SashimiAccent, 10.sp)
        Text(
            onAir.title,
            Modifier.weight(1f, fill = false),
            color = Color.White,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (isLow) onAir.detail?.let { Small(it.words(episodeLetters()), 0.75f, Modifier.weight(1f, fill = false)) }
        if (onAir.isNew) ChannelTag(stringResource(R.string.player_channel_tag_new), NewRed, 10.sp)
    }
    if (!isLow) onAir.detail?.let { Small(it.words(episodeLetters()), 0.75f) }
    ProgrammeBar(onAir.progress(now), 4.dp, Modifier.padding(vertical = 2.dp))
    val times = onAir.times(now, use24Hour).asString()
    val next = onAir.nextLine(use24Hour)?.asString()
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
        Text(
            stringResource(R.string.player_channel_up_next_on, next.channel.name),
            color = Color.White.copy(alpha = 0.8f),
            fontSize = 15.sp,
            textAlign = TextAlign.Center,
        )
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
        next.item.programmeDetail?.let { Small(it.words(episodeLetters()), 0.8f) }
        Text(
            stringResource(R.string.player_channel_starts_at, clockTime(next.now.start, use24Hour)),
            color = SashimiLink,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}
