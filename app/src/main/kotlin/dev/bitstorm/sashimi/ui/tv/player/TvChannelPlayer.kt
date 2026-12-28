package dev.bitstorm.sashimi.ui.tv.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.ui.channels.ChannelLogo
import dev.bitstorm.sashimi.ui.channels.ChannelTag
import dev.bitstorm.sashimi.ui.channels.NewRed
import dev.bitstorm.sashimi.ui.channels.ProgrammeBar
import dev.bitstorm.sashimi.ui.channels.clockTime
import dev.bitstorm.sashimi.ui.channels.rememberNow
import dev.bitstorm.sashimi.ui.player.ChannelBreak
import dev.bitstorm.sashimi.ui.player.ChannelUi
import dev.bitstorm.sashimi.ui.player.PlayerUiState
import dev.bitstorm.sashimi.ui.player.SECOND_MS
import dev.bitstorm.sashimi.ui.player.behindLive
import dev.bitstorm.sashimi.ui.player.progress
import dev.bitstorm.sashimi.ui.player.times
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiLink
import dev.bitstorm.sashimi.ui.tv.TvMargins
import dev.bitstorm.sashimi.ui.tv.focus.OkKeys
import dev.bitstorm.sashimi.ui.tv.focus.TvMenu
import dev.bitstorm.sashimi.ui.tv.focus.TvMenuRow
import dev.bitstorm.sashimi.ui.tv.focus.announced
import dev.bitstorm.sashimi.ui.tv.focus.ignoreHeldOk
import dev.bitstorm.sashimi.ui.tv.focus.notSpoken
import dev.bitstorm.sashimi.ui.tv.focus.requestFocusWhenPlaced
import dev.bitstorm.sashimi.ui.util.asString
import dev.bitstorm.sashimi.ui.util.episodeLetters

private val UpKeys = setOf(Key.DirectionUp, Key.ChannelUp)
private val DownKeys = setOf(Key.DirectionDown, Key.ChannelDown)
private val GuideKeys = setOf(Key.DirectionLeft, Key.DirectionRight, Key.Guide)
private val PlayKeys = setOf(Key.MediaPlay, Key.MediaPlayPause)
private val PauseKeys = setOf(Key.MediaPause, Key.MediaPlayPause)

/** What the remote can do on a channel. */
class TvChannelActions(
    val onChannel: (up: Boolean) -> Unit = {},
    val onShowBar: () -> Unit = {},
    val onHideBar: () -> Unit = {},
    val onPlay: () -> Unit = {},
    val onPause: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onExit: () -> Unit = {},
)

/**
 * A channel on a TV: nothing to wind and nothing to skip, so the remote does what a television's does.
 * Up and Down change the channel, OK shows and hides the bar, and a held OK opens the options.
 */
@Composable
internal fun TvChannelPlayer(
    state: PlayerUiState,
    channel: ChannelUi?,
    behindLiveMs: () -> Long,
    actions: TvChannelActions,
    use24Hour: Boolean,
    options: List<TvMenuRow>,
    /** The guide over the picture, which plays on. */
    guide: (@Composable (onClose: () -> Unit) -> Unit)? = null,
    video: @Composable (barShows: Boolean) -> Unit = {},
) {
    var showsOptions by remember { mutableStateOf(false) }
    var showsGuide by remember { mutableStateOf(false) }
    // The press that opened the guide isn't for the guide.
    var arrowIsOurs by remember { mutableStateOf(false) }
    val isCovered = showsOptions || showsGuide
    // Pressed on another screen and still down, OK isn't for this one.
    var okIsOurs by remember { mutableStateOf(false) }
    val base = remember { FocusRequester() }
    val hasError = state.error != null
    val bar = channel?.takeIf { it.showsBar && it.upNext == null && !hasError }

    // An error has buttons of its own.
    LaunchedEffect(hasError) {
        if (hasError) {
            showsOptions = false
            showsGuide = false
        }
    }
    LaunchedEffect(hasError, isCovered) { if (!hasError && !isCovered) base.requestFocusWhenPlaced() }
    BackHandler { actions.onExit() }

    val toggleBar by rememberUpdatedState { if (bar == null) actions.onShowBar() else actions.onHideBar() }
    val openOptions = { if (options.isNotEmpty()) showsOptions = true }

    fun onKey(event: KeyEvent): Boolean {
        val isFirstDown = event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0
        return when (event.key) {
            in UpKeys, in DownKeys -> {
                // Also from an error: a channel off the air isn't the end of the others.
                if (isFirstDown) actions.onChannel(event.key in UpKeys)
                true
            }
            in GuideKeys -> {
                if (hasError || guide == null) return false
                if (isFirstDown) {
                    arrowIsOurs = true
                    showsGuide = true
                }
                true
            }
            in OkKeys -> {
                if (hasError) return false
                if (isFirstDown) {
                    okIsOurs = true
                } else if (okIsOurs) {
                    okIsOurs = false
                    if (event.type == KeyEventType.KeyUp) toggleBar() else openOptions()
                }
                true
            }
            in PlayKeys, in PauseKeys -> {
                // Not left to Android, which gives them to the last app that made a sound: a film can be silent,
                // and here no other key pauses.
                if (isFirstDown && event.key in PlayKeys && hasError) {
                    if (state.errorRetryable) actions.onRetry()
                } else if (isFirstDown && !state.isLoading) {
                    if (state.showPlayButton) {
                        if (event.key in PlayKeys) actions.onPlay()
                    } else if (event.key in PauseKeys) {
                        actions.onPause()
                    }
                }
                true
            }
            else -> false
        }
    }

    fun onKeyInGuide(event: KeyEvent): Boolean {
        val isStillOurs = arrowIsOurs && event.key in GuideKeys
        if (event.type == KeyEventType.KeyUp || !isStillOurs) arrowIsOurs = false
        return isStillOurs
    }

    val keys =
        Modifier.onPreviewKeyEvent {
            when {
                showsOptions -> false
                showsGuide -> onKeyInGuide(it)
                else -> onKey(it)
            }
        }
    Box(Modifier.fillMaxSize().background(Color.Black).then(keys)) {
        video(bar != null)
        val upNext = channel?.upNext
        if (upNext != null &&
            !hasError
        ) {
            val heading = stringResource(R.string.player_channel_up_next_on, upNext.channel.name)
            ChannelBreak(upNext, use24Hour, Modifier.announced(heading, state.title))
        }
        val switchingTo = state.switchingTo?.asString()
        val loading = stringResource(R.string.player_tv_loading)
        val paused = stringResource(R.string.player_tv_state_paused)
        val playing = stringResource(R.string.player_tv_state_playing)
        val showOn = stringResource(R.string.player_tv_show_on)
        val optionsWord = stringResource(R.string.player_tv_options)
        val guideWord = stringResource(R.string.player_guide)
        val channelUp = stringResource(R.string.player_channel_up)
        val channelDown = stringResource(R.string.player_channel_down)
        val subtitle = state.subtitle?.asString()
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) { detectTapGestures(onLongPress = { openOptions() }) { toggleBar() } }
                .semantics {
                    contentDescription = listOfNotNull(channel?.channel?.name, state.title, subtitle).joinToString(". ")
                    stateDescription =
                        when {
                            state.isLoading -> switchingTo ?: loading
                            state.showPlayButton -> paused
                            else -> playing
                        }
                    onClick(showOn) { true.also { toggleBar() } }
                    onLongClick(optionsWord) { true.also { openOptions() } }
                    customActions =
                        listOfNotNull(
                            guide?.let { CustomAccessibilityAction(guideWord) { true.also { showsGuide = true } } },
                            CustomAccessibilityAction(channelUp) { true.also { actions.onChannel(true) } },
                            CustomAccessibilityAction(channelDown) { true.also { actions.onChannel(false) } },
                        )
                }.focusRequester(base)
                .focusable(),
        )
        if (state.isLoading) Loading(switchingTo)
        AnimatedVisibility(
            channel != null && bar == null && !isCovered && upNext == null && !state.isLoading && !hasError,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            channel?.let { Mark(it) }
        }
        AnimatedVisibility(
            // The options would lie half over it.
            bar != null && !isCovered,
            Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
        ) {
            // The last one, while it slides away.
            channel?.let { Bar(it, state.showPlayButton && !state.isLoading, behindLiveMs, use24Hour) }
        }
        if (showsGuide && guide != null) guide { showsGuide = false }
        if (showsOptions) Options(options) { showsOptions = false }
        state.notice?.takeIf { !hasError }?.let { Notice(it.asString()) }
        state.error?.let {
            Box(Modifier.fillMaxSize().ignoreHeldOk()) { PlayerError(it.asString(), state.errorRetryable, actions.onRetry, actions.onExit) }
        }
    }
}

@Composable
private fun BoxScope.Options(
    rows: List<TvMenuRow>,
    onClose: () -> Unit,
) = TvMenu(
    title = null,
    rows =
        rows.map { row ->
            row.copy(onClick = {
                onClose()
                row.onClick()
            })
        },
    onDismiss = onClose,
    modifier = Modifier.align(Alignment.CenterEnd).padding(end = TvMargins.Side).width(350.dp),
    maxHeight = 420.dp,
)

/** Whose picture it is, faint in the corner, as on television. */
@Composable
private fun Mark(channel: ChannelUi) =
    Column(
        Modifier.notSpoken().alpha(0.45f).padding(start = 32.dp, top = 24.dp),
        Arrangement.spacedBy(3.dp),
        Alignment.CenterHorizontally,
    ) {
        ChannelLogo(channel.channel, 36.dp, inWhite = true)
        Words(channel.channel.name, 8.sp, weight = FontWeight.ExtraBold)
    }

@Composable
private fun Bar(
    channel: ChannelUi,
    isPaused: Boolean,
    behindLiveMs: () -> Long,
    use24Hour: Boolean,
) {
    val nextSpoken = channel.onAir?.nextTitle?.let { stringResource(R.string.player_channel_next, it) }
    BarColumn(channel, nextSpoken, isPaused, behindLiveMs, use24Hour)
}

@Composable
private fun BarColumn(
    channel: ChannelUi,
    nextSpoken: String?,
    isPaused: Boolean,
    behindLiveMs: () -> Long,
    use24Hour: Boolean,
) = Column(
    Modifier
        .announced(
            channel.channel.name,
            channel.onAir?.title,
            channel.onAir?.detail?.words(episodeLetters()),
            nextSpoken,
        ).fillMaxWidth()
        .background(Color.Black.copy(alpha = 0.72f))
        .padding(horizontal = TvMargins.Side)
        .padding(top = 14.dp, bottom = 24.dp),
    Arrangement.spacedBy(8.dp),
) {
    val now = rememberNow(SECOND_MS)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        ChannelLogo(channel.channel, 48.dp)
        Column(Modifier.weight(1f)) {
            Words(channel.channel.name.uppercase(), 17.sp, weight = FontWeight.ExtraBold)
            channel.channel.description
                ?.takeIf { it.isNotBlank() }
                ?.let { Words(it, 12.sp, 0.7f) }
        }
        Column(horizontalAlignment = Alignment.End) {
            Words(clockTime(now, use24Hour), 17.sp, weight = FontWeight.SemiBold)
            behindLive(isPaused, behindLiveMs())?.let {
                Text(it.asString(), color = SashimiLink, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
    }
    val onAir = channel.onAir
    if (onAir != null) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            ChannelTag(stringResource(R.string.player_channel_tag_now), SashimiAccent, 10.sp)
            Words(onAir.title, 16.sp, modifier = Modifier.weight(1f, fill = false), weight = FontWeight.Bold)
            onAir.detail?.let { Words(it.words(episodeLetters()), 13.sp, 0.75f, Modifier.weight(1f, fill = false)) }
            if (onAir.isNew) ChannelTag(stringResource(R.string.player_channel_tag_new), NewRed, 10.sp)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            ProgrammeBar(onAir.progress(now), 3.dp, Modifier.weight(1f))
            Words(onAir.times(now, use24Hour).asString(), 12.sp, 0.85f)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            onAir?.nextTitle?.let { next ->
                Words(stringResource(R.string.player_channel_tag_next), 10.sp, 0.7f, weight = FontWeight.ExtraBold)
                onAir.nextStart?.let { Words(clockTime(it, use24Hour), 12.sp, 0.7f) }
                Words(next, 13.sp, 0.85f, weight = FontWeight.SemiBold)
            }
        }
        Words(stringResource(R.string.player_channel_tv_hints), 11.sp, 0.6f)
    }
}

@Composable
private fun Words(
    text: String,
    size: TextUnit,
    alpha: Float = 1f,
    modifier: Modifier = Modifier,
    weight: FontWeight = FontWeight.Normal,
) = Text(
    text,
    modifier,
    color = Color.White.copy(alpha = alpha),
    fontSize = size,
    lineHeight = size * 1.25f,
    fontWeight = weight,
    maxLines = 1,
    overflow = TextOverflow.Ellipsis,
    style = TextStyle(fontFeatureSettings = "tnum"),
)
