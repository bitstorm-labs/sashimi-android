package dev.bitstorm.sashimi.ui.tv.player

import android.content.res.Resources
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.playback.Chapters
import dev.bitstorm.sashimi.core.playback.PlayerChapter
import dev.bitstorm.sashimi.core.playback.PlayerControlsLevel
import dev.bitstorm.sashimi.core.playback.PlayerMenu
import dev.bitstorm.sashimi.core.playback.PlayerRemoteEffect
import dev.bitstorm.sashimi.core.playback.PlayerRemoteInput
import dev.bitstorm.sashimi.core.playback.PlayerRemoteState
import dev.bitstorm.sashimi.core.playback.RemoteKey
import dev.bitstorm.sashimi.core.playback.RemoteKeyReader
import dev.bitstorm.sashimi.ui.player.EpisodeButtons
import dev.bitstorm.sashimi.ui.player.PlayerUiState
import dev.bitstorm.sashimi.ui.player.skipLabelRes
import dev.bitstorm.sashimi.ui.player.text
import dev.bitstorm.sashimi.ui.tv.TvMargins
import dev.bitstorm.sashimi.ui.tv.focus.TvButton
import dev.bitstorm.sashimi.ui.tv.focus.TvButtonStyle
import dev.bitstorm.sashimi.ui.tv.focus.TvMenu
import dev.bitstorm.sashimi.ui.tv.focus.TvMenuRow
import dev.bitstorm.sashimi.ui.tv.focus.announced
import dev.bitstorm.sashimi.ui.tv.focus.ignoreHeldOk
import dev.bitstorm.sashimi.ui.tv.focus.requestFocusWhenPlaced
import dev.bitstorm.sashimi.ui.util.Formatting
import dev.bitstorm.sashimi.ui.util.asString
import kotlinx.coroutines.delay

/** Absolute item positions, asked for when needed: they move all the time. */
class TvPlayerClock(
    val positionMs: () -> Long,
    val durationMs: () -> Long,
)

/** What the remote can do to the player, so the screen can be tested without one. */
class TvPlayerActions(
    val onTogglePlayPause: () -> Unit = {},
    val onSkipBy: (deltaMs: Long) -> Unit = {},
    val onSeekTo: (positionMs: Long) -> Unit = {},
    val onPlay: () -> Unit = {},
    val onSkipSegment: () -> Unit = {},
    val onRetry: () -> Unit = {},
    /** Play on Up Next. */
    val onPlayNext: () -> Unit = {},
    val onPreviousEpisode: () -> Unit = {},
    val onNextEpisode: () -> Unit = {},
    val onExit: () -> Unit = {},
)

/**
 * The player's screen on a TV. [PlayerRemoteState] decides what every key does;
 * this feeds it keys and draws the result. While the bar shows, or nothing does,
 * one invisible element holds focus and the state machine owns the arrows. Only
 * the buttons row and an open menu use ordinary focus.
 */
@Composable
internal fun TvPlayer(
    state: PlayerUiState,
    item: BaseItemDto?,
    clock: TvPlayerClock,
    actions: TvPlayerActions,
    use24Hour: Boolean,
    chapters: List<PlayerChapter>,
    menuRows: (PlayerMenu) -> List<TvMenuRow>,
    /** Null shows no previous and next. */
    episodes: EpisodeButtons? = null,
    scrubPicture: @Composable BoxScope.(positionMs: Long) -> Unit = {},
    upNext: @Composable () -> Unit = {},
    video: @Composable (controlsShow: Boolean) -> Unit = {},
) {
    var remote by remember { mutableStateOf(PlayerRemoteState()) }
    var keysPressed by remember { mutableIntStateOf(0) }
    var inputsHandled by remember { mutableIntStateOf(0) }
    val reader = remember { RemoteKeyReader() }
    // Decided as a media key goes down, for the whole press: what it starts or ends must not hand its
    // repeats to Android, which would act on them too. One held since before this screen isn't for either.
    var mediaKeyIsOurs by remember { mutableStateOf(true) }
    val base = remember { FocusRequester() }
    val buttons = remember { FocusRequester() }
    // An error or Up Next has buttons of its own and takes every key.
    val isInCharge = state.error == null && state.upNext == null

    // Read afresh for each key: two can come before the screen is drawn again.
    fun current() = remote.copy(skipOffered = state.skipSegment != null && isInCharge)
    val shown = current()
    val showsControls = shown.level != PlayerControlsLevel.Hidden && isInCharge && !state.isLoading

    fun handle(input: PlayerRemoteInput) {
        val step = current().handle(input, clock.positionMs(), clock.durationMs())
        remote = step.state
        when (val effect = step.effect) {
            PlayerRemoteEffect.None -> Unit
            PlayerRemoteEffect.TogglePlayPause -> actions.onTogglePlayPause()
            is PlayerRemoteEffect.SkipBy -> actions.onSkipBy(effect.deltaMs)
            is PlayerRemoteEffect.SeekTo -> actions.onSeekTo(effect.positionMs)
            is PlayerRemoteEffect.Resume -> {
                effect.positionMs?.let(actions.onSeekTo)
                actions.onPlay()
            }
            PlayerRemoteEffect.SkipSegment -> actions.onSkipSegment()
            PlayerRemoteEffect.Exit -> actions.onExit()
        }
        // Not when the bar goes by itself: that is nothing to talk about.
        if (input != PlayerRemoteInput.Idle) inputsHandled++
    }

    // What was open belongs to the episode it was opened over.
    LaunchedEffect(item?.id, state.upNext != null) { remote = PlayerRemoteState() }

    fun onPointerMoved() {
        keysPressed++
        remote = remote.shown()
    }

    /** On the picture: out of an open menu or the buttons, and otherwise as OK does. */
    fun onPictureClicked() = handle(if (remote.level is PlayerControlsLevel.Buttons) PlayerRemoteInput.Back else PlayerRemoteInput.Ok)
    BackHandler {
        keysPressed++
        if (isInCharge && !state.isLoading) handle(PlayerRemoteInput.Back) else actions.onExit()
    }
    val accessibility = LocalAccessibilityManager.current
    // Restarted by every key, so the bar stays while it is being used.
    LaunchedEffect(keysPressed, shown.level == PlayerControlsLevel.ProgressBar) {
        val delayMs = shown.idleHideDelayMs ?: return@LaunchedEffect
        // Longer for who has asked Android for more time, or uses TalkBack.
        delay(accessibility?.calculateRecommendedTimeoutMillis(delayMs, containsControls = true) ?: delayMs)
        handle(PlayerRemoteInput.Idle)
    }
    // A media key, or someone's phone, started or stopped it: show where it is.
    var wasPaused by remember { mutableStateOf(state.showPlayButton) }
    LaunchedEffect(state.showPlayButton) {
        if (state.showPlayButton != wasPaused) remote = remote.shown()
        wasPaused = state.showPlayButton
    }
    // Back in the app, or just loaded, and paused: a still or black picture alone says nothing.
    var returns by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { returns++ }
    LaunchedEffect(returns, state.isLoading) {
        if (state.isLoading || !state.showPlayButton) return@LaunchedEffect
        keysPressed++
        remote = remote.shown()
    }
    val usesButtons = showsControls && shown.level is PlayerControlsLevel.Buttons
    val openMenu = (shown.level as? PlayerControlsLevel.Buttons)?.open
    LaunchedEffect(isInCharge, usesButtons, openMenu) {
        if (!isInCharge) return@LaunchedEffect
        if (!usesButtons) {
            base.requestFocusWhenPlaced()
        } else if (openMenu == null ||
            menuRows(openMenu).isEmpty()
        ) {
            buttons.requestFocusWhenPlaced()
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown) keysPressed++
                if (event.key in MediaKeys) {
                    val isScrubbing = isInCharge && !state.isLoading && current().level is PlayerControlsLevel.Scrubbing
                    if (event.isFirstDown) {
                        // Android gives Play to the last app that made a sound, which on a first start isn't this one.
                        val startsIt = event.key in PlayKeys && !state.isLoading && state.showPlayButton
                        mediaKeyIsOurs = !isInCharge || startsIt || (isScrubbing && event.key in PlayKeys + MovingKeys)
                    }
                    if (!mediaKeyIsOurs) return@onPreviewKeyEvent false
                    // The rest of a press that has already done its work, unless holding it is the point.
                    if (!event.isFirstDown && !(isScrubbing && event.key in MovingKeys)) return@onPreviewKeyEvent true
                }
                if (!isInCharge) {
                    if (state.upNext != null && event.key == Key.MediaNext && event.isFirstDown) actions.onPlayNext()
                    return@onPreviewKeyEvent event.playsOn {
                        if (state.upNext !=
                            null
                        ) {
                            actions.onPlayNext()
                        } else if (state.errorRetryable) {
                            actions.onRetry()
                        }
                    }
                }
                if (state.isLoading) return@onPreviewKeyEvent false
                if (event.key in PlayKeys && current().level !is PlayerControlsLevel.Scrubbing) {
                    actions.onPlay()
                    return@onPreviewKeyEvent true
                }
                val key = event.remoteKey(current().level) ?: return@onPreviewKeyEvent false
                val native = event.nativeKeyEvent
                reader.read(key, event.type == KeyEventType.KeyDown, native.repeatCount, native.eventTime)?.let(::handle)
                true
            }.onPointer { if (isInCharge && !state.isLoading) onPointerMoved() },
    ) {
        video(showsControls)
        val onClicked by rememberUpdatedState { if (isInCharge && !state.isLoading) onPictureClicked() }
        val scrubbedTo = (shown.level as? PlayerControlsLevel.Scrubbing)?.headMs
        // Only after something has happened: a time that kept changing would be read out over the film.
        val resources = LocalContext.current.resources
        val skips = state.skipSegment?.takeIf { shown.skipHasFocus }?.let { resources.getString(skipLabelRes(it.type)) }
        val positionMs = remember(inputsHandled, state.showPlayButton, skips, item?.id, state.isLoading) { clock.positionMs() }
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) { detectTapGestures { onClicked() } }
                .semantics {
                    contentDescription = listOfNotNull(state.title, state.subtitle?.resolve(resources)).joinToString(". ")
                    stateDescription =
                        if (state.isLoading) {
                            state.switchingTo?.resolve(resources) ?: resources.getString(R.string.player_tv_loading)
                        } else {
                            skips
                                ?: scrubbedTo?.let {
                                    listOfNotNull(
                                        spoken(it, resources),
                                        Chapters.nameAt(chapters, it)?.text(resources),
                                    ).joinToString(". ")
                                }
                                ?: whereItIs(state.showPlayButton, positionMs, resources)
                        }
                    onClick { true.also { onClicked() } }
                }.focusRequester(base)
                .focusable(),
        )
        if (state.isLoading) Loading(state.switchingTo?.resolve(resources))
        AnimatedVisibility(showsControls, Modifier.fillMaxSize(), fadeIn(), fadeOut()) {
            TvPlayerControls(
                state = state,
                item = item,
                chapters = chapters,
                episodes = episodes,
                actions = actions,
                level = shown.level,
                clock = clock,
                use24Hour = use24Hour,
                buttonsFocus = buttons,
                onMenu = { menu ->
                    // A pointer presses a button without going up to the row first.
                    val row =
                        if (remote.level is PlayerControlsLevel.Buttons) {
                            remote
                        } else {
                            remote.copy(
                                level = PlayerControlsLevel.Buttons(),
                            )
                        }
                    remote = row.selectMenu(menu, hasRows = menu == PlayerMenu.INFO || menuRows(menu).isNotEmpty())
                },
                scrubPicture = scrubPicture,
            )
        }
        if (openMenu != null && showsControls) {
            OpenMenu(openMenu, state, item, menuRows(openMenu)) { remote = remote.closeMenu() }
        }
        state.skipSegment?.takeIf { isInCharge && !state.isLoading }?.let { segment ->
            TvSkipButton(
                segment,
                clock.positionMs,
                hasFocus = shown.skipHasFocus,
                isLifted = showsControls,
                onClick = actions.onSkipSegment,
            )
        }
        state.notice?.takeIf { isInCharge }?.let { Notice(it.asString()) }
        // OK can still be held from skipping the credits that ended the episode.
        state.error?.let {
            Box(
                Modifier.fillMaxSize().ignoreHeldOk(),
            ) { PlayerError(it.asString(), state.errorRetryable, actions.onRetry, actions.onExit) }
        }
        if (state.upNext != null) Box(Modifier.fillMaxSize().ignoreHeldOk()) { upNext() }
    }
}

private fun spoken(
    positionMs: Long,
    resources: Resources,
): String = Formatting.spoken(positionMs / 1_000).resolve(resources)

private fun whereItIs(
    isPaused: Boolean,
    positionMs: Long,
    resources: Resources,
): String =
    resources.getString(
        if (isPaused) R.string.player_tv_paused_at else R.string.player_tv_playing_at,
        spoken(positionMs, resources),
    )

private val PlayKeys = setOf(Key.MediaPlay, Key.MediaPlayPause)
private val MovingKeys = setOf(Key.MediaRewind, Key.MediaFastForward, Key.MediaSkipForward, Key.MediaSkipBackward)
private val MediaKeys =
    PlayKeys + MovingKeys +
        setOf(Key.MediaPause, Key.MediaStop, Key.MediaNext, Key.MediaPrevious, Key.MediaStepForward, Key.MediaStepBackward)

private val KeyEvent.isFirstDown get() = type == KeyEventType.KeyDown && nativeKeyEvent.repeatCount == 0

/**
 * On Up Next and errors the item underneath is over, but the `MediaSession` would
 * start it again: Play means the button that has the focus there, Next the episode
 * on offer, and the other media keys mean nothing.
 */
private fun KeyEvent.playsOn(onPlay: () -> Unit): Boolean {
    if (key !in MediaKeys) return false
    if (key in PlayKeys && isFirstDown) onPlay()
    return true
}

/** The first movement onto the screen is an Enter. */
private val PointerIsUsed = setOf(PointerEventType.Enter, PointerEventType.Move, PointerEventType.Press)

/** Any movement or press of a pointer, before whatever is under it sees it. */
@Composable
private fun Modifier.onPointer(onMoved: () -> Unit): Modifier {
    val moved by rememberUpdatedState(onMoved)
    return pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.type in PointerIsUsed) moved()
            }
        }
    }
}

/**
 * The key this screen acts on itself, or null to leave it to focus or to the
 * `MediaSession`. In the buttons row only Down is ours, and in a menu nothing is.
 * Media keys go to the session, except Play on a paused video and while scrubbing: there Play/Pause also
 * means "from here", and Rewind and Fast Forward move the point, not the video.
 */
private fun KeyEvent.remoteKey(level: PlayerControlsLevel): RemoteKey? {
    val remoteKey =
        when (key) {
            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> RemoteKey.OK
            Key.DirectionUp -> RemoteKey.UP
            Key.DirectionDown -> RemoteKey.DOWN
            Key.DirectionLeft -> RemoteKey.LEFT
            Key.DirectionRight -> RemoteKey.RIGHT
            Key.MediaPlayPause, Key.MediaPlay -> RemoteKey.PLAY_PAUSE
            else -> null
        }
    val isBack = key == Key.MediaRewind || key == Key.MediaSkipBackward
    val isForward = key == Key.MediaFastForward || key == Key.MediaSkipForward
    return when (level) {
        is PlayerControlsLevel.Buttons -> remoteKey.takeIf { it == RemoteKey.DOWN && level.open == null }
        is PlayerControlsLevel.Scrubbing ->
            if (isBack) {
                RemoteKey.LEFT
            } else if (isForward) {
                RemoteKey.RIGHT
            } else {
                remoteKey
            }
        else -> remoteKey.takeIf { it != RemoteKey.PLAY_PAUSE }
    }
}

@Composable
private fun BoxScope.OpenMenu(
    menu: PlayerMenu,
    state: PlayerUiState,
    item: BaseItemDto?,
    rows: List<TvMenuRow>,
    onClose: () -> Unit,
) {
    val place = Modifier.align(Alignment.BottomEnd).padding(end = TvMargins.Side, bottom = 153.dp).width(350.dp)
    if (menu == PlayerMenu.INFO) {
        TvPlayerInfo(state, item, place)
    } else {
        TvMenu(
            title = stringResource(menu.titleRes),
            rows =
                rows.map { row ->
                    row.copy(onClick = {
                        onClose()
                        row.onClick()
                    })
                },
            onDismiss = onClose,
            modifier = place,
        )
    }
}

@Composable
internal fun BoxScope.Loading(what: String?) =
    Column(Modifier.align(Alignment.Center), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        CircularProgressIndicator(color = Color.White)
        if (what != null) Text(what, fontSize = 14.sp)
    }

/** "Lowering quality for your connection · 480p · 1 Mbps". */
@Composable
internal fun BoxScope.Notice(text: String) =
    Text(
        text,
        Modifier
            .align(Alignment.TopCenter)
            .announced()
            .padding(top = 110.dp)
            .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 8.dp),
        fontSize = 14.sp,
    )

@Composable
internal fun BoxScope.PlayerError(
    message: String,
    canRetry: Boolean,
    onRetry: () -> Unit,
    onExit: () -> Unit,
) = Column(
    Modifier.align(Alignment.Center),
    Arrangement.spacedBy(20.dp),
    Alignment.CenterHorizontally,
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(canRetry) { first.requestFocusWhenPlaced() }
    Text(message, Modifier.announced().widthIn(max = 560.dp), fontSize = 18.sp, lineHeight = 24.sp, textAlign = TextAlign.Center)
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        if (canRetry) TvButton(stringResource(R.string.common_retry), onRetry, Modifier.focusRequester(first), style = TvButtonStyle.Large)
        TvButton(
            stringResource(R.string.common_close),
            onExit,
            if (canRetry) Modifier else Modifier.focusRequester(first),
            style = TvButtonStyle.Large,
        )
    }
}
