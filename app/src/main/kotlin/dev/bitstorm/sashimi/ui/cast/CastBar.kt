package dev.bitstorm.sashimi.ui.cast

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.cast.CastPlayback
import dev.bitstorm.sashimi.core.cast.CastState
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiBackground
import dev.bitstorm.sashimi.ui.theme.SashimiCard
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.util.episodeLetters
import kotlinx.coroutines.delay

/** What plays on the TV, under every page while it does. Opens the controls. */
@Composable
internal fun CastBar(
    state: CastState,
    positionMs: () -> Long,
    onOpen: () -> Unit,
    onPlayPause: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
    picture: Any? = null,
) {
    val position = rememberPosition(positionMs)
    Surface(modifier.fillMaxWidth(), color = SashimiCard) {
        Column {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(onClickLabel = stringResource(R.string.cast_open), onClick = onOpen)
                    .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AsyncImage(
                    picture,
                    contentDescription = null,
                    Modifier.size(width = 71.dp, height = 40.dp).clip(RoundedCornerShape(6.dp)).background(SashimiBackground),
                    contentScale = ContentScale.Crop,
                )
                Column(Modifier.weight(1f)) {
                    val letters = episodeLetters()
                    val title = state.item?.let { CastPlayback.titlesOf(it, letters).first }.orEmpty()
                    Text(title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.CastConnected, contentDescription = null, Modifier.size(14.dp), tint = SashimiAccent)
                        Text(
                            castStatus(LocalResources.current, state),
                            color = SashimiTextSecondary,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                CastPlayPause(state, onPlayPause, size = 28)
                IconButton(onStop) { Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.cast_stop)) }
            }
            if (state.durationMs > 0) {
                LinearProgressIndicator(
                    progress = { (position.toFloat() / state.durationMs).coerceIn(0f, 1f) },
                    Modifier.fillMaxWidth().height(2.dp),
                    color = SashimiAccent,
                    trackColor = Color.White.copy(alpha = 0.12f),
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                )
            }
        }
    }
}

@Composable
internal fun CastPlayPause(
    state: CastState,
    onClick: () -> Unit,
    size: Int,
) {
    if (state.isLoading || state.isLost) {
        // As large as the button, so that nothing moves.
        IconButton(onClick = {}, enabled = false) {
            CircularProgressIndicator(Modifier.size((size * SPINNER_PART).dp), color = Color.White, strokeWidth = 3.dp)
        }
        return
    }
    IconButton(onClick) {
        Icon(
            if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
            contentDescription = stringResource(if (state.isPlaying) R.string.cast_pause else R.string.cast_play),
            Modifier.size(size.dp),
            tint = Color.White,
        )
    }
}

@Composable
private fun rememberPosition(positionMs: () -> Long): Long {
    var position by remember { mutableLongStateOf(positionMs()) }
    LaunchedEffect(positionMs) {
        while (true) {
            position = positionMs()
            delay(POSITION_POLL_MS)
        }
    }
    return position
}

private const val POSITION_POLL_MS = 1_000L
private const val SPINNER_PART = 0.7f
