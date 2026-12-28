package dev.bitstorm.sashimi.ui.tv.player

import android.app.Application
import android.content.res.Resources
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.ui.PlayerView
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.playback.AudioTrack
import dev.bitstorm.sashimi.core.playback.Chapters
import dev.bitstorm.sashimi.core.playback.PlayerChapter
import dev.bitstorm.sashimi.core.playback.PlayerMenu
import dev.bitstorm.sashimi.core.playback.QualityOption
import dev.bitstorm.sashimi.core.playback.VideoViewMode
import dev.bitstorm.sashimi.core.playback.VideoViewModeStore
import dev.bitstorm.sashimi.core.remote.RemoteCommand
import dev.bitstorm.sashimi.core.time.ClockFormat
import dev.bitstorm.sashimi.core.trickplay.TrickplayMath
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.herotrailer.DetailAmbience
import dev.bitstorm.sashimi.ui.channels.NoRemindersFor
import dev.bitstorm.sashimi.ui.nav.PlayerRoute
import dev.bitstorm.sashimi.ui.player.PlayerUiState
import dev.bitstorm.sashimi.ui.player.PlayerViewModel
import dev.bitstorm.sashimi.ui.player.SpeedOptions
import dev.bitstorm.sashimi.ui.player.TrickplayCell
import dev.bitstorm.sashimi.ui.player.UpNextScreen
import dev.bitstorm.sashimi.ui.player.ViewModeResize
import dev.bitstorm.sashimi.ui.player.WhileOutOfSight
import dev.bitstorm.sashimi.ui.player.cellOn
import dev.bitstorm.sashimi.ui.player.labelRes
import dev.bitstorm.sashimi.ui.player.menuText
import dev.bitstorm.sashimi.ui.player.rememberStartOver
import dev.bitstorm.sashimi.ui.player.rememberTrickplaySheet
import dev.bitstorm.sashimi.ui.player.shownName
import dev.bitstorm.sashimi.ui.player.speedLabel
import dev.bitstorm.sashimi.ui.player.text
import dev.bitstorm.sashimi.ui.tv.TvMargins
import dev.bitstorm.sashimi.ui.tv.channels.TvGuideScreen
import dev.bitstorm.sashimi.ui.tv.components.TvServerUnavailable
import dev.bitstorm.sashimi.ui.tv.focus.TvMenuRow
import dev.bitstorm.sashimi.ui.util.ImageUrlBuilder
import dev.bitstorm.sashimi.ui.util.LocalImageUrls
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

/** The player on a TV: the phone's view model, driven by a remote. No picture-in-picture, which Google's TV rules bar. */
@OptIn(UnstableApi::class)
@Composable
fun TvPlayerScreen(
    route: PlayerRoute,
    onExit: () -> Unit,
) {
    val client = remember(route) { ServiceLocator.playbackClientFor(route.serverId, route.downloadServerId) }
    if (client == null) {
        TvServerUnavailable(onExit)
        return
    }
    val app = LocalContext.current.applicationContext as Application
    var startOver by rememberStartOver(route.startFromBeginning)
    val vm: PlayerViewModel =
        viewModel(
            factory =
                PlayerViewModel.Factory(
                    app,
                    client,
                    route.itemId,
                    startOver,
                    route.trailerItemId,
                    route.downloadServerId,
                    offersDownloads = false,
                    channelId = route.channelId,
                ),
        )
    val state by vm.state.collectAsStateWithLifecycle()
    val item by vm.item.collectAsStateWithLifecycle()
    val chapters by vm.chapters.collectAsStateWithLifecycle()
    val episodes by vm.episodeButtons.collectAsStateWithLifecycle()
    val showsEpisodes by ServiceLocator.appSettings.showEpisodeButtons.collectAsStateWithLifecycle()
    val track by vm.trickplay.collectAsStateWithLifecycle()
    val use24Hour by ServiceLocator.appSettings.use24HourTime.collectAsStateWithLifecycle()
    val viewModes = ServiceLocator.appSettings.videoViewModes
    val sessionViewMode by viewModes.sessionMode.collectAsStateWithLifecycle()
    val defaultViewMode by viewModes.defaultMode.collectAsStateWithLifecycle()
    val viewMode = VideoViewModeStore.resolve(sessionViewMode, defaultViewMode)

    // Every way into the player ends up here, a deep link included.
    LaunchedEffect(Unit) { DetailAmbience.stopForPlayback() }
    LaunchedEffect(state.playbackEnded) { if (state.playbackEnded) onExit() }
    val hasStarted = !state.isLoading && state.error == null
    LaunchedEffect(hasStarted) { if (hasStarted) startOver = false }
    if (route.serverId == null) StopFromServer(ServiceLocator.remoteControl.commands, onExit)
    WhileOutOfSight(onLeft = vm::onBackgrounded, onBack = vm::onForegrounded)

    val clock = remember(vm) { TvPlayerClock({ vm.absolutePositionMs }, { vm.absoluteDurationMs }) }
    val actions =
        TvPlayerActions(
            onTogglePlayPause = { Util.handlePlayPauseButtonAction(vm.player) },
            onSkipBy = vm::skipBy,
            onSeekTo = vm::seekToAbsolute,
            onPlay = { Util.handlePlayButtonAction(vm.player) },
            onSkipSegment = vm::skipCurrentSegment,
            onRetry = vm::retryPlayback,
            onPlayNext = vm::playUpNext,
            onPreviousEpisode = vm::playPreviousEpisode,
            onNextEpisode = vm::playNextEpisode,
            onExit = onExit,
        )
    val images = remember(vm) { ImageUrlBuilder { vm.client } }
    val channel by vm.channel.collectAsStateWithLifecycle()
    NoRemindersFor(channel?.channel?.id)
    val video: @Composable (Boolean) -> Unit = { controlsShow ->
        AndroidView(
            factory = { context ->
                PlayerView(context).apply {
                    player = vm.player
                    useController = false
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    // Focus belongs to the screen around it.
                    isFocusable = false
                    descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                    tag = TvSubtitles(this)
                }
            },
            update = {
                it.resizeMode = ViewModeResize.resizeModeFor(viewMode, inPip = false)
                // Only while it plays: a TV left paused should reach its screen saver.
                it.keepScreenOn = keepsScreenOn(state, isInBreak = channel?.upNext != null)
                (it.tag as TvSubtitles).areCovered = controlsShow
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
    val resources = LocalContext.current.resources
    CompositionLocalProvider(LocalImageUrls provides images) {
        if (state.isChannel) {
            TvChannelPlayer(
                state = state,
                channel = channel,
                behindLiveMs = { vm.behindLiveMs },
                actions =
                    TvChannelActions(
                        onChannel = vm::changeChannel,
                        onShowBar = vm::showChannelBar,
                        onHideBar = vm::hideChannelBar,
                        onPlay = { Util.handlePlayButtonAction(vm.player) },
                        onPause = { Util.handlePauseButtonAction(vm.player) },
                        onRetry = vm::retryPlayback,
                        onExit = onExit,
                    ),
                use24Hour = use24Hour,
                options =
                    channelOptions(
                        resources,
                        subtitles = subtitleRows(resources, state, vm::selectSubtitle),
                        audio = audioRows(resources, state, vm::selectAudioTrack),
                        quality = qualityRows(resources, state, vm::selectQuality),
                        viewModes =
                            viewModeRows(resources, viewMode, defaultViewMode, viewModes::selectForSession, viewModes::useForAllVideos),
                    ),
                guide = { onClose ->
                    TvGuideScreen(
                        use24Hour,
                        onWatch = {
                            onClose()
                            vm.tuneTo(it.channel)
                        },
                        startsAt = channel?.channel?.id,
                        onClose = onClose,
                    )
                },
                video = video,
            )
            return@CompositionLocalProvider
        }
        TvPlayer(
            state = state,
            item = item,
            clock = clock,
            actions = actions,
            use24Hour = use24Hour,
            chapters = chapters,
            menuRows = { menu ->
                when (menu) {
                    PlayerMenu.INFO -> emptyList()
                    PlayerMenu.CHAPTERS -> chapterRows(resources, chapters, vm.absolutePositionMs, vm::seekToAbsolute)
                    PlayerMenu.SPEED -> speedRows(state, vm::setSpeed)
                    PlayerMenu.SUBTITLES -> subtitleRows(resources, state, vm::selectSubtitle)
                    PlayerMenu.QUALITY -> qualityRows(resources, state, vm::selectQuality)
                    PlayerMenu.VIEW_MODE ->
                        viewModeRows(
                            resources,
                            viewMode,
                            defaultViewMode,
                            viewModes::selectForSession,
                            viewModes::useForAllVideos,
                        )
                    PlayerMenu.AUDIO -> audioRows(resources, state, vm::selectAudioTrack)
                }
            },
            episodes = episodes.takeIf { showsEpisodes },
            scrubPicture = { positionMs ->
                track?.let { trickplay ->
                    val frame = TrickplayMath.frameAt(trickplay.info, positionMs)
                    rememberTrickplaySheet(vm.client, trickplay, frame.sheetIndex)?.let { sheet ->
                        val shape = trickplay.info.width.toFloat() / trickplay.info.height
                        TrickplayCell(sheet, frame.cellOn(sheet, trickplay.info), Modifier.align(Alignment.Center).aspectRatio(shape))
                    }
                }
            },
            upNext = {
                state.upNext?.let {
                    UpNextScreen(it, vm::playUpNext, vm::skipUpNext, vm::cancelUpNext, vm::replayEnded, onExit, sideMargin = TvMargins.Side)
                }
            },
            video = video,
        )
    }
}

/** Playing, or about to: loading, switching quality and a channel's break count, a pause or an error doesn't. */
internal fun keepsScreenOn(
    state: PlayerUiState,
    isInBreak: Boolean = false,
): Boolean = state.error == null && (state.isLoading || isInBreak || !state.showPlayButton)

internal fun chapterRows(
    resources: Resources,
    chapters: List<PlayerChapter>,
    positionMs: Long,
    onSeek: (Long) -> Unit,
): List<TvMenuRow> {
    val current = Chapters.indexAt(chapters, positionMs)
    return chapters.mapIndexed { index, chapter ->
        TvMenuRow(
            Chapters.name(chapters, index).text(resources),
            isCurrent = index == current,
            detail = ClockFormat.elapsed(chapter.startMs / 1_000),
        ) { onSeek(chapter.startMs) }
    }
}

internal fun speedRows(
    state: PlayerUiState,
    onSpeed: (Float) -> Unit,
): List<TvMenuRow> =
    SpeedOptions.map { speed ->
        TvMenuRow(speedLabel(speed), isCurrent = speed == state.speed) { onSpeed(speed) }
    }

/** Empty when "Off" is the only choice: a menu of one is no menu. */
internal fun subtitleRows(
    resources: Resources,
    state: PlayerUiState,
    onSubtitle: (Int) -> Unit,
): List<TvMenuRow> =
    state.subtitleTracks.takeIf { it.size > 1 }.orEmpty().map { track ->
        val index = if (track.isOff) PlayerUiState.OFF_SUBTITLE else track.index
        TvMenuRow(track.shownName(resources), isCurrent = index == state.selectedSubtitleIndex) { onSubtitle(index) }
    }

internal fun audioRows(
    resources: Resources,
    state: PlayerUiState,
    onAudio: (AudioTrack) -> Unit,
): List<TvMenuRow> =
    state.audioTracks.map { track ->
        TvMenuRow(track.shownName(resources), isCurrent = track.index == state.selectedAudioIndex) { onAudio(track) }
    }

/** A channel's one menu, each part under its name. Focus starts on the subtitles, what it is mostly opened for. */
internal fun channelOptions(
    resources: Resources,
    subtitles: List<TvMenuRow>,
    audio: List<TvMenuRow>,
    quality: List<TvMenuRow>,
    viewModes: List<TvMenuRow>,
): List<TvMenuRow> =
    listOf(
        PlayerMenu.SUBTITLES to subtitles,
        // One soundtrack is no choice.
        PlayerMenu.AUDIO to audio.takeIf { it.size > 1 }.orEmpty(),
        PlayerMenu.QUALITY to quality,
        PlayerMenu.VIEW_MODE to viewModes,
    ).filter { (_, rows) -> rows.isNotEmpty() }
        .flatMapIndexed { index, (menu, rows) ->
            listOf(rows.first().copy(startsGroup = index > 0, groupTitle = resources.getString(menu.titleRes))) + rows.drop(1)
        }

internal fun qualityRows(
    resources: Resources,
    state: PlayerUiState,
    onQuality: (QualityOption) -> Unit,
): List<TvMenuRow> {
    val (low, usual) = QualityOption.entries.partition { it.lowBandwidth }
    return (usual + low).map { quality ->
        TvMenuRow(
            quality.menuText().resolve(resources),
            isCurrent = quality == state.selectedQuality,
            startsGroup = quality == low.firstOrNull(),
        ) { onQuality(quality) }
    }
}

internal fun viewModeRows(
    resources: Resources,
    current: VideoViewMode,
    default: VideoViewMode,
    onPick: (VideoViewMode) -> Unit,
    onUseForAll: () -> Unit,
): List<TvMenuRow> {
    val modes =
        VideoViewMode.entries.map { mode ->
            TvMenuRow(resources.getString(mode.labelRes), isCurrent = mode == current) { onPick(mode) }
        }
    // Nothing to do once the current one already is the default.
    return if (current ==
        default
    ) {
        modes
    } else {
        modes +
            TvMenuRow(resources.getString(R.string.player_view_mode_use_for_all), startsGroup = true, onClick = onUseForAll)
    }
}

/**
 * Stop from the server's dashboard leaves as Back does. Only for the active
 * server's titles, the one the socket belongs to, and only once: a second Stop
 * must not close the page underneath.
 */
@Composable
internal fun StopFromServer(
    commands: Flow<RemoteCommand>,
    onExit: () -> Unit,
) {
    val exit by rememberUpdatedState(onExit)
    LaunchedEffect(commands) {
        commands.first { it == RemoteCommand.Stop }
        exit()
    }
}
