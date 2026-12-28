package dev.bitstorm.sashimi.ui.player

import android.app.Activity
import android.os.Build
import android.util.Log
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPicture
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import dev.bitstorm.sashimi.MainActivity
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.model.MediaSegmentDto
import dev.bitstorm.sashimi.core.playback.AudioTrack
import dev.bitstorm.sashimi.core.playback.PictureRange
import dev.bitstorm.sashimi.core.playback.PlayerChapter
import dev.bitstorm.sashimi.core.playback.QualityOption
import dev.bitstorm.sashimi.core.playback.SkipCountdown
import dev.bitstorm.sashimi.core.playback.StreamInfo
import dev.bitstorm.sashimi.core.playback.StreamMethod
import dev.bitstorm.sashimi.core.playback.VideoViewMode
import dev.bitstorm.sashimi.core.playback.VideoViewModeStore
import dev.bitstorm.sashimi.core.remote.RemoteCommand
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.cast.CastButton
import dev.bitstorm.sashimi.ui.cast.LookForTvs
import dev.bitstorm.sashimi.ui.channels.NoRemindersFor
import dev.bitstorm.sashimi.ui.theme.SashimiAccentUnderWhite
import dev.bitstorm.sashimi.ui.theme.SashimiCaution
import dev.bitstorm.sashimi.ui.theme.SashimiSuccess
import dev.bitstorm.sashimi.ui.theme.SashimiWarning
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.asString
import dev.bitstorm.sashimi.ui.util.findActivity
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

internal val SpeedOptions = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)

/**
 * Full-screen Media3 player route. Custom chrome (Media3's built-in controller
 * is disabled) ported from MobilePlayerView: tap toggles a 5s auto-hiding
 * overlay with a close button, title/subtitle, the stream-info chip, a settings
 * sheet (Quality / Audio / Subtitles / Speed / View Mode), a Skip Intro/Credits button, PiP,
 * and transport controls. Auto-play-next and resume are driven by the VM.
 */
@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    itemId: String,
    startFromBeginning: Boolean,
    trailerItemId: String?,
    onExit: () -> Unit,
    /** The item's saved server when it is not the active one; see [dev.bitstorm.sashimi.ui.nav.PlayerRoute.serverId]. */
    serverId: String? = null,
    /** Whose download to play; see [dev.bitstorm.sashimi.ui.nav.PlayerRoute.downloadServerId]. */
    downloadServerId: String? = null,
    /** Watches this channel; see [dev.bitstorm.sashimi.ui.nav.PlayerRoute.channelId]. */
    channelId: String? = null,
) {
    // Resolved once per route: a title from another server plays through that
    // server's own client and never repoints the shared one or switches servers.
    // Offline a route can't say whose download plays, and it may not be the active server's.
    val downloadFrom =
        remember(itemId, serverId, downloadServerId) {
            val saysNothing = serverId == null && downloadServerId == null && trailerItemId == null && channelId == null
            if (saysNothing) ServiceLocator.downloadServerFor(itemId) else downloadServerId
        }
    val client = remember(serverId, downloadFrom) { ServiceLocator.playbackClientFor(serverId, downloadFrom) }
    if (client == null) {
        PlayerServerUnavailable(onExit)
        return
    }
    val app = rememberActivity().application
    var startOver by rememberStartOver(startFromBeginning)
    val vm: PlayerViewModel =
        viewModel(
            key = "player-${serverId ?: "active"}-$itemId-${trailerItemId ?: ""}-${channelId ?: ""}",
            factory =
                PlayerViewModel.Factory(
                    app,
                    client,
                    itemId,
                    startOver,
                    trailerItemId,
                    downloadFrom,
                    channelId = channelId,
                    serverId = ServiceLocator.playbackServerId(serverId, downloadFrom),
                ),
        )
    val state by vm.state.collectAsStateWithLifecycle()
    val chapters by vm.chapters.collectAsStateWithLifecycle()

    LaunchedEffect(state.playbackEnded) {
        if (state.playbackEnded) onExit()
    }
    val hasStarted = !state.isLoading && state.error == null
    LaunchedEffect(hasStarted) { if (hasStarted) startOver = false }

    // Stop from the server dashboard (#161) leaves exactly as the close button
    // does: popping the route clears the VM, whose onCleared saves the position
    // and reports the stop. Only for the active server's titles, the one the
    // socket belongs to. first(): a second Stop must not pop the screen below.
    val exit by rememberUpdatedState(onExit)
    LaunchedEffect(serverId) {
        if (serverId != null) return@LaunchedEffect
        ServiceLocator.remoteControl.commands.first { it == RemoteCommand.Stop }
        exit()
    }

    if (vm.canCast) ServiceLocator.casting?.let { LookForTvs(it.devices) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // In front, and not on the way out to the TV's controls: those bring it back themselves.
    LaunchedEffect(vm, lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { vm.returnFromTv() } }

    val playerActivity = rememberActivity()
    WhileOutOfSight(
        onLeft = {
            if (playerActivity.isChangingConfigurations) {
                vm.onRebuilding()
            } else {
                // Expected when the screen is locked. On its own it would mean a phone that stops the
                // app under a visible window, where this pauses what is being watched.
                if (playerActivity.isInPictureInPictureMode) {
                    Log.w("Player", "Stopped in picture-in-picture (${Build.MODEL}, API ${Build.VERSION.SDK_INT})")
                }
                vm.onBackgrounded()
            }
        },
        onBack = vm::onForegrounded,
    )

    // In PiP the window is thumbnail-sized; full-screen chrome over it is noise.
    val inPip by (playerActivity as? MainActivity)?.isInPip?.collectAsStateWithLifecycle()
        ?: remember { mutableStateOf(false) }

    PipEffects(activity = playerActivity, player = vm.player, state = state, onSkip = vm::skipBy)

    // View mode: this session's player pick, else the saved default. Both are
    // observed so a pick (or a default change) resizes the picture at once.
    val viewModes = ServiceLocator.appSettings.videoViewModes
    val sessionViewMode by viewModes.sessionMode.collectAsStateWithLifecycle()
    val defaultViewMode by viewModes.defaultMode.collectAsStateWithLifecycle()
    val activeViewMode = VideoViewModeStore.resolve(sessionViewMode, defaultViewMode)

    // A channel opens on its own bar.
    var overlayVisible by remember { mutableStateOf(channelId == null) }
    var showSettings by remember { mutableStateOf(false) }

    // The settings dialog is a separate window; it would otherwise float over
    // the PiP thumbnail (or be left open behind it).
    LaunchedEffect(inPip) {
        if (inPip) showSettings = false
        // Up Next is never shown in PiP: a running countdown advances at once.
        vm.setInPip(inPip)
    }

    var controlsUsed by remember { mutableIntStateOf(0) }
    var controlsHeld by remember { mutableStateOf(false) }
    HideWhenIdle(isShown = overlayVisible, isHeld = showSettings || controlsHeld, controlsUsed) { overlayVisible = false }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable {
                overlayVisible = !overlayVisible
                if (overlayVisible) vm.showChannelBar() else vm.hideChannelBar()
            },
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = vm.player
                    useController = false
                    keepScreenOn = true
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                }
            },
            // Only the view's resize mode changes, so a switch is instant: no
            // re-negotiation, and it survives quality, audio and subtitle
            // changes because the PlayerView outlives them.
            update = { it.resizeMode = ViewModeResize.resizeModeFor(activeViewMode, inPip) },
            modifier = Modifier.fillMaxSize(),
        )

        val channel by vm.channel.collectAsStateWithLifecycle()
        NoRemindersFor(channel?.channel?.id)
        channel?.upNext?.takeIf { state.error == null }?.let { next ->
            val use24Hour by ServiceLocator.appSettings.use24HourTime.collectAsStateWithLifecycle()
            ChannelBreak(next, use24Hour)
        }

        if (state.isLoading && !inPip) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = Color.White)
                state.switchingTo?.asString()?.let {
                    Text(it, color = Color.White, fontSize = 14.sp, modifier = Modifier.padding(top = 12.dp))
                }
            }
        }

        state.error?.let { err ->
            Column(
                Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(err.asString(), color = Color.White, fontSize = 15.sp, textAlign = TextAlign.Center)
                if (!inPip) {
                    Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (state.errorRetryable) Button(onClick = vm::retryPlayback) { Text(stringResource(R.string.common_retry)) }
                        OutlinedButton(onClick = onExit) { Text(stringResource(R.string.common_close), color = Color.White) }
                    }
                }
            }
        }

        // Recovery and quality notices: "Lowering quality for your connection · 480p · 1 Mbps".
        AnimatedVisibility(
            visible = state.notice != null && !inPip,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter).safeDrawingPadding().padding(top = 72.dp),
        ) {
            Text(
                state.notice?.asString().orEmpty(),
                color = Color.White,
                fontSize = 13.sp,
                modifier =
                    Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.Black.copy(alpha = 0.7f))
                        .padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }

        AnimatedVisibility(
            visible = overlayVisible && !state.isLoading && !inPip && state.upNext == null && !state.isChannel,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            PlayerOverlay(
                state = state,
                chapters = chapters,
                vm = vm,
                onClose = onExit,
                onOpenSettings = { showSettings = true },
                onHeld = { controlsHeld = it },
            )
        }

        if (state.isChannel && !inPip) {
            val use24Hour by ServiceLocator.appSettings.use24HourTime.collectAsStateWithLifecycle()
            ChannelOverlay(
                channel = channel,
                showsControls = overlayVisible,
                isPaused = state.showPlayButton && !state.isLoading,
                behindLiveMs = { vm.behindLiveMs },
                use24Hour = use24Hour,
                onClose = onExit,
                onPip = { playerActivity.enterPip(state) },
                onOpenSettings = { showSettings = true },
                onChannel = {
                    controlsUsed++
                    vm.changeChannel(it)
                },
                playPause = { if (!state.isLoading && state.error == null && channel?.upNext == null) PlayPauseButton(vm) },
            )
        }

        // Skip Intro/Credits: drawn after the overlay so it stays on top and
        // tappable, and lifted clear of the scrubber while the controls show
        // (it used to sit on the seek bar and its time label).
        state.skipSegment?.takeIf { !inPip && state.upNext == null }?.let { segment ->
            val lift by animateDpAsState(
                when {
                    !overlayVisible || state.isLoading -> 0.dp
                    chapters.isEmpty() -> SKIP_PILL_CONTROLS_LIFT
                    else -> SKIP_PILL_CONTROLS_LIFT + ChapterRowHeight
                },
                label = "skipLift",
            )
            SkipCountdownPill(
                segment = segment,
                positionMs = { vm.absolutePositionMs },
                onClick = vm::skipCurrentSegment,
                modifier =
                    Modifier
                        .align(
                            Alignment.BottomEnd,
                        ).safeDrawingPadding()
                        .padding(24.dp)
                        .offset { IntOffset(0, -lift.roundToPx()) },
            )
        }

        // Last, so it covers the player and its chrome entirely.
        state.upNext?.takeIf { !inPip }?.let { upNext ->
            UpNextScreen(
                upNext = upNext,
                onPlay = vm::playUpNext,
                onSkip = vm::skipUpNext,
                onCancel = vm::cancelUpNext,
                onReplay = vm::replayEnded,
                onDone = onExit,
            )
        }
    }

    if (showSettings) {
        SettingsSheet(
            state = state,
            onDismiss = { showSettings = false },
            // Dismiss on selection. Leaving the sheet open put it over the
            // loading spinner, so a re-negotiation looked like nothing had
            // happened and tapping a second option was the natural response --
            // which is exactly what raced two transcodes on the server.
            onQuality = {
                showSettings = false
                vm.selectQuality(it)
            },
            onAudio = {
                showSettings = false
                vm.selectAudioTrack(it)
            },
            onSubtitle = vm::selectSubtitle,
            onSpeed = vm::setSpeed,
            activeViewMode = activeViewMode,
            defaultViewMode = defaultViewMode,
            onViewMode = viewModes::selectForSession,
            onUseForAllVideos = viewModes::useForAllVideos,
        )
    }
}

/** The controls go away five seconds after they were last [used], unless something holds them. */
@Composable
internal fun HideWhenIdle(
    isShown: Boolean,
    isHeld: Boolean,
    used: Int,
    onHide: () -> Unit,
) {
    val hide by rememberUpdatedState(onHide)
    LaunchedEffect(isShown, isHeld, used) {
        if (!isShown || isHeld) return@LaunchedEffect
        delay(OVERLAY_HIDE_MS)
        hide()
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun PlayerOverlay(
    state: PlayerUiState,
    chapters: List<PlayerChapter>,
    vm: PlayerViewModel,
    onClose: () -> Unit,
    onOpenSettings: () -> Unit,
    onHeld: (Boolean) -> Unit,
) {
    // The scrim covers the whole window (including behind the system bars, so the
    // bars stay legible over bright video), but the controls inside it are inset
    // to the safe-drawing area. MainActivity calls enableEdgeToEdge() and the
    // player route deliberately bypasses MainScreen's Scaffold, so nothing else
    // applies insets here: at targetSdk 36 edge-to-edge is mandatory, which put
    // the close button and title under the status bar and the elapsed/duration
    // labels under the gesture pill on every device.
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f))) {
        Box(Modifier.fillMaxSize().safeDrawingPadding()) {
            val activity = rememberActivity()
            PlayerTopBar(
                state,
                onClose,
                onPip = { activity.enterPip(state) },
                onOpenSettings,
                Modifier.align(Alignment.TopStart),
            ) { if (vm.canCast) ServiceLocator.casting?.let { CastButton(it.devices, vm::castTo, onHeld = onHeld) } }

            val episodes by vm.episodeButtons.collectAsStateWithLifecycle()
            val showsEpisodes by ServiceLocator.appSettings.showEpisodeButtons.collectAsStateWithLifecycle()
            PlayerTransport(
                episodes.takeIf { showsEpisodes },
                onPreviousEpisode = vm::playPreviousEpisode,
                onNextEpisode = vm::playNextEpisode,
                onSkipBy = vm::skipBy,
                Modifier.align(Alignment.Center),
            ) { PlayPauseButton(vm) }

            // Bottom scrubber.
            val trickplay by vm.trickplay.collectAsStateWithLifecycle()
            PlayerScrubber(
                chapters = chapters,
                currentMs = { vm.absolutePositionMs },
                totalMs = { vm.absoluteDurationMs },
                onSeek = vm::seekToAbsolute,
                onHeld = onHeld,
                modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(16.dp),
            ) { positionMs, durationMs ->
                TrickplayPreview(vm.client, trickplay, positionMs, durationMs, Modifier.fillMaxWidth().padding(bottom = 8.dp))
            }
        }
    }
}

/** Close, what is playing and the buttons, with the line of what picture and sound under them. */
@Composable
internal fun PlayerTopBar(
    state: PlayerUiState,
    onClose: () -> Unit,
    onPip: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    display: Set<PictureRange> = rememberDisplayRanges(),
    castButton: @Composable () -> Unit = {},
) = Column(modifier) {
    // Top bar: close, title/subtitle, stream chip, PiP, settings.
    Row(
        modifier = Modifier.fillMaxWidth().padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClose) {
            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.common_close), tint = Color.White)
        }
        Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
            Text(
                state.title,
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            state.subtitle?.asString()?.let {
                Text(it, color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            state.streamInfo?.let { StreamChip(it, state.activeQuality) }
        }
        castButton()
        IconButton(onClick = onPip) {
            Icon(Icons.Filled.PictureInPicture, contentDescription = stringResource(R.string.player_pip), tint = Color.White)
        }
        IconButton(onClick = onOpenSettings) {
            Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.player_settings), tint = Color.White)
        }
    }
    // A row of its own under the buttons: the title gives up nothing to it.
    PlayingLine(state, Modifier.fillMaxWidth().padding(start = 16.dp, end = 24.dp), display)
}

@OptIn(UnstableApi::class)
@Composable
private fun PlayPauseButton(vm: PlayerViewModel) {
    var isPlaying by remember { mutableStateOf(vm.player.isPlaying) }
    LaunchedEffect(Unit) {
        while (true) {
            isPlaying = vm.player.isPlaying
            delay(PLAY_STATE_POLL_MS)
        }
    }
    IconButton(onClick = { if (vm.player.isPlaying) vm.player.pause() else vm.player.play() }) {
        Icon(
            if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
            contentDescription = stringResource(if (isPlaying) R.string.player_pause else R.string.common_play),
            tint = Color.White,
            modifier = Modifier.size(56.dp),
        )
    }
}

@Composable
private fun StreamChip(
    info: StreamInfo,
    activeQuality: UiText?,
) {
    val dot =
        when (info.method) {
            StreamMethod.DIRECT_PLAY -> SashimiSuccess
            StreamMethod.DIRECT_STREAM -> SashimiCaution
            StreamMethod.TRANSCODE -> SashimiWarning
        }
    Row(
        modifier =
            Modifier
                .padding(top = 4.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(Color.Black.copy(alpha = 0.5f))
                .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
        val label = stringResource(info.labelRes)
        val text = info.detail?.let { "$label · $it" } ?: label
        // The quality in force, so a softer picture after a step down has an
        // explanation on screen. One Text: as a second Text it got squeezed by a
        // long first one and wrapped to "·" over "Auto" below the chip.
        Text(
            buildAnnotatedString {
                append(text)
                activeQuality?.asString()?.let { withStyle(SpanStyle(color = Color.White.copy(alpha = 0.8f))) { append(" · $it") } }
            },
            color = Color.White,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Skip Intro / Skip Credits, "countdown fill" design (same on Apple and Roku): a
 * dark translucent capsule with a skip icon, the label and the time left, and an
 * accent fill sweeping left to right as the segment plays. Focused (D-pad) or
 * pressed it grows, gets a white ring and goes full accent.
 *
 * The position is polled here, 5x a second, and the fill animates between
 * polls; a seek simply moves the next poll, so the fill follows it.
 */
@Composable
internal fun SkipCountdownPill(
    segment: MediaSegmentDto,
    positionMs: () -> Long,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var positionSeconds by remember(segment.id) { mutableDoubleStateOf(positionMs() / 1000.0) }
    LaunchedEffect(segment.id) {
        while (true) {
            positionSeconds = positionMs() / 1000.0
            delay(SKIP_PILL_POLL_MS)
        }
    }
    val fraction by animateFloatAsState(
        targetValue = SkipCountdown.fraction(segment, positionSeconds),
        animationSpec = tween(SKIP_PILL_POLL_MS.toInt(), easing = LinearEasing),
        label = "skipFill",
    )
    val secondsLeft = SkipCountdown.secondsLeft(segment, positionSeconds)
    val description = skipSpoken(segment.type, secondsLeft).asString()

    val interaction = remember { MutableInteractionSource() }
    // With a remote or keyboard the pill takes focus when it appears (as on
    // Apple TV), so OK skips. A failed request (nothing focusable yet) is harmless.
    val focusRequester = remember { FocusRequester() }
    val inputMode = LocalInputModeManager.current.inputMode
    LaunchedEffect(segment.id, inputMode) {
        // Only for a remote or keyboard: in touch mode a focused pill would
        // look permanently "pressed".
        if (inputMode == InputMode.Keyboard) runCatching { focusRequester.requestFocus() }
    }
    val focused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val active = focused || pressed
    val scale by animateFloatAsState(if (active) 1.08f else 1f, label = "skipScale")
    val fillAlpha by animateFloatAsState(if (active) 1f else 0.55f, label = "skipFillAlpha")
    val shape = CircleShape

    Box(
        modifier =
            modifier
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }.shadow(if (active) 12.dp else 0.dp, shape, ambientColor = Color.Black, spotColor = Color.Black)
                .clip(shape)
                .background(SkipPillBackground)
                .drawBehind {
                    drawRect(
                        color = SashimiAccentUnderWhite.copy(alpha = fillAlpha),
                        size = Size(size.width * fraction, size.height),
                    )
                }.border(if (active) 3.dp else 1.dp, Color.White.copy(alpha = if (active) 1f else 0.16f), shape)
                .focusRequester(focusRequester)
                .clickable(interactionSource = interaction, indication = null, onClick = onClick)
                .semantics(mergeDescendants = true) { contentDescription = description }
                .padding(start = 14.dp, end = 18.dp, top = 10.dp, bottom = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.SkipNext, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
            Text(stringResource(skipLabelRes(segment.type)), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text(
                SkipCountdown.clock(secondsLeft),
                color = Color.White.copy(alpha = 0.8f),
                fontWeight = FontWeight.Medium,
                fontSize = 14.sp,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
        }
    }
}

/** #14121C at 70%: Compose has no backdrop blur, so this is the fallback the design allows. */
private val SkipPillBackground = Color(0xB314121C)

private const val SKIP_PILL_POLL_MS = 200L

/** Clears the scrubber (slider + time row + padding) while the controls show. */
private val SKIP_PILL_CONTROLS_LIFT = 88.dp

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun SettingsSheet(
    state: PlayerUiState,
    onDismiss: () -> Unit,
    onQuality: (QualityOption) -> Unit,
    onAudio: (AudioTrack) -> Unit,
    onSubtitle: (Int) -> Unit,
    onSpeed: (Float) -> Unit,
    activeViewMode: VideoViewMode,
    defaultViewMode: VideoViewMode,
    onViewMode: (VideoViewMode) -> Unit,
    onUseForAllVideos: () -> Unit,
) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        androidx.compose.material3.Surface(shape = RoundedCornerShape(16.dp), color = Color(0xFF1F1F24)) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SettingsGroup(Icons.Filled.Settings, stringResource(R.string.player_menu_quality)) {
                        QualityOption.entries.filterNot { it.lowBandwidth }.forEach { q ->
                            ChoiceChip(q.menuText().asString(), selected = state.selectedQuality == q) { onQuality(q) }
                        }
                    }
                    Text(stringResource(R.string.player_low_bandwidth), color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp)
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        QualityOption.entries.filter { it.lowBandwidth }.forEach { q ->
                            ChoiceChip(q.menuText().asString(), selected = state.selectedQuality == q) { onQuality(q) }
                        }
                    }
                    state.activeQuality?.let {
                        Text(
                            stringResource(R.string.player_quality_now, it.asString()),
                            color = Color.White.copy(alpha = 0.6f),
                            fontSize = 12.sp,
                        )
                    }
                }
                if (state.audioTracks.size > 1) {
                    SettingsGroup(Icons.AutoMirrored.Filled.VolumeUp, stringResource(R.string.player_menu_audio)) {
                        state.audioTracks.forEach { track ->
                            ChoiceChip(
                                track.shownName(LocalContext.current.resources),
                                selected = state.selectedAudioIndex == track.index,
                            ) { onAudio(track) }
                        }
                    }
                }
                if (state.subtitleTracks.size > 1) {
                    SettingsGroup(Icons.Filled.Subtitles, stringResource(R.string.player_menu_subtitles)) {
                        state.subtitleTracks.forEach { track ->
                            val idx = if (track.isOff) PlayerUiState.OFF_SUBTITLE else track.index
                            ChoiceChip(
                                track.shownName(LocalContext.current.resources),
                                selected = state.selectedSubtitleIndex == idx,
                            ) { onSubtitle(idx) }
                        }
                    }
                }
                if (!state.isChannel) {
                    SettingsGroup(Icons.Filled.Speed, stringResource(R.string.player_menu_speed)) {
                        SpeedOptions.forEach { s ->
                            ChoiceChip(speedLabel(s), selected = state.speed == s) { onSpeed(s) }
                        }
                    }
                }
                // Kept open on a pick, like Speed: the change needs no
                // re-negotiation, so the picture resizes behind the sheet at once.
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SettingsGroup(
                        Icons.Filled.AspectRatio,
                        stringResource(R.string.player_view_mode_heading, stringResource(activeViewMode.labelRes)),
                    ) {
                        VideoViewMode.entries.forEach { mode ->
                            ChoiceChip(stringResource(mode.labelRes), selected = activeViewMode == mode) { onViewMode(mode) }
                        }
                        // Checked once the active mode already is the default, as on Apple.
                        ChoiceChip(
                            stringResource(R.string.player_view_mode_use_for_all),
                            selected = activeViewMode == defaultViewMode,
                            onClick = onUseForAllVideos,
                        )
                    }
                    Text(
                        stringResource(R.string.player_view_mode_default, stringResource(defaultViewMode.labelRes)),
                        color = Color.White.copy(alpha = 0.6f),
                        fontSize = 12.sp,
                    )
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun SettingsGroup(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(icon, contentDescription = null)
            Text(title, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        }
        androidx.compose.foundation.layout
            .FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
    }
}

@Composable
internal fun ChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    FilterChip(selected = selected, onClick = onClick, label = { Text(label) })
}

// MARK: - Activity helpers (PiP)

@Composable
private fun rememberActivity(): Activity {
    val context = androidx.compose.ui.platform.LocalContext.current
    return remember(context) { checkNotNull(context.findActivity()) { "PlayerScreen must be hosted in an Activity" } }
}

/**
 * The item's server is no longer saved or has no session. Playing it through
 * the active server instead would ask the wrong server for an id that means
 * nothing there, so say so and offer the way out.
 */
@Composable
private fun PlayerServerUnavailable(onExit: () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .safeDrawingPadding()
            .padding(24.dp),
    ) {
        IconButton(onClick = onExit, modifier = Modifier.align(Alignment.TopStart)) {
            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.common_close), tint = Color.White)
        }
        Text(
            stringResource(R.string.player_server_unavailable),
            color = Color.White,
            fontSize = 15.sp,
            modifier = Modifier.align(Alignment.Center),
        )
    }
}

/** How long the controls stay up once shown, while playing. */
private const val OVERLAY_HIDE_MS = 5_000L
private const val PLAY_STATE_POLL_MS = 200L
