package dev.bitstorm.sashimi.ui.cast

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.cast.CastHandBack
import dev.bitstorm.sashimi.core.cast.CastPlayback
import dev.bitstorm.sashimi.core.cast.CastState
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.playback.AudioTrack
import dev.bitstorm.sashimi.core.playback.QualityOption
import dev.bitstorm.sashimi.core.playback.ReceiverStream
import dev.bitstorm.sashimi.core.playback.SubtitleTrack
import dev.bitstorm.sashimi.ui.player.ChoiceChip
import dev.bitstorm.sashimi.ui.player.EpisodeButtons
import dev.bitstorm.sashimi.ui.player.PlayerScrubber
import dev.bitstorm.sashimi.ui.player.PlayerTransport
import dev.bitstorm.sashimi.ui.player.SettingsGroup
import dev.bitstorm.sashimi.ui.player.SkipCountdownPill
import dev.bitstorm.sashimi.ui.player.UpNextScreen
import dev.bitstorm.sashimi.ui.player.UpNextUi
import dev.bitstorm.sashimi.ui.player.menuText
import dev.bitstorm.sashimi.ui.player.shownName
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiBackground
import dev.bitstorm.sashimi.ui.theme.SashimiCard
import dev.bitstorm.sashimi.ui.theme.SashimiCaution
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.util.asString
import dev.bitstorm.sashimi.ui.util.episodeLetters

/** The controls of what plays on the TV: this device is its remote. */
@Composable
internal fun CastScreen(
    playback: CastPlayback,
    showsEpisodes: Boolean,
    onClose: () -> Unit,
    /** It goes on here, in the player. */
    onBackHere: (CastHandBack) -> Unit,
    /** A picture's address, for the image loader. */
    pictureOf: (serverId: String, item: BaseItemDto) -> Any?,
) {
    val state by playback.state.collectAsStateWithLifecycle()
    val close by rememberUpdatedState(onClose)
    val backHere by rememberUpdatedState(onBackHere)
    LifecycleStartEffect(playback) {
        playback.setShown(true)
        onStopOrDispose { playback.setShown(false) }
    }
    val isOver = state == null
    LaunchedEffect(isOver) {
        if (isOver) playback.handedBack()?.let(backHere) ?: close()
    }
    val current = state ?: return Box(Modifier.fillMaxSize().background(SashimiBackground))
    val picture = remember(current.serverId, current.item) { current.item?.let { pictureOf(current.serverId, it) } }
    CastControls(
        state = current,
        positionMs = { playback.positionMs },
        showsEpisodes = showsEpisodes,
        picture = picture,
        actions =
            remember(playback) {
                CastActions(
                    close = { close() },
                    stop = { playback.stop(bringsBack = true) },
                    playPause = playback::playPause,
                    seekTo = playback::seekTo,
                    skipBy = playback::skipBy,
                    previous = playback::playPrevious,
                    next = playback::playNext,
                    skipSegment = playback::skipSegment,
                    quality = playback::selectQuality,
                    audio = playback::selectAudio,
                    subtitle = playback::selectSubtitle,
                )
            },
    )
    current.upNext?.let { upNext ->
        UpNextScreen(
            upNext = UpNextUi(upNext, artwork = remember(upNext.episode.id) { pictureOf(current.serverId, upNext.episode) }),
            onPlay = playback::playUpNext,
            onSkip = playback::skipUpNext,
            onCancel = playback::cancelUpNext,
            onReplay = playback::replay,
            onDone = { playback.stop(bringsBack = false) },
        )
    }
}

internal class CastActions(
    val close: () -> Unit = {},
    val stop: () -> Unit = {},
    val playPause: () -> Unit = {},
    val seekTo: (Long) -> Unit = {},
    val skipBy: (Long) -> Unit = {},
    val previous: () -> Unit = {},
    val next: () -> Unit = {},
    val skipSegment: () -> Unit = {},
    val quality: (QualityOption) -> Unit = {},
    val audio: (AudioTrack) -> Unit = {},
    val subtitle: (SubtitleTrack) -> Unit = {},
)

@Composable
internal fun CastControls(
    state: CastState,
    positionMs: () -> Long,
    showsEpisodes: Boolean,
    actions: CastActions,
    picture: Any? = null,
) {
    var isSettingsOpen by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().background(SashimiBackground)) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(actions.close) {
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = stringResource(R.string.cast_close), tint = Color.White)
                }
                Row(
                    Modifier.weight(1f).padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.CastConnected, contentDescription = null, Modifier.size(20.dp), tint = SashimiAccent)
                    Text(
                        castStatus(LocalResources.current, state),
                        color = Color.White,
                        fontSize = 14.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton({ isSettingsOpen = true }) {
                    Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.cast_settings), tint = Color.White)
                }
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                // A phone on its side has no room for the picture above the controls.
                if (maxWidth > maxHeight && maxHeight < 560.dp) {
                    Row(
                        Modifier.fillMaxSize().padding(horizontal = 24.dp),
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Picture(picture, Modifier.weight(0.8f))
                        Column(
                            Modifier.weight(1f).fillMaxHeight(),
                            verticalArrangement = Arrangement.SpaceEvenly,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) { Controls(state, positionMs, showsEpisodes, actions) }
                    }
                } else {
                    Column(
                        Modifier
                            .align(Alignment.Center)
                            .widthIn(max = 640.dp)
                            .fillMaxHeight()
                            .padding(horizontal = 24.dp),
                        verticalArrangement = Arrangement.SpaceEvenly,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Picture(picture, Modifier.fillMaxWidth().weight(1f, fill = false))
                        Controls(state, positionMs, showsEpisodes, actions)
                    }
                }
            }
        }
        state.skipSegment?.let {
            SkipCountdownPill(
                segment = it,
                positionMs = positionMs,
                onClick = actions.skipSegment,
                modifier = Modifier.align(Alignment.BottomEnd).safeDrawingPadding().padding(24.dp),
            )
        }
    }
    if (isSettingsOpen) {
        Dialog({ isSettingsOpen = false }) {
            CastSettings(state, actions) { isSettingsOpen = false }
        }
    }
}

@Composable
private fun Picture(
    picture: Any?,
    modifier: Modifier,
) {
    val shape = RoundedCornerShape(16.dp)
    Box(modifier, contentAlignment = Alignment.Center) {
        AsyncImage(
            picture,
            contentDescription = null,
            Modifier
                .aspectRatio(16f / 9f)
                .shadow(16.dp, shape)
                .clip(shape)
                .background(SashimiCard),
            contentScale = ContentScale.Crop,
        )
    }
}

@Composable
private fun Controls(
    state: CastState,
    positionMs: () -> Long,
    showsEpisodes: Boolean,
    actions: CastActions,
) {
    val letters = episodeLetters()
    val (title, subtitle) = remember(state.item, letters) { state.item?.let { CastPlayback.titlesOf(it, letters) } ?: ("" to null) }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            title,
            color = Color.White,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        subtitle?.let {
            Text(
                it,
                color = SashimiTextSecondary,
                fontSize = 15.sp,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (state.lacksSubtitle) Text(stringResource(R.string.cast_no_subtitle), color = SashimiCaution, fontSize = 13.sp)
    }
    val episodes = EpisodeButtons(state.neighbours.previous != null, state.neighbours.next != null)
    PlayerTransport(
        episodes.takeIf { showsEpisodes && state.item?.seriesId != null },
        onPreviousEpisode = actions.previous,
        onNextEpisode = actions.next,
        onSkipBy = actions.skipBy,
    ) { CastPlayPause(state, actions.playPause, size = 56) }
    // Built anew for another title, or it would show the length of the last one for a moment.
    androidx.compose.runtime.key(state.itemId) {
        PlayerScrubber(
            chapters = state.chapters,
            currentMs = positionMs,
            totalMs = { state.durationMs },
            onSeek = actions.seekTo,
            onHeld = {},
            modifier = Modifier.fillMaxWidth(),
        )
    }
    OutlinedButton(actions.stop, Modifier.heightIn(min = 48.dp)) {
        Text(stringResource(R.string.cast_stop), color = Color.White)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CastSettings(
    state: CastState,
    actions: CastActions,
    onDone: () -> Unit,
) {
    Surface(shape = RoundedCornerShape(16.dp), color = SashimiCard) {
        Column(
            Modifier.fillMaxWidth().padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // No TV is sent more than 1080p, so 4K isn't on offer. Picked in the player, it means the best there is.
            val offered = remember { QualityOption.entries.filter { (it.maxBitrate ?: 0) <= ReceiverStream().maxBitrate } }
            val current = state.quality.takeIf { it in offered } ?: QualityOption.AUTO
            val (low, usual) = offered.partition { it.lowBandwidth }

            @Composable
            fun chips(options: List<QualityOption>) =
                options.forEach {
                    ChoiceChip(it.menuText().asString(), selected = current == it) {
                        actions.quality(it)
                        onDone()
                    }
                }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SettingsGroup(Icons.Filled.Settings, stringResource(R.string.cast_quality)) { chips(usual) }
                Text(stringResource(R.string.cast_quality_low), color = SashimiTextSecondary, fontSize = 12.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { chips(low) }
            }
            if (state.audioTracks.size > 1) {
                SettingsGroup(Icons.AutoMirrored.Filled.VolumeUp, stringResource(R.string.cast_audio)) {
                    state.audioTracks.forEach { track ->
                        ChoiceChip(track.shownName(LocalContext.current.resources), selected = state.selectedAudioIndex == track.index) {
                            actions.audio(track)
                            onDone()
                        }
                    }
                }
            }
            if (state.subtitleTracks.size > 1) {
                SettingsGroup(Icons.Filled.Subtitles, stringResource(R.string.cast_subtitles)) {
                    state.subtitleTracks.forEach { track ->
                        ChoiceChip(track.shownName(LocalContext.current.resources), selected = state.selectedSubtitleIndex == track.index) {
                            actions.subtitle(track)
                            onDone()
                        }
                    }
                }
            }
        }
    }
}
