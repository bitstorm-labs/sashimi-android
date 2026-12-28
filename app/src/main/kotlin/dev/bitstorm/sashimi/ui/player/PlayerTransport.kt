package dev.bitstorm.sashimi.ui.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.bitstorm.sashimi.R

/** The buttons in the middle of the picture on a phone or tablet, around [playPause]. */
@Composable
internal fun PlayerTransport(
    /** Null shows no previous and next. */
    episodes: EpisodeButtons?,
    onPreviousEpisode: () -> Unit,
    onNextEpisode: () -> Unit,
    onSkipBy: (deltaMs: Long) -> Unit,
    modifier: Modifier = Modifier,
    playPause: @Composable () -> Unit,
) = Row(
    modifier,
    // Five still fit across the narrowest phone.
    horizontalArrangement = Arrangement.spacedBy(if (episodes == null) 28.dp else 16.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    if (episodes != null) {
        TransportButton(
            Icons.Filled.SkipPrevious,
            stringResource(R.string.player_previous_episode),
            onPreviousEpisode,
            episodes.canPlayPrevious,
        )
    }
    TransportButton(Icons.Filled.Replay10, stringResource(R.string.player_rewind_10), { onSkipBy(-PlayerViewModel.SEEK_INCREMENT_MS) })
    playPause()
    TransportButton(Icons.Filled.Forward10, stringResource(R.string.player_forward_10), { onSkipBy(PlayerViewModel.SEEK_INCREMENT_MS) })
    if (episodes !=
        null
    ) {
        TransportButton(Icons.Filled.SkipNext, stringResource(R.string.player_next_episode), onNextEpisode, episodes.canPlayNext)
    }
}

@Composable
private fun TransportButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
) = IconButton(onClick, enabled = enabled) {
    Icon(icon, contentDescription = label, Modifier.size(40.dp), tint = Color.White.copy(alpha = if (enabled) 1f else 0.4f))
}
