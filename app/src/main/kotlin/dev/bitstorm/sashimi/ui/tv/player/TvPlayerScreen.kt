package dev.bitstorm.sashimi.ui.tv.player

import android.app.Application
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.ui.PlayerView
import dev.bitstorm.sashimi.core.playback.PlayerMenu
import dev.bitstorm.sashimi.core.playback.QualityOption
import dev.bitstorm.sashimi.core.playback.VideoViewMode
import dev.bitstorm.sashimi.core.playback.VideoViewModeStore
import dev.bitstorm.sashimi.core.remote.RemoteCommand
import dev.bitstorm.sashimi.core.trickplay.TrickplayMath
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.herotrailer.DetailAmbience
import dev.bitstorm.sashimi.ui.nav.PlayerRoute
import dev.bitstorm.sashimi.ui.player.PlayerUiState
import dev.bitstorm.sashimi.ui.player.PlayerViewModel
import dev.bitstorm.sashimi.ui.player.SpeedOptions
import dev.bitstorm.sashimi.ui.player.TrickplayCell
import dev.bitstorm.sashimi.ui.player.UpNextScreen
import dev.bitstorm.sashimi.ui.player.ViewModeResize
import dev.bitstorm.sashimi.ui.player.rememberTrickplaySheet
import dev.bitstorm.sashimi.ui.theme.SashimiBackground
import dev.bitstorm.sashimi.ui.tv.TvMargins
import dev.bitstorm.sashimi.ui.tv.focus.TvButton
import dev.bitstorm.sashimi.ui.tv.focus.TvButtonStyle
import dev.bitstorm.sashimi.ui.tv.focus.TvFirstFocus
import dev.bitstorm.sashimi.ui.tv.focus.TvMenuRow
import dev.bitstorm.sashimi.ui.util.ImageUrlBuilder
import dev.bitstorm.sashimi.ui.util.LocalImageUrls
import kotlinx.coroutines.flow.first

/** The player on a TV: the phone's view model, driven by a remote. No picture-in-picture, which Google's TV rules bar. */
@OptIn(UnstableApi::class)
@Composable
fun TvPlayerScreen(
    route: PlayerRoute,
    onExit: () -> Unit,
) {
    val client = remember(route.serverId) { ServiceLocator.playbackClientFor(route.serverId) }
    if (client == null) {
        ServerUnavailable(onExit)
        return
    }
    val app = LocalContext.current.applicationContext as Application
    val vm: PlayerViewModel =
        viewModel(
            factory =
                PlayerViewModel.Factory(
                    app,
                    client,
                    route.itemId,
                    route.startFromBeginning,
                    route.trailerItemId,
                    route.downloadServerId,
                ),
        )
    val state by vm.state.collectAsStateWithLifecycle()
    val item by vm.item.collectAsStateWithLifecycle()
    val track by vm.trickplay.collectAsStateWithLifecycle()
    val use24Hour by ServiceLocator.appSettings.use24HourTime.collectAsStateWithLifecycle()
    val viewModes = ServiceLocator.appSettings.videoViewModes
    val sessionViewMode by viewModes.sessionMode.collectAsStateWithLifecycle()
    val defaultViewMode by viewModes.defaultMode.collectAsStateWithLifecycle()
    val viewMode = VideoViewModeStore.resolve(sessionViewMode, defaultViewMode)

    // Every way into the player ends up here, a deep link included.
    LaunchedEffect(Unit) { DetailAmbience.stopForPlayback() }
    LaunchedEffect(state.playbackEnded) { if (state.playbackEnded) onExit() }
    StopFromServer(route.serverId, onExit)
    PauseWhenLeft(vm)

    val clock = remember(vm) { TvPlayerClock({ vm.absolutePositionMs }, { vm.absoluteDurationMs }) }
    val actions =
        TvPlayerActions(
            onTogglePlayPause = { Util.handlePlayPauseButtonAction(vm.player) },
            onSkipBy = vm::skipBy,
            onSeekTo = vm::seekToAbsolute,
            onPlay = { Util.handlePlayButtonAction(vm.player) },
            onSkipSegment = vm::skipCurrentSegment,
            onRetry = vm::retryPlayback,
            onExit = onExit,
        )
    val images = remember(client) { ImageUrlBuilder { client } }
    CompositionLocalProvider(LocalImageUrls provides images) {
        TvPlayer(
            state = state,
            item = item,
            clock = clock,
            actions = actions,
            use24Hour = use24Hour,
            menuRows = { menu ->
                when (menu) {
                    PlayerMenu.INFO -> emptyList()
                    PlayerMenu.SPEED -> speedRows(state, vm::setSpeed)
                    PlayerMenu.SUBTITLES -> subtitleRows(state, vm::selectSubtitle)
                    PlayerMenu.QUALITY -> qualityRows(state, vm::selectQuality)
                    PlayerMenu.VIEW_MODE -> viewModeRows(viewMode, defaultViewMode, viewModes::selectForSession, viewModes::useForAllVideos)
                    PlayerMenu.AUDIO ->
                        state.audioTracks.map { track ->
                            TvMenuRow(track.displayName, isCurrent = track.index == state.selectedAudioIndex) { vm.selectAudioTrack(track) }
                        }
                }
            },
            scrubPicture = { positionMs ->
                track?.let { trickplay ->
                    val frame = TrickplayMath.frameAt(trickplay.info, positionMs)
                    rememberTrickplaySheet(client, trickplay, frame.sheetIndex)?.let { sheet ->
                        val shape = trickplay.info.width.toFloat() / trickplay.info.height
                        TrickplayCell(sheet, frame.cell, Modifier.align(Alignment.Center).aspectRatio(shape))
                    }
                }
            },
            upNext = {
                state.upNext?.let {
                    UpNextScreen(it, vm::playUpNext, vm::skipUpNext, vm::cancelUpNext, vm::replayEnded, onExit, sideMargin = TvMargins.Side)
                }
            },
            video = {
                AndroidView(
                    factory = { context ->
                        PlayerView(context).apply {
                            player = vm.player
                            useController = false
                            setShutterBackgroundColor(android.graphics.Color.BLACK)
                            // Focus belongs to the screen around it.
                            isFocusable = false
                            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                        }
                    },
                    update = {
                        it.resizeMode = ViewModeResize.resizeModeFor(viewMode, inPip = false)
                        // Only while it plays: a TV left paused should reach its screen saver.
                        it.keepScreenOn = keepsScreenOn(state)
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            },
        )
    }
}

/** Playing, or about to: loading and switching quality count, a pause or an error doesn't. */
internal fun keepsScreenOn(state: PlayerUiState): Boolean = state.error == null && (state.isLoading || !state.showPlayButton)

internal fun speedRows(
    state: PlayerUiState,
    onSpeed: (Float) -> Unit,
): List<TvMenuRow> =
    SpeedOptions.map { speed ->
        TvMenuRow(if (speed == 1f) "1×" else "$speed×", isCurrent = speed == state.speed) { onSpeed(speed) }
    }

/** Empty when "Off" is the only choice: a menu of one is no menu. */
internal fun subtitleRows(
    state: PlayerUiState,
    onSubtitle: (Int) -> Unit,
): List<TvMenuRow> =
    state.subtitleTracks.takeIf { it.size > 1 }.orEmpty().map { track ->
        val index = if (track.isOff) PlayerUiState.OFF_SUBTITLE else track.index
        TvMenuRow(track.displayName, isCurrent = index == state.selectedSubtitleIndex) { onSubtitle(index) }
    }

internal fun qualityRows(
    state: PlayerUiState,
    onQuality: (QualityOption) -> Unit,
): List<TvMenuRow> {
    val (low, usual) = QualityOption.entries.partition { it.lowBandwidth }
    return (usual + low).map { quality ->
        TvMenuRow(
            quality.menuLabel,
            isCurrent = quality == state.selectedQuality,
            startsGroup = quality == low.firstOrNull(),
        ) { onQuality(quality) }
    }
}

internal fun viewModeRows(
    current: VideoViewMode,
    default: VideoViewMode,
    onPick: (VideoViewMode) -> Unit,
    onUseForAll: () -> Unit,
): List<TvMenuRow> {
    val modes = VideoViewMode.entries.map { mode -> TvMenuRow(mode.label, isCurrent = mode == current) { onPick(mode) } }
    // Nothing to do once the current one already is the default.
    return if (current == default) modes else modes + TvMenuRow("Use for All Videos", startsGroup = true, onClick = onUseForAll)
}

/**
 * Stop from the server's dashboard leaves as Back does. Only for the active
 * server's titles, the one the socket belongs to, and only once: a second Stop
 * must not close the page underneath.
 */
@Composable
private fun StopFromServer(
    serverId: String?,
    onExit: () -> Unit,
) {
    val exit by rememberUpdatedState(onExit)
    LaunchedEffect(serverId) {
        if (serverId != null) return@LaunchedEffect
        ServiceLocator.remoteControl.commands.first { it == RemoteCommand.Stop }
        exit()
    }
}

/** The player belongs to the view model, so leaving the app doesn't stop it by itself. */
@OptIn(UnstableApi::class)
@Composable
private fun PauseWhenLeft(vm: PlayerViewModel) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, vm) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_STOP) {
                    vm.player.pause()
                    // The Up Next countdown must not play the next episode to nobody.
                    vm.onBackgrounded()
                }
                if (event == Lifecycle.Event.ON_START) vm.onForegrounded()
            }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
}

@Composable
private fun ServerUnavailable(onExit: () -> Unit) =
    Column(
        Modifier.fillMaxSize().background(SashimiBackground),
        Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
        Alignment.CenterHorizontally,
    ) {
        val close = remember { FocusRequester() }
        TvFirstFocus(close)
        Text(
            "The saved session for this title's server is unavailable. Reconnect it in Settings, then try again.",
            Modifier.widthIn(max = 560.dp),
            color = Color.White,
            fontSize = 18.sp,
            lineHeight = 24.sp,
            textAlign = TextAlign.Center,
        )
        TvButton("Close", onExit, Modifier.focusRequester(close), style = TvButtonStyle.Large)
    }
