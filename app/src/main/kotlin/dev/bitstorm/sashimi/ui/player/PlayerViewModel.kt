package dev.bitstorm.sashimi.ui.player

import android.app.Application
import android.view.accessibility.AccessibilityManager
import androidx.annotation.OptIn
import androidx.annotation.VisibleForTesting
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.MediaSession
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.cast.CastHandBack
import dev.bitstorm.sashimi.core.cast.CastPlayback
import dev.bitstorm.sashimi.core.cast.CastRequest
import dev.bitstorm.sashimi.core.channels.ChannelTuner
import dev.bitstorm.sashimi.core.channels.TunedChannel
import dev.bitstorm.sashimi.core.channels.VirtualChannel
import dev.bitstorm.sashimi.core.channels.programmeDetail
import dev.bitstorm.sashimi.core.channels.programmeTitle
import dev.bitstorm.sashimi.core.downloads.DownloadKey
import dev.bitstorm.sashimi.core.downloads.DownloadLookup
import dev.bitstorm.sashimi.core.downloads.DownloadManager
import dev.bitstorm.sashimi.core.downloads.DownloadedItemEntity
import dev.bitstorm.sashimi.core.downloads.KeepNextEpisodesSync
import dev.bitstorm.sashimi.core.downloads.OfflineReconstruction
import dev.bitstorm.sashimi.core.downloads.WatchedDownload
import dev.bitstorm.sashimi.core.downloads.key
import dev.bitstorm.sashimi.core.home.ContinueWatchingHides
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ImageSizing
import dev.bitstorm.sashimi.core.model.ItemImages
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.model.MediaSegmentDto
import dev.bitstorm.sashimi.core.network.KeepsTrying
import dev.bitstorm.sashimi.core.network.ServerFailure
import dev.bitstorm.sashimi.core.playback.AdaptiveAuto
import dev.bitstorm.sashimi.core.playback.AdaptiveAutoState
import dev.bitstorm.sashimi.core.playback.AudioPick
import dev.bitstorm.sashimi.core.playback.AudioTrack
import dev.bitstorm.sashimi.core.playback.AutoBitrate
import dev.bitstorm.sashimi.core.playback.AutoPlayNextResolver
import dev.bitstorm.sashimi.core.playback.BitrateResolver
import dev.bitstorm.sashimi.core.playback.EmbeddedSubtitleCache
import dev.bitstorm.sashimi.core.playback.EndOfItemAction
import dev.bitstorm.sashimi.core.playback.EpisodeNeighbours
import dev.bitstorm.sashimi.core.playback.EpisodeStep
import dev.bitstorm.sashimi.core.playback.LanguageMatcher
import dev.bitstorm.sashimi.core.playback.PlayMethod
import dev.bitstorm.sashimi.core.playback.PlaybackEngine
import dev.bitstorm.sashimi.core.playback.PlaybackFailure
import dev.bitstorm.sashimi.core.playback.PlaybackFailureMapping
import dev.bitstorm.sashimi.core.playback.PlaybackRecoveryPlan
import dev.bitstorm.sashimi.core.playback.PlaybackReports
import dev.bitstorm.sashimi.core.playback.PlaybackSource
import dev.bitstorm.sashimi.core.playback.PlayerChapter
import dev.bitstorm.sashimi.core.playback.PlayingFacts
import dev.bitstorm.sashimi.core.playback.ProgressReporter
import dev.bitstorm.sashimi.core.playback.QualityOption
import dev.bitstorm.sashimi.core.playback.RecoveryDecision
import dev.bitstorm.sashimi.core.playback.RecoveryState
import dev.bitstorm.sashimi.core.playback.ResumeTimeline
import dev.bitstorm.sashimi.core.playback.SegmentSkipTracker
import dev.bitstorm.sashimi.core.playback.StallDetector
import dev.bitstorm.sashimi.core.playback.StreamInfo
import dev.bitstorm.sashimi.core.playback.StreamMethod
import dev.bitstorm.sashimi.core.playback.SubtitleChange
import dev.bitstorm.sashimi.core.playback.SubtitleDecisions
import dev.bitstorm.sashimi.core.playback.SubtitleDelivery
import dev.bitstorm.sashimi.core.playback.SubtitlePick
import dev.bitstorm.sashimi.core.playback.SubtitleTrack
import dev.bitstorm.sashimi.core.playback.SustainedUpgradeContext
import dev.bitstorm.sashimi.core.playback.ThroughputMeter
import dev.bitstorm.sashimi.core.playback.TrackMemory
import dev.bitstorm.sashimi.core.playback.TrackPicks
import dev.bitstorm.sashimi.core.playback.UpNext
import dev.bitstorm.sashimi.core.playback.UpNextEvent
import dev.bitstorm.sashimi.core.playback.UpNextState
import dev.bitstorm.sashimi.core.playback.UpgradeDecision
import dev.bitstorm.sashimi.core.playback.playerChapters
import dev.bitstorm.sashimi.core.plex.PlexError
import dev.bitstorm.sashimi.core.remote.RemoteControlPresence
import dev.bitstorm.sashimi.core.server.MediaServerClient
import dev.bitstorm.sashimi.core.server.ServerKind
import dev.bitstorm.sashimi.core.server.requireJellyfin
import dev.bitstorm.sashimi.core.settings.AppSettings
import dev.bitstorm.sashimi.core.time.Ticks
import dev.bitstorm.sashimi.core.trickplay.TrickplayMath
import dev.bitstorm.sashimi.core.trickplay.TrickplayTrack
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.playback.RoutedAudioOutput
import dev.bitstorm.sashimi.ui.cast.castTroubleText
import dev.bitstorm.sashimi.ui.downloads.OfflineImages
import dev.bitstorm.sashimi.ui.plex.words
import dev.bitstorm.sashimi.ui.util.ImageUrlBuilder
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.episodeLetters
import dev.bitstorm.sashimi.ui.util.exhaustedWords
import dev.bitstorm.sashimi.ui.util.failed
import dev.bitstorm.sashimi.ui.util.uiFacts
import dev.bitstorm.sashimi.ui.util.uiText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.util.concurrent.atomic.AtomicLong

data class PlayerUiState(
    val isLoading: Boolean = true,
    val error: UiText? = null,
    val title: String = "",
    val subtitle: UiText? = null,
    val streamInfo: StreamInfo? = null,
    val audioTracks: List<AudioTrack> = emptyList(),
    val subtitleTracks: List<SubtitleTrack> = emptyList(),
    val selectedAudioIndex: Int? = null,
    val selectedSubtitleIndex: Int = OFF_SUBTITLE,
    val selectedQuality: QualityOption = QualityOption.AUTO,
    val speed: Float = 1f,
    val skipSegment: MediaSegmentDto? = null,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    /** What is known of the stream being played, but for the screen and the speed: see [playingBadges]. */
    val playing: PlayingFacts = PlayingFacts(),
    val playbackEnded: Boolean = false,
    /** Media3's Util.shouldShowPlayButton: true while paused, ended or idle. */
    val showPlayButton: Boolean = true,
    /** The error offers a Retry button (recovery was exhausted, or the server could not be reached). */
    val errorRetryable: Boolean = false,
    /** The quality in force, e.g. "Auto · 4 Mbps" or "720p · 2 Mbps"; null for a downloaded file. */
    val activeQuality: UiText? = null,
    /** Shown over the spinner while a quality change is applied: "Switching to 480p · 4 Mbps…". */
    val switchingTo: UiText? = null,
    /** A short-lived banner: "Lowering quality for your connection · 480p · 1 Mbps". */
    val notice: UiText? = null,
    /** The Up Next screen, while it is up. */
    val upNext: UpNextUi? = null,
    /** A channel runs by itself: it can be paused, and not wound. */
    val isChannel: Boolean = false,
) {
    companion object {
        const val OFF_SUBTITLE = -1
    }
}

/**
 * The Up Next screen: the shared :core state plus the artwork for the episode it
 * shows (a local file for a downloaded episode, else a server URL).
 */
data class UpNextUi(
    val state: UpNextState,
    val artwork: Any? = null,
)

/**
 * The Media3 player brain. Owns the [ExoPlayer] instance (which lives in :app —
 * :core stays Compose/Media3-player-free and hands over pure [PlaybackSource]
 * data). Ports the Swift PlayerViewModel: resume-threshold negotiation, progress
 * reporting (start/5s/pause/stop + quick-exit), external-VTT subtitle side-load,
 * skip-intro/credits with auto-skip, quality re-negotiation preserving position,
 * and auto-play-next with season rollover.
 */
@OptIn(UnstableApi::class)
class PlayerViewModel(
    app: Application,
    /** The item's server: the shared client for the active one, or a dedicated one for a title opened from another. */
    openedOn: MediaServerClient,
    sharedEngine: PlaybackEngine,
    private val settings: AppSettings,
    private val downloads: DownloadManager,
    private val itemId: String,
    private val startFromBeginning: Boolean,
    private val trailerItemId: String?,
    /**
     * The server whose download of the item to play, when one exists. Null
     * when the route has no server context (the offline library's series
     * page, a deep link); see [DownloadLookup.playable].
     */
    private val downloadServerId: String?,
    /** The active server when the route opened, for an unscoped lookup. */
    private val activeServerId: () -> String?,
    /** Whether a client is signed in where a download from this server came from; see [ServerScopedClients.isFor]. */
    private val isFor: (client: MediaServerClient, serverId: String) -> Boolean,
    /** Told while this player plays, so the server can still reach it with Stop (#161). */
    private val remotePresence: RemoteControlPresence,
    /** Told while any player is open, so it deletes nothing being watched. */
    private val keepNextSync: KeepNextEpisodesSync,
    private val continueWatchingHides: ContinueWatchingHides,
    private val trackMemory: TrackMemory,
    /** A TV has none, so it must not suggest one. */
    private val offersDownloads: Boolean = true,
    /** Set to watch a channel, whatever it has on: [itemId] is then empty. */
    private val channelId: String? = null,
    /** The server [openedOn] is for, by its id: what plays goes on from there on a TV. */
    private val serverId: String? = null,
    /** Null where there is no way to cast. */
    private val cast: CastPlayback? = null,
) : AndroidViewModel(app) {
    /**
     * Everything the player asks of a server (the item, PlaybackInfo, stream and subtitle URLs,
     * progress/start/stop, segments, next episode, trickplay) goes here. It stays on the server the
     * player opened on: this can play on in its small window while the viewer switches to another one.
     *
     * The constructor's own parameters have other names than this and [engine] on purpose: with the
     * same one, an initializer below would get the parameter, which follows the viewer.
     */
    val client: MediaServerClient = openedOn.forThisAccount()

    private val engine = sharedEngine.withClient(client)

    /** Jellyfin's ids are unique anywhere. On Plex the same person has another title under this one's id on another server. */
    private val picksOwner = client.run { if (kind == ServerKind.JELLYFIN) currentUserId else storageKey }

    /** For the same reason, whose subtitles the cached ones are. */
    private val subtitlesOwner: String? get() = if (client.kind == ServerKind.JELLYFIN) activeServerId() else client.storageKey

    /** [viewModelScope], for playback: a film shouldn't stop because the server was away for a moment. */
    private val scope = viewModelScope + KeepsTrying

    /** Artwork for the system media surfaces, from the item's own server. */
    private val images = ImageUrlBuilder { client }

    private val _state = MutableStateFlow(PlayerUiState(isChannel = channelId != null))
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    /**
     * Turns the player's own downloads into link readings for adaptive Auto
     * (see [onThroughputReading]). Fed from the loader threads.
     */
    private val throughputMeter = ThroughputMeter()

    private val _episodeButtons = MutableStateFlow<EpisodeButtons?>(null)

    /** Previous and next episode, or null for what isn't an episode. Above the session, which asks at once. */
    val episodeButtons: StateFlow<EpisodeButtons?> = _episodeButtons.asStateFlow()

    val player: ExoPlayer =
        ExoPlayer
            .Builder(app, SashimiRenderersFactory(app))
            .setBandwidthMeter(
                MeteringBandwidthMeter(DefaultBandwidthMeter.getSingletonInstance(app), throughputMeter) { reading ->
                    scope.launch(Dispatchers.Main) { onThroughputReading(reading) }
                },
            ).setLoadControl(PauseObservingLoadControl(app, throughputMeter::loadingPaused))
            .apply { if (client.kind == ServerKind.PLEX) setMediaSourceFactory(serverMediaSources(app, client::awaitAddress)) }
            .setHandleAudioBecomingNoisy(true)
            // The chrome's seek icons are Replay10/Forward10, and the same
            // increments back the PiP actions and the MediaSession's seek
            // commands. The Media3 defaults are 5s back and 15s forward.
            .setSeekBackIncrementMs(SEEK_INCREMENT_MS)
            .setSeekForwardIncrementMs(SEEK_INCREMENT_MS)
            .build()
            .apply {
                setAudioAttributes(
                    androidx.media3.common.AudioAttributes
                        .Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                        .build(),
                    // handleAudioFocus =
                    true,
                )
            }

    /**
     * The player as the system's own controls see it. Rewind and Forward go through [skipBy] like
     * the chrome's, or a Rewind right after resuming a transcode is clamped at the stream start.
     */
    private val episodePlayer =
        if (channelId != null) {
            null
        } else {
            EpisodePlayer(
                player,
                buttons = { _episodeButtons.value },
                onSkipBy = ::skipBy,
                onPrevious = ::playPreviousOrRestart,
                onNext = ::playNextEpisode,
            )
        }

    /**
     * Exposes the player to the system: Bluetooth/headset media buttons, the
     * output switcher, and on API 33+ the PiP window's controls. There is
     * deliberately no MediaSessionService: playback pauses when the app is
     * backgrounded (#17), so there is nothing to keep alive or notify about.
     * Ids must be unique per process, and two player VMs can briefly coexist
     * (one route replacing another), hence the counter.
     */
    @VisibleForTesting
    internal val mediaSession: MediaSession =
        MediaSession
            .Builder(app, episodePlayer ?: UnseekablePlayer(player))
            .setId("sashimi-player-${sessionCounter.incrementAndGet()}")
            // A Plex server's pictures take its token, which only the app's own image loader adds.
            .apply { if (client.kind == ServerKind.PLEX) setBitmapLoader(CacheBitmapLoader(AppBitmapLoader(app))) }
            .build()

    /** Lets go of each stream before the next is negotiated; see [StreamHandoff]. */
    private val handoff = StreamHandoff(player) { engine.stopTranscode(it) }

    private val _trickplay = MutableStateFlow<TrickplayTrack?>(null)

    /** Scrub-thumbnail geometry for the current item, or null (show nothing). */
    val trickplay: StateFlow<TrickplayTrack?> = _trickplay.asStateFlow()

    private val _item = MutableStateFlow<BaseItemDto?>(null)

    /** What is playing, for a screen that shows more of it than [PlayerUiState]'s title. */
    val item: StateFlow<BaseItemDto?> = _item.asStateFlow()

    private val _chapters = MutableStateFlow<List<PlayerChapter>>(emptyList())

    /** The current item's, or none. */
    val chapters: StateFlow<List<PlayerChapter>> = _chapters.asStateFlow()

    /** The current item as its server gave it, with its chapters. */
    private var chaptersOf: BaseItemDto? = null
        set(value) {
            field = value
            _chapters.value = value?.playerChapters(videoEndMs).orEmpty()
        }

    /** Where the current item's own video ends, once a stream or file of it said so. */
    private var videoEndMs: Long? = null

    private var currentItem: BaseItemDto? = null
        set(value) {
            if (value?.id != field?.id) {
                videoEndMs = null
                neighboursJob?.cancel()
                neighbours = EpisodeNeighbours()
            }
            field = value
            _item.value = value
            updateEpisodeButtons()
            chaptersOf = value
            // Every item change (initial load, local playback, auto-play-next)
            // re-resolves the scrub thumbnails; null when it has none.
            _trickplay.value = value?.let { TrickplayMath.select(it.id, it.trickplay, preferredMediaSourceId = it.id) }
        }

    private var currentSource: PlaybackSource? = null

    /**
     * The /Sessions reports, serialised, and the current stream's reporter. On
     * the detached teardown scope so the stopped report sent from onCleared
     * still goes out after viewModelScope is cancelled.
     */
    private val reports = PlaybackReports(teardownScope, isMuted = channelId != null)
    private var segmentTracker: SegmentSkipTracker? = null

    private var progressJob: Job? = null
    private var tickJob: Job? = null
    private var watchdogJob: Job? = null
    private var initialLoad: Job? = null
    private var isHandlingEnd = false
        set(value) {
            field = value
            updateEpisodeButtons()
        }

    // MARK: Previous and next episode

    /** Either side of [currentItem], once they are known. */
    private var neighbours = EpisodeNeighbours()
    private var neighboursJob: Job? = null

    /** From a press of previous or next until that episode is there, or can't be: another press does nothing. */
    private var isChangingEpisode = false
        set(value) {
            field = value
            updateEpisodeButtons()
        }

    /** Only the title the player was opened for is started over; an episode gone to from it is resumed. */
    private var startsOver = startFromBeginning

    /** Came back from a TV that somebody else stopped: the first thing loaded waits to be played. */
    private var standsStill = false

    /** The title has been handed to a TV, and nothing plays here until it comes back: see [returnFromTv]. */
    private val isOnTv = MutableStateFlow(false)

    /** What came back from the TV and isn't loaded yet. It can be another episode than the one that went. */
    private var goesOnFrom: CastHandBack? = null

    /** Whether it played when the app was left, which pauses it. */
    private var playedWhenLeft = false

    // MARK: Up Next
    private var upNextTicker: Job? = null
    private var followingJob: Job? = null

    /** Artwork per episode id, resolved alongside each lookup so Skip never shows a blank card. */
    private val upNextArtwork = mutableMapOf<String, Any?>()

    private val outOfSight = MutableStateFlow(false)

    /** The app is out of sight, and not in picture-in-picture. */
    private var isBackgrounded by outOfSight::value

    /** Runs out unless the activity being built again is back in time; see [onRebuilding]. */
    private var rebuild: Job? = null

    /** The activity is in picture-in-picture; set by the screen. */
    private var inPip = false

    /**
     * The download being played from local storage, or null when streaming.
     * Drives the local position save and skips server reporting. Positions are
     * saved against this key, never a bare item id: the same item id can be
     * downloaded from two servers (#86).
     */
    private var localKey: DownloadKey? = null
        set(value) {
            if (value != field) isForeignDownload = value != null && !isFor(client, value.serverId)
            field = value
            downloads.nowPlaying(this, value)
        }

    /** Asks the server about the download that plays; see [askAboutDownload]. */
    private var downloadJob: Job? = null

    /** The viewer has gone somewhere in the download that plays, and stays there. */
    private var hasMoved = false

    /** What plays is a download [client] can say nothing about, and must not be told about: it is only played from this device. */
    private var isForeignDownload = false

    private val isLocalPlayback: Boolean get() = localKey != null

    /**
     * The player holds the current title's own media. While the next one is looked up it still sits at the end of the
     * last, and before the first at zero: such a position is nobody's, and is neither saved nor reported.
     */
    private var isOwnMediaLoaded = false

    // Desired track selections, (re)applied whenever the player's track list
    // changes (tracks aren't known until after prepare).
    private var desiredAudioLanguage: String? = null
    private var desiredSubtitleIndex: Int = PlayerUiState.OFF_SUBTITLE

    /** What the viewer picked, here or when they last watched this title or its series. */
    private var picks = TrackPicks()

    /** The current item's tracks are settled, so a re-negotiation keeps them. Stream indices are per item. */
    private var hasChosenTracks = false

    /** Jellyfin audio-stream index of the user's pick, if any. */
    private var desiredAudioIndex: Int? = null

    /** The single in-flight re-negotiation, so a second one cannot race it. */
    private var prepareJob: Job? = null

    // MARK: Recovery state (see RecoveryState and PlaybackRecoveryPlan)

    /**
     * The current stream was negotiated with direct play disabled: an explicit
     * quality pick, a recovery step, or a burned-in subtitle. Preserved by every
     * re-negotiation that is not itself changing it (a backward scrub used to
     * drop it, silently turning a 720p pick back into the original file).
     */
    private var forceTranscodeActive = false

    /** The subtitle that is on only comes with the stream: an image one on a transcode, and on Plex any inside the file. */
    private var serverSubtitle = false

    /** Nobody picked [desiredSubtitleIndex]: the settings did. */
    private var isSubtitleAutomatic = false

    private val recovery = RecoveryState { android.os.SystemClock.elapsedRealtime() }

    /** Adaptive Auto's step-down mark, cool-down and failed-upgrade count, for the player's whole life (Up Next included). */
    private val adaptiveAuto = AdaptiveAutoState { android.os.SystemClock.elapsedRealtime() }

    private val stallDetector = StallDetector(clock = { android.os.SystemClock.elapsedRealtime() })

    /** Where in the item playback last was while a stream was up, for recovery after it has gone. */
    private var lastGoodPositionMs = 0L
    private var noticeJob: Job? = null

    @VisibleForTesting
    internal val playerListener =
        object : Player.Listener {
            override fun onPlayWhenReadyChanged(
                playWhenReady: Boolean,
                reason: Int,
            ) {
                // Play on a headset or the launcher.
                if (playWhenReady && isBackgrounded) player.pause()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                remotePresence.setPlaying(this@PlayerViewModel, isPlaying)
                // Immediate progress report on any play/pause transition (Swift rateObserver).
                reportProgressNow()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                // An empty player reaches ENDED too, when a media button
                // prepares it between streams; that is not the item ending.
                if (playbackState == Player.STATE_ENDED && player.mediaItemCount > 0) onPlaybackEnded()
            }

            override fun onTimelineChanged(
                timeline: Timeline,
                reason: Int,
            ) {
                val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 && !player.isCurrentMediaItemDynamic } ?: return
                val endMs = timelineOffsetMs + duration
                if (!isOwnMediaLoaded || endMs == videoEndMs) return
                videoEndMs = endMs
                chaptersOf = chaptersOf
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK) stallDetector.noteSeek()
            }

            override fun onTracksChanged(tracks: Tracks) {
                applyTrackSelections()
                refreshPlaying()
                // Nobody has picked one: tick what the player settled on.
                if (desiredAudioIndex == null) {
                    playingAudio(tracks, _state.value.audioTracks)?.let { index -> _state.update { it.copy(selectedAudioIndex = index) } }
                }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                _state.update { it.copy(videoWidth = videoSize.width, videoHeight = videoSize.height) }
            }

            override fun onPlayerError(error: PlaybackException) {
                // Used to paint error.errorCodeName ("ERROR_CODE_DECODING_FAILED")
                // over a dead player. Now the recovery ladder runs first.
                recover(PlaybackFailureMapping.fromMedia3ErrorCode(error.errorCode))
            }

            override fun onEvents(
                player: Player,
                events: Player.Events,
            ) {
                val showPlay = Util.shouldShowPlayButton(player)
                if (showPlay == _state.value.showPlayButton) return
                _state.update { it.copy(showPlayButton = showPlay) }
                // Paused, the channel goes on without the viewer: the bar says so.
                if (tuned != null) showChannelBar()
            }
        }

    private val playingStream =
        PlayingStreamListener(takesAtmos = { RoutedAudioOutput.takesAtmos(app) }, onChange = ::refreshPlaying)

    /** Puts together what the player and the server say of the stream, whenever either says something new. */
    private fun refreshPlaying() {
        val source = currentSource
        val streams = source?.mediaStreams.orEmpty()
        val audio = streams.filter { it.type == "Audio" }
        val playing =
            audio.singleOrNull()
                ?: playingAudio(player.currentTracks, source?.audioTracks.orEmpty())?.let { index -> audio.find { it.index == index } }
        val facts =
            PlayingFacts(
                player = playingStream.reading(),
                isUntouched = source?.isTranscoding == false,
                sourceVideo = streams.firstOrNull { it.type == "Video" },
                sourceAudio = playing,
            )
        _state.update { it.copy(playing = facts) }
    }

    // MARK: Channels (above init, which starts the first one)
    private val tuner by lazy { ChannelTuner(client.requireJellyfin()) { android.os.SystemClock.elapsedRealtime() } }

    /** What the channel has on. */
    private var tuned: TunedChannel? = null

    /** Where the viewer is going while [tuned] is still the channel before. */
    private var aimedAt: String? = null

    /** Presses of channel up (or down, below zero) that nothing has been done about yet. */
    private var stepsToGo = 0

    /** From the press until another channel is found, or none. Nothing else may take [prepareJob] from it. */
    private var isChangingChannel = false

    /** Something was picked meanwhile that the stream which still plays doesn't have. */
    private var hasPickWaiting = false
    private var channelBar: Job? = null

    private val _channel = MutableStateFlow<ChannelUi?>(null)

    /** The channel being watched, for its bar, its mark and the break between two programmes. Null for anything else. */
    val channel: StateFlow<ChannelUi?> = _channel.asStateFlow()

    init {
        // Keep-next syncs wait while any player is open (trailers included).
        keepNextSync.playerOpened(this)
        player.addListener(playerListener)
        player.addAnalyticsListener(playingStream)
        initialLoad = scope.launch { loadInitial() }
        startTickLoop()
    }

    private suspend fun loadInitial() {
        if (channelId != null) {
            if (settings.maxBitrate.value == 0) engine.prewarmBandwidth()
            startWatchdog()
            renegotiate { watch { tuner.tune(channelId) } }
            return
        }
        val playbackTargetId = trailerItemId ?: goesOnFrom?.itemId ?: itemId
        val fromTv = goesOnFrom ?: if (startsOver || trailerItemId != null) null else cast?.takeHandBack(itemId, serverId)
        fromTv?.let(::takeOver)
        // Prefer a completed local download whenever one exists — even online
        // (matches the Swift MobilePlayerView localFileURL gate). Trailers never
        // play locally.
        val localFile = if (trailerItemId == null) runCatchingCancellable { localDownload(playbackTargetId) }.getOrNull() else null

        if (localFile != null) {
            goesOnFrom = null
            prepareLocal(localFile.first, localFile.second, startTicksOverride = fromTv?.let { it.positionMs * Ticks.PER_MS })
            return
        }

        // Measure the link while the item loads, so Auto can use the result
        // (a remote server waits briefly for it; see PlaybackEngine.autoCap).
        if (settings.maxBitrate.value == 0) engine.prewarmBandwidth()

        // Online path: a 5s watchdog surfaces the offline hint if the server never
        // answers (port of the Swift connect-timeout error).
        startWatchdog()
        val answer = runCatchingCancellable { client.getItem(playbackTargetId) }
        val fresh = answer.getOrNull()
        if (fresh == null) {
            watchdogJob?.cancel()
            _state.update {
                if (it.error != null) {
                    it
                } else {
                    val error = failed(ServerFailure.of(answer.exceptionOrNull()), R.string.player_title_load_failed)
                    it.copy(isLoading = false, error = error, errorRetryable = true)
                }
            }
            return
        }
        currentItem = fresh
        goesOnFrom = null
        // Trailers always play from the beginning.
        val fromBeginning = startFromBeginning || trailerItemId != null
        startTracks(fresh)
        val quality = fromTv?.quality ?: QualityOption.AUTO
        val startTicks = fromTv?.let { it.positionMs * Ticks.PER_MS } ?: resumeTicksFor(fresh, fromBeginning)
        prepare(fresh, startTicks, quality, forceTranscode = quality.forcesTranscode)
        watchdogJob?.cancel()
    }

    /** The TV has stopped, and this goes on. Its message shows until the viewer has had time to read it. */
    private fun takeOver(back: CastHandBack) {
        standsStill = !back.plays
        _state.update { it.copy(selectedQuality = back.quality) }
        castTroubleText(back.tvName, back.trouble)?.let(::showNotice)
    }

    /** Whether what plays can go on on a TV: a title of a server this can ask, and not a channel or a trailer. */
    val canCast: Boolean
        get() =
            cast != null &&
                channelId == null &&
                trailerItemId == null &&
                !isForeignDownload &&
                serverId?.let { isFor(client, it) } == true

    /** Goes on on the TV [id] once it is connected; until then it plays here. */
    fun castTo(id: String) {
        if (canCast) cast?.castTo(id, owner = this, request = ::leaveForTv)
    }

    /** What the TV is to play, and from here on nothing does here. Null at the end, when there is nothing to go on with. */
    private fun leaveForTv(): CastRequest? {
        val item = currentItem ?: return null
        val server = serverId ?: return null
        if (!canCast || isHandlingEnd || isChangingEpisode) return null
        val ticks = goOnTicks
        val request =
            CastRequest(
                client = client,
                serverId = server,
                itemId = item.id,
                startMs = ticks / Ticks.PER_MS,
                quality = _state.value.selectedQuality,
                plays = if (isBackgrounded) playedWhenLeft else isMeantToPlay(),
            )
        listOf(initialLoad, prepareJob, downloadJob, watchdogJob, segmentsJob).forEach { it?.cancel() }
        stopProgressLoop()
        segmentTracker = null
        player.pause()
        localKey?.takeIf { isOwnMediaLoaded }?.let {
            // Told now and not whenever it is next in reach: by then the TV is further on.
            downloads.savePlaybackPositionAndSync(it, ticks)
        }
        reports.retire(ticks)
        isOwnMediaLoaded = false
        val prior = currentSource
        currentSource = null
        player.stop()
        // This may be gone in a moment, and the reports aren't.
        prior?.takeIf { it.isTranscoding }?.playSessionId?.let { session -> reports.send { engine.stopTranscode(session) } }
        _state.update { it.copy(isLoading = true, error = null, errorRetryable = false, switchingTo = null, skipSegment = null) }
        lastGoodPositionMs = ticks / Ticks.PER_MS
        isOnTv.value = true
        return request
    }

    private fun isMeantToPlay() = player.playWhenReady || (_state.value.isLoading && !standsStill)

    /**
     * Goes on here once the TV is done with what this handed over, for as long as this is called. The screen calls it while
     * it is in front: usually the TV's controls have taken its place by then, and this player is gone. But when the app was
     * left meanwhile, or the TV gave up at once, it is still there with nothing to play.
     */
    suspend fun returnFromTv() {
        val cast = cast ?: return
        combine(isOnTv, cast.isInUse) { isOnTv, isInUse -> isOnTv && !isInUse }.collect { if (it) takeBack(cast) }
    }

    private fun takeBack(cast: CastPlayback) {
        isOnTv.value = false
        val back = cast.takeBack(this)?.takeIf { it.serverId == serverId }
        if (back?.hasEnded == true) {
            _state.update { it.copy(playbackEnded = true) }
            return
        }
        if (back == null) {
            // Nothing is known of it. The place it left from is.
            standsStill = true
            retryPlayback()
            return
        }
        initialLoad?.cancel()
        prepareJob?.cancel()
        // Another episode's have nothing to do with this one, and a download may be of the first.
        recovery.nextItem()
        localKey = null
        lastGoodPositionMs = back.positionMs
        goesOnFrom = back
        initialLoad = scope.launch { loadInitial() }
    }

    private fun startWatchdog() {
        watchdogJob?.cancel()
        watchdogJob =
            scope.launch {
                delay(CONNECT_WATCHDOG_MS)
                if (_state.value.isLoading && currentSource == null) {
                    _state.update {
                        it.copy(
                            isLoading = false,
                            error =
                                if (offersDownloads &&
                                    client.capabilities.downloads &&
                                    channelId == null
                                ) {
                                    CONNECT_FAILED_OFFER_MESSAGE
                                } else {
                                    CONNECT_FAILED_MESSAGE
                                },
                            errorRetryable = true,
                        )
                    }
                }
            }
    }

    /** The download to play for [id] and its video file, or null to stream. */
    private suspend fun localDownload(id: String): Pair<DownloadKey, java.io.File>? {
        val serverId = downloadServerId ?: localKey?.serverId?.takeIf { isForeignDownload }
        val key = downloads.playableDownload(id, serverId, activeServerId()) ?: return null
        val file = downloads.openVideo(this, key) ?: return null
        return key to file
    }

    /**
     * Plays a completed download from local storage: no negotiation, restore the
     * locally-saved position, and defer all progress reporting to the offline sync
     * path. Nothing waits for the server, which can take seconds to be out of reach:
     * see [askAboutDownload] for what it knows better.
     */
    private suspend fun prepareLocal(
        key: DownloadKey,
        localFile: java.io.File,
        /** Start here instead of the saved position: Replay starts again at zero. */
        startTicksOverride: Long? = null,
    ) {
        if (key != localKey) isOwnMediaLoaded = false
        localKey = key
        downloadJob?.cancel()
        hasMoved = false
        val entity =
            downloads.downloadedItem(key) ?: run {
                _state.update { it.copy(isLoading = false, error = uiText(R.string.player_download_load_failed)) }
                return
            }
        val item = OfflineReconstruction.asBaseItemDto(entity)
        currentItem = item
        startTracks(item)
        stallDetector.reset()

        val startTicks = startTicksOverride ?: if (startsOver) 0 else WatchedDownload.resumeTicks(entity, entity.localPositionTicks)

        // Auto-play-next from a stream onto a download: the stream's server
        // transcode is no longer anyone's, so end it now.
        val prior = currentSource
        currentSource = null
        handoff.retire(prior?.takeIf { it.isTranscoding }?.playSessionId, startTicks / Ticks.PER_MS)

        // Side-load any subtitles that were downloaded alongside the video as
        // local VTT tracks (Swift MobilePlayerView local subtitle configs).
        val subConfigs = mutableListOf<MediaItem.SubtitleConfiguration>()
        val subTracks = mutableListOf<SubtitleTrack>()
        for (sub in entity.subtitles) {
            if (!sub.isInVideo) {
                val file = downloads.localSubtitleFile(key, sub.fileName) ?: continue
                subConfigs.add(
                    MediaItem.SubtitleConfiguration
                        .Builder(android.net.Uri.fromFile(file))
                        .setMimeType(MimeTypes.TEXT_VTT)
                        .setLanguage(sub.language)
                        .setId(PlayerTracks.addedSubtitleId(sub.subtitleIndex))
                        .build(),
                )
            }
            subTracks.add(
                SubtitleTrack(
                    index = sub.subtitleIndex,
                    displayName = sub.displayTitle,
                    languageCode = sub.language,
                    isExternal = !sub.isInVideo,
                ),
            )
        }

        val mediaItem =
            MediaItem
                .Builder()
                .setUri(android.net.Uri.fromFile(localFile))
                .setSubtitleConfigurations(subConfigs)
                .setMediaMetadata(mediaMetadataFor(item))
                .build()
        handoff.handOver()
        player.setMediaItem(mediaItem, startTicks / Ticks.PER_MS)
        isOwnMediaLoaded = true
        downloads.startedPlaying(key, startTicks)
        player.prepare()

        // The viewer's pick, else the user's preferences. The file's audio tracks aren't listed: only their language can be asked for.
        picks.audio?.language?.let { desiredAudioLanguage = it }
        desiredSubtitleIndex =
            picks.subtitle?.findIn(subTracks)?.index ?: if (subTracks.isEmpty() || !settings.subtitlesEnabled.value) {
                PlayerUiState.OFF_SUBTITLE
            } else {
                val pref = settings.preferredSubtitleLanguage.value
                val match =
                    pref.takeIf { it.isNotEmpty() }?.let { p ->
                        subTracks.firstOrNull { LanguageMatcher.matches(it.languageCode, p) }
                    }
                (match ?: subTracks.first()).index
            }
        // Not even for a moment once the viewer has left: asking to play stops other apps' music.
        player.playWhenReady = !isBackgrounded && !standsStill
        standsStill = false

        reports.retire(startTicks)
        askAboutDownload(entity, isFromItsPlace = startTicksOverride == null && !startsOver)

        _state.update {
            it.copy(
                isLoading = false,
                error = null,
                errorRetryable = false,
                activeQuality = null,
                switchingTo = null,
                title = titleFor(item),
                subtitle = subtitleFor(item),
                streamInfo = StreamInfo(StreamMethod.DIRECT_PLAY, null, isDownloaded = true),
                audioTracks = emptyList(),
                subtitleTracks = if (subTracks.isEmpty()) emptyList() else listOf(SubtitleTrack.OFF) + subTracks,
                selectedSubtitleIndex = desiredSubtitleIndex,
                selectedQuality = QualityOption.AUTO,
            )
        }
        applyTrackSelections()
        refreshPlaying()
        loadSegments(item)
        // Local playback needs the checkpoint loop too. It was never started
        // here, so a downloaded item's position was persisted exactly once, in
        // onCleared.
        startProgressLoop()
    }

    /**
     * What the server knows of the download that plays, beside playback: its pictures and chapters, and where it was left
     * on another device. From here on it is told of this one too, live as with a stream, so that other clients' Continue
     * Watching keeps up. Without an answer the position is saved here and told later.
     */
    private fun askAboutDownload(
        row: DownloadedItemEntity,
        /** Goes on from where it was left, rather than from its start. */
        isFromItsPlace: Boolean,
    ) {
        // Another server would answer for another title or person, and be told how far this one got.
        if (isForeignDownload) return
        val asked = android.os.SystemClock.elapsedRealtime()
        downloadJob =
            scope.launch {
                val item = runCatchingCancellable { client.getItem(row.itemId) }.getOrNull() ?: return@launch
                downloads.saveChapters(row.key, item.chapters)
                if (localKey != row.key || !isOwnMediaLoaded || isHandlingEnd || isChangingEpisode) return@launch
                currentItem = item
                _state.update { it.copy(title = titleFor(item), subtitle = subtitleFor(item)) }
                // An older download doesn't say all of where it belongs.
                if (item.seriesId != row.seriesId || item.seasonId != row.seasonId) lookUpNeighbours(item)
                val serverTicks = WatchedDownload.resumeTicks(row, item.userData?.playbackPositionTicks ?: 0)
                if (isFromItsPlace && !hasMoved && serverTicks > absolutePositionMs * Ticks.PER_MS) {
                    // Too late to take the viewer elsewhere. Not told either: that would take the server's place back.
                    if (android.os.SystemClock.elapsedRealtime() - asked > SETTLE_MS) return@launch
                    player.seekTo(serverTicks / Ticks.PER_MS)
                }
                val fromTicks = absolutePositionMs * Ticks.PER_MS
                reports.start(
                    ProgressReporter(
                        client = client,
                        itemId = item.id,
                        playSessionId = null,
                        reportedPlayMethod = PlayMethod.DIRECT_PLAY.reportedPlayMethod,
                        resumePositionTicks = fromTicks,
                    ),
                    fromTicks,
                )
                bringBackToContinueWatching(item)
            }
    }

    /** Resume threshold: only auto-resume when saved position exceeds the setting. */
    private fun resumeTicksFor(
        item: BaseItemDto,
        fromBeginning: Boolean,
    ): Long {
        if (fromBeginning) return 0
        val saved = item.userData?.playbackPositionTicks ?: 0
        val thresholdTicks = settings.resumeThresholdSeconds.value.toLong() * Ticks.PER_SECOND
        return if (saved > thresholdTicks) saved else 0
    }

    /**
     * Negotiate + prepare the player at [startTicks]. Shared by initial load,
     * quality change, audio change (when transcoding), and next-episode.
     */
    private suspend fun prepare(
        item: BaseItemDto,
        startTicks: Long,
        quality: QualityOption,
        forceTranscode: Boolean,
    ) {
        _state.update { it.copy(isLoading = true, error = null, errorRetryable = false, playbackEnded = false) }
        stopProgressLoop()
        // A pick can come before the next episode's own download is looked up: this isn't the place in the last one's.
        if (localKey?.itemId != item.id) localKey = null
        // The stream being replaced is reported stopped now, and no reporter
        // exists until the new one plays: otherwise a play/pause during the
        // negotiation still posted progress under the old PlaySessionId, and
        // the dashboard showed two sessions until the server timed one out.
        reports.retire(startTicks)
        stallDetector.reset()
        // Where a recovery restarts if this stream fails before it plays a
        // frame: the position asked for, not zero.
        lastGoodPositionMs = startTicks / Ticks.PER_MS
        // Tear down any prior server transcode before re-negotiating (Swift
        // teardown). Captured and cleared here rather than read again later, so
        // the source being torn down is unambiguously the one this call saw.
        val priorSource = currentSource
        currentSource = null
        handoff.retire(priorSource?.takeIf { it.isTranscoding }?.playSessionId, startTicks / Ticks.PER_MS)

        val settingsCap = settings.maxBitrate.value
        val maxBitrate = BitrateResolver.effectiveMaxBitrate(quality.maxBitrate, settingsCap)
        // A Settings cap with no resolution tier still needs a width: with
        // none the server re-encodes at the source resolution, a blocky 4K
        // encode at a few Mbps. (Auto picks its width after measuring, in
        // PlaybackEngine; Unlimited never downscales.)
        val maxWidth =
            quality.maxWidth
                ?: maxBitrate?.takeIf { it != BitrateResolver.NO_CAP }?.let { AutoBitrate.maxWidth(it) }

        // An image subtitle can only be shown on a transcode by burning it in,
        // and a burn-in must defeat Force Direct Play (the Roku lesson).
        // One that only comes with the stream doesn't force one: a direct play has it too.
        val wantsBurnIn =
            serverSubtitle && desiredSubtitleTrack()?.delivery == SubtitleDelivery.BURN_IN
        val transcodeForced = forceTranscode || wantsBurnIn
        forceTranscodeActive = forceTranscode

        val source =
            runCatchingCancellable {
                engine.negotiate(
                    itemId = item.id,
                    resumeTicks = startTicks,
                    maxBitrate = maxBitrate,
                    // The bitrate cap alone never changed resolution; this is
                    // what makes a "720p" pick actually deliver 720p.
                    maxWidth = maxWidth,
                    forceDirectPlay = settings.forceDirectPlay.value,
                    forceTranscode = transcodeForced,
                    audioStreamIndex = desiredAudioIndex,
                    // Always explicit: -1 unless the user asked for an image
                    // track to be burned in. A null let the server apply its
                    // own default and burn in a track the app showed as "Off".
                    subtitleStreamIndex =
                        SubtitleDecisions.serverIndex(
                            desiredSubtitleTrack()?.takeUnless(::isUnaskedBurnIn),
                            transcoding = transcodeForced,
                        ),
                    // Without an explicit pick, the server is told the preferred
                    // language: on a transcode it, not ExoPlayer, picks the track.
                    preferredAudioLanguage = desiredAudioLanguage,
                    picks = if (hasChosenTracks) TrackPicks() else picks,
                    defaultSubtitle = ::subtitleToAskFor,
                )
            }.getOrElse { e ->
                if (e is kotlinx.coroutines.CancellationException) throw e
                _state.update { s ->
                    s.copy(
                        isLoading = false,
                        switchingTo = null,
                        // Its answer wouldn't change.
                        errorRetryable = e !is PlexError.PlaybackRefused,
                        error = negotiationFailed(e),
                    )
                }
                return
            }
        currentSource = source

        // Once per item: a quality change must not take the viewer's choice back.
        if (!hasChosenTracks) {
            chooseTracks(source)
        } else if (isSubtitleAutomatic && !source.mayBurnIn && source.subtitleTracks.any(::isUnaskedBurnIn)) {
            chooseSubtitle(source)
        }
        checkAppliedSubtitle(source)
        // Each version of a title has its own scrubbing pictures.
        _trickplay.value = TrickplayMath.select(item.id, item.trickplay, preferredMediaSourceId = source.mediaSourceId)

        val mediaItem = buildMediaItem(item, source)
        // A progressive direct play holds one transfer open and stops reading
        // when the buffer is full; HLS segments are fetched whole.
        throughputMeter.reset(cutOnLoadPause = !source.isTranscoding)
        handoff.handOver()
        player.setMediaItem(mediaItem, source.playerStartPositionMs)
        isOwnMediaLoaded = true
        player.prepare()
        player.playWhenReady = !isBackgrounded && !standsStill
        standsStill = false

        reports.start(
            ProgressReporter(
                client = client,
                itemId = item.id,
                playSessionId = source.playSessionId,
                reportedPlayMethod = source.playMethod.reportedPlayMethod,
                resumePositionTicks = startTicks,
            ),
            startTicks,
        )
        startProgressLoop()

        _state.update {
            it.copy(
                isLoading = false,
                // Retract any error the connect watchdog stamped while we were
                // negotiating. The watchdog fires at 5s on (isLoading &&
                // currentSource == null), which a slow-but-successful transcode
                // negotiation satisfies -- without this, "Can't connect to
                // server" stayed painted over video that was playing fine, with
                // no way to dismiss it.
                error = null,
                errorRetryable = false,
                switchingTo = null,
                activeQuality = activeQualityText(quality, source.negotiatedCap),
                title = titleFor(item),
                subtitle = subtitleFor(item),
                streamInfo = source.streamInfo,
                audioTracks = source.audioTracks,
                subtitleTracks = source.subtitleTracks,
                // An explicit pick wins. Re-deriving by language put the
                // checkmark on the FIRST same-language track regardless of which
                // one the server actually baked in, and showed no checkmark at
                // all for an untagged track.
                selectedAudioIndex =
                    desiredAudioIndex
                        ?: source.audioTracks
                            .firstOrNull { t ->
                                t.languageCode != null && LanguageMatcher.matches(t.languageCode, desiredAudioLanguage)
                            }?.index
                        ?: source.defaultAudioIndex,
                selectedSubtitleIndex = desiredSubtitleIndex,
                selectedQuality = quality,
            )
        }
        applyTrackSelections()
        refreshPlaying()
        if (channelId == null) bringBackToContinueWatching(item)
        loadSegments(item)
    }

    /** Watching a series here brings it back if it was removed from Continue Watching. */
    private fun bringBackToContinueWatching(item: BaseItemDto) {
        scope.launch { runCatchingCancellable { continueWatchingHides.onPlaybackStarted(client, item) } }
    }

    /** A title is about to play: nothing is known of its tracks yet. */
    private fun startTracks(item: BaseItemDto) {
        if (remembersPicks) {
            // None left after a night's pause: the next episode goes on with those in hand.
            picks = trackMemory.recall(picksOwner, item).takeUnless { it.isEmpty } ?: picks
            // Again, so that they last from now on.
            rememberPicks()
        }
        hasChosenTracks = false
        desiredAudioIndex = null
        desiredAudioLanguage = settings.preferredAudioLanguage.value.takeIf { it.isNotEmpty() }
        desiredSubtitleIndex = PlayerUiState.OFF_SUBTITLE
        serverSubtitle = false
        lookUpNeighbours(item)
    }

    /** The viewer's picks among this item's tracks, else what the settings say. */
    private fun chooseTracks(source: PlaybackSource) {
        hasChosenTracks = true
        picks.audio?.findIn(source.audioTracks)?.let {
            desiredAudioIndex = it.index
            desiredAudioLanguage = it.languageCode
        }
        chooseSubtitle(source)
    }

    private fun chooseSubtitle(source: PlaybackSource) {
        val picked = picks.subtitle?.findIn(source.subtitleTracks)
        isSubtitleAutomatic = picked == null
        val subtitle = picked ?: initialSubtitleSelection(source.subtitleTracks, source.mayBurnIn)
        desiredSubtitleIndex = subtitle?.index ?: PlayerUiState.OFF_SUBTITLE
        serverSubtitle = SubtitleDecisions.needsServer(subtitle, source.carriesEmbeddedSubtitles)
    }

    /** For the engine: what a stream has to be asked for with, before its tracks are known here. */
    private fun subtitleToAskFor(
        tracks: List<SubtitleTrack>,
        mayBurnIn: Boolean,
    ): SubtitleTrack? {
        if (!hasChosenTracks || (!mayBurnIn && tracks.any(::isUnaskedBurnIn))) return initialSubtitleSelection(tracks, mayBurnIn)
        // It was in the file that played. Should this be a conversion, it has to come with it.
        return tracks.firstOrNull { it.index == desiredSubtitleIndex && it.delivery == SubtitleDelivery.WITH_STREAM }
    }

    /** The one that is on, should it convert the picture without anybody having picked it. */
    private fun isUnaskedBurnIn(track: SubtitleTrack): Boolean =
        isSubtitleAutomatic && track.isBurnedInWhenConverted && track.index == desiredSubtitleIndex

    /**
     * The server may not have put the subtitle in the stream (on Plex somebody it is shared with may not be allowed to
     * have it chosen): then none is on, and the menu mustn't say otherwise.
     */
    private fun checkAppliedSubtitle(source: PlaybackSource) {
        val applied = source.appliedSubtitleIndex ?: return
        val wanted = source.subtitleTracks.firstOrNull { !it.isOff && it.index == desiredSubtitleIndex }
        serverSubtitle = SubtitleDecisions.needsServer(wanted, source.carriesEmbeddedSubtitles)
        if (!serverSubtitle || applied == desiredSubtitleIndex) return
        desiredSubtitleIndex = PlayerUiState.OFF_SUBTITLE
        serverSubtitle = false
        showNotice(uiText(R.string.player_notice_subtitles_failed))
    }

    /** Never an exception's own text: that is a resolved host name or an OkHttp internal. Plex's refusal is written for the viewer. */
    private fun negotiationFailed(error: Throwable): UiText =
        when (error) {
            is PlexError.PlaybackRefused -> error.words
            is PlexError.Network -> NEGOTIATION_FAILED_MESSAGE
            is PlexError -> failed(ServerFailure.of(error), R.string.player_title_play_failed)
            else -> NEGOTIATION_FAILED_MESSAGE
        }

    private fun pick(change: (TrackPicks) -> TrackPicks) {
        picks = change(picks)
        rememberPicks()
    }

    /** On a channel, picks last until it is left: they are not about whatever happened to be on. */
    private val remembersPicks: Boolean get() = trailerItemId == null && channelId == null

    private fun rememberPicks() {
        val item = currentItem ?: return
        if (remembersPicks) trackMemory.remember(picksOwner, item, picks)
    }

    /**
     * The default subtitle for this item: the preferred language among text
     * tracks. An image track is never auto-selected: showing one on a
     * transcode means a burn-in the user did not ask for.
     */
    private fun initialSubtitleSelection(
        tracks: List<SubtitleTrack>,
        mayBurnIn: Boolean,
    ): SubtitleTrack? =
        SubtitleDecisions.initialSelection(
            tracks = tracks,
            subtitlesEnabled = settings.subtitlesEnabled.value,
            preferredLanguage = settings.preferredSubtitleLanguage.value,
            mayBurnIn = mayBurnIn,
            matches = LanguageMatcher::matches,
        )

    private fun desiredSubtitleTrack(): SubtitleTrack? =
        _state.value.subtitleTracks.firstOrNull { !it.isOff && it.index == desiredSubtitleIndex }

    /** The cache file for an extracted embedded track, keyed by server and file version (see [EmbeddedSubtitleCache]). */
    private fun embeddedSubtitleTarget(
        itemId: String,
        source: PlaybackSource,
        index: Int,
    ): java.io.File =
        java.io.File(
            getApplication<Application>().cacheDir,
            EmbeddedSubtitleCache.path(subtitlesOwner, itemId, source.mediaSourceId, index, source.sourceSize),
        )

    private fun embeddedSubtitleFile(
        itemId: String,
        source: PlaybackSource,
        index: Int,
    ): java.io.File? = embeddedSubtitleTarget(itemId, source, index).takeIf { it.isFile && it.length() > 0 }

    private var subtitleFetchJob: Job? = null
    private var subtitleFetchIndex: Int? = null

    /**
     * Fetches an embedded text track as VTT into the cache, then rebuilds the
     * media item at the same position with it side-loaded from the file.
     *
     * The server extracts an embedded track by reading the whole media file the
     * first time it is asked (68 s for one 1080p MKV, measured), far beyond the
     * player's 8 s HTTP read timeout, so it cannot be side-loaded by URL.
     */
    private fun fetchEmbeddedSubtitle(
        item: BaseItemDto,
        source: PlaybackSource,
        index: Int,
    ) {
        if (subtitleFetchJob?.isActive == true && subtitleFetchIndex == index) return
        subtitleFetchJob?.cancel()
        subtitleFetchIndex = index
        showNotice(uiText(R.string.player_notice_loading_subtitles))
        subtitleFetchJob =
            scope.launch {
                val bytes = engine.fetchSubtitleVtt(item.id, index, source.mediaSourceId)
                val target = embeddedSubtitleTarget(item.id, source, index)
                val saved =
                    bytes != null &&
                        runCatchingCancellable {
                            target.parentFile?.mkdirs()
                            target.writeBytes(bytes)
                        }.isSuccess
                // Still the same stream and still the wanted track: reload with it.
                if (saved && currentSource === source && desiredSubtitleIndex == index) {
                    val position = player.currentPosition
                    player.setMediaItem(buildMediaItem(item, source), position)
                    player.prepare()
                    applyTrackSelections()
                } else if (!saved) {
                    showNotice(uiText(R.string.player_notice_subtitles_failed))
                }
            }
    }

    /** A direct play hands the player the original container, embedded tracks and all. */
    private val PlaybackSource.carriesEmbeddedSubtitles: Boolean
        get() = playMethod == PlayMethod.DIRECT_PLAY

    /**
     * Side-loads, as selectable VTT tracks (id "sub-<index>"), every external
     * subtitle file plus the selected embedded text track when the stream does
     * not carry it (see [SubtitleDecisions.sideLoaded]). From Plex only the
     * selected one: it isn't VTT until it has been fetched.
     */
    private fun buildMediaItem(
        item: BaseItemDto,
        source: PlaybackSource,
    ): MediaItem {
        val playbackItemId = item.id
        val subConfigs =
            SubtitleDecisions
                .sideLoaded(source.subtitleTracks, desiredSubtitleIndex, source.carriesEmbeddedSubtitles)
                .filter { engine.servesSubtitleFilesAsVtt || it.index == desiredSubtitleIndex }
                .mapNotNull { track ->
                    val uri =
                        if (track.delivery == SubtitleDelivery.EMBEDDED_TEXT || !engine.servesSubtitleFilesAsVtt) {
                            // Only from a local copy; see fetchEmbeddedSubtitle.
                            embeddedSubtitleFile(item.id, source, track.index)?.let(android.net.Uri::fromFile) ?: run {
                                fetchEmbeddedSubtitle(item, source, track.index)
                                return@mapNotNull null
                            }
                        } else {
                            (engine.subtitleStreamUrl(playbackItemId, track.index, source.mediaSourceId) ?: return@mapNotNull null).toUri()
                        }
                    MediaItem.SubtitleConfiguration
                        .Builder(uri)
                        .setMimeType(MimeTypes.TEXT_VTT)
                        .setLanguage(track.languageCode)
                        .setId(PlayerTracks.addedSubtitleId(track.index))
                        .build()
                }
        return MediaItem
            .Builder()
            .setUri(source.streamUrl)
            .setSubtitleConfigurations(subConfigs)
            .setMediaMetadata(mediaMetadataFor(item))
            .build()
    }

    /** What the MediaSession, and so every system media surface, shows. */
    private fun mediaMetadataFor(item: BaseItemDto): MediaMetadata {
        val now =
            NowPlaying.from(item, getApplication<Application>().resources.episodeLetters()) {
                images.cardPoster(it, MEDIA_SESSION_ARTWORK_WIDTH)
            }
        return MediaMetadata
            .Builder()
            .setTitle(now.title)
            .setDisplayTitle(now.title)
            .setSubtitle(now.subtitle)
            // Most system surfaces render the artist line, not the subtitle.
            .setArtist(now.subtitle)
            .setArtworkUri(now.artworkUrl?.takeUnless { isForeignDownload }?.let(android.net.Uri::parse))
            .setMediaType(
                when {
                    trailerItemId != null -> MediaMetadata.MEDIA_TYPE_TRAILER
                    item.type == ItemType.EPISODE -> MediaMetadata.MEDIA_TYPE_TV_SHOW
                    item.type == ItemType.MOVIE -> MediaMetadata.MEDIA_TYPE_MOVIE
                    else -> MediaMetadata.MEDIA_TYPE_VIDEO
                },
            ).build()
    }

    /**
     * (Re)applies the desired audio-language and subtitle selections against the
     * player's current track list. Called on every onTracksChanged because tracks
     * aren't populated until after prepare.
     */
    private fun applyTrackSelections() {
        val builder = player.trackSelectionParameters.buildUpon()
        val source = currentSource
        val tracks = player.currentTracks

        // Audio. Language is only the fallback: it cannot pick between several
        // same-language tracks, and it does nothing at all for an untagged
        // commentary track. A conversion carries the one the server was asked for.
        desiredAudioLanguage?.let { builder.setPreferredAudioLanguage(it) }
        builder.clearOverridesOfType(C.TRACK_TYPE_AUDIO)
        desiredAudioIndex
            ?.takeIf { source?.isTranscoding == false }
            ?.let { index ->
                val listed = _state.value.audioTracks.map { PlayerTracks.Listed(it.index, it.languageCode) }
                PlayerTracks.inFile(tracks, C.TRACK_TYPE_AUDIO, listed, index)
            }?.let { builder.addOverride(TrackSelectionOverride(it.mediaTrackGroup, 0)) }

        // Subtitles. A burned-in track is in the picture, not a player track.
        builder.clearOverridesOfType(C.TRACK_TYPE_TEXT)
        val wanted = desiredSubtitleTrack()
        val isInFile = (isLocalPlayback || source?.carriesEmbeddedSubtitles == true) && wanted?.isExternal == false
        val group =
            when {
                wanted == null -> null
                isInFile -> {
                    val listed =
                        _state.value.subtitleTracks
                            .filter { !it.isOff && !it.isExternal }
                            .map { PlayerTracks.Listed(it.index, it.languageCode) }
                    PlayerTracks.inFile(tracks, C.TRACK_TYPE_TEXT, listed, wanted.index)
                }
                source?.appliedSubtitleIndex == wanted.index -> PlayerTracks.inStream(tracks)
                else -> PlayerTracks.addedSubtitle(tracks, wanted.index)
            }
        if (group != null) builder.addOverride(TrackSelectionOverride(group.mediaTrackGroup, 0))
        // Nothing rather than another track: Off, burned in, or not fetched yet. Only for
        // one inside the file that can't be told from the others does its language decide.
        builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, group == null && !isInFile)
        wanted?.languageCode?.let { builder.setPreferredTextLanguage(it) }
        player.trackSelectionParameters = builder.build()
    }

    // MARK: - Absolute position

    /**
     * How far into the ITEM playback is, in milliseconds.
     *
     * `player.currentPosition` is relative to the stream's timeline. Every
     * stream played now covers the whole title, so the two are the same; one
     * that begins elsewhere has an offset (see [ResumeTimeline]). While a stream
     * is being replaced the place is held here as well. Everything that means
     * "how far into the item" -- progress reports, re-negotiation, segment
     * matching, the scrubber -- must go through this, never through the raw
     * player position.
     *
     * Getting this wrong silently destroys progress: every client goes on from
     * the place that is reported.
     */
    val absolutePositionMs: Long
        get() = handoff.heldPositionMs ?: ResumeTimeline.absoluteMs(timelineOffsetMs, player.currentPosition)

    /** Where another stream of the current title goes on. Until it is in the player, the player is still at the end of the last one. */
    private val goOnTicks: Long
        get() = (if (isOwnMediaLoaded) absolutePositionMs else lastGoodPositionMs) * Ticks.PER_MS

    /**
     * Runtime of the ITEM in milliseconds. For an offset transcode
     * `player.duration` is only the remaining runtime, so prefer the item's own
     * RunTimeTicks and fall back to the player timeline plus the offset.
     */
    val absoluteDurationMs: Long
        get() {
            currentItem?.runTimeTicks?.takeIf { it > 0 }?.let { return it / Ticks.PER_MS }
            val playerDuration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: return 0
            return timelineOffsetMs + playerDuration
        }

    /** Where the current stream's timeline starts within the item (0 unless a transcode resumed mid-item). */
    private val timelineOffsetMs: Long
        get() = currentSource?.timelineOffsetMs ?: 0L

    /** Where the current item ends: a server may say that it is longer than its video. */
    private val endMs: Long
        get() = minOf(absoluteDurationMs, videoEndMs ?: Long.MAX_VALUE)

    /** Absolute item position -> a position on the current stream's timeline. */
    private fun toTimelineMs(absoluteMs: Long): Long = ResumeTimeline.timelineMs(timelineOffsetMs, absoluteMs)

    /**
     * Seek to an absolute position in the item, e.g. from the scrubber.
     *
     * A conversion covers the whole title, as a file does, so this is a plain
     * seek. Only a stream with an offset ([ResumeTimeline]) has nothing before
     * its start, and a target there has to be re-negotiated.
     *
     * A target past the end is no place in the item. Going there would end it and count it as watched, so it is ignored.
     */
    fun seekToAbsolute(absoluteMs: Long) {
        if (channelId != null || isPastTheEnd(absoluteMs)) return
        hasMoved = true
        val target = absoluteMs.coerceAtLeast(0)
        val item = currentItem
        if (item != null && ResumeTimeline.requiresRenegotiation(timelineOffsetMs, target)) {
            renegotiate {
                // Keep whatever forced the transcode (a quality pick, a
                // recovery step). This used to pass false, so a backward scrub
                // quietly dropped a 720p pick back to the original file while
                // the menu still said 720p.
                prepare(item, target * Ticks.PER_MS, _state.value.selectedQuality, forceTranscode = forceTranscodeActive)
            }
            return
        }
        player.seekTo(toTimelineMs(target))
    }

    /** The end itself isn't: the bar goes there. Nor is the moment by which an item is said to be longer than its video. */
    private fun isPastTheEnd(ms: Long): Boolean {
        val runtimeMs = absoluteDurationMs
        return runtimeMs > 0 && (ms > runtimeMs || (ms < runtimeMs && ms > endMs + END_SLACK_MS))
    }

    /**
     * Rewind / Forward by [deltaMs] from the player chrome or PiP. Through the
     * absolute position, not player.seekBack(), which knows neither an offset
     * nor a place that is held while the stream is replaced. Forward goes no further than the end, and so ends the item there.
     */
    fun skipBy(deltaMs: Long) {
        seekToAbsolute(ResumeTimeline.skipTargetMs(absolutePositionMs, deltaMs, endMs))
    }

    // MARK: - Public actions (from the player chrome)

    fun setSpeed(speed: Float) {
        if (channelId != null) return
        player.setPlaybackSpeed(speed)
        _state.update { it.copy(speed = speed) }
    }

    fun selectQuality(quality: QualityOption) {
        val item = currentItem ?: return
        if (isForeignDownload) {
            showNotice(if (client.isConfigured) OTHER_SERVER_MESSAGE else NO_SERVER_MESSAGE)
            return
        }
        // The viewer's pick is theirs: adaptive Auto never overrides it.
        adaptiveAuto.onViewerPick()
        val posTicks = goOnTicks
        // A manual pick starts the ladder afresh from the new tier.
        recovery.reset()
        if (waitsForNextStream()) {
            _state.update { it.copy(selectedQuality = quality) }
            return
        }
        _state.update { it.copy(switchingTo = uiText(R.string.player_notice_switching, quality.menuText())) }
        renegotiate {
            prepare(item, posTicks, quality, forceTranscode = quality.forcesTranscode)
            if (currentSource != null) _state.value.activeQuality?.let { showNotice(uiText(R.string.player_notice_quality, it)) }
        }
    }

    /** The Retry button on an error: start again at the same place, with a fresh recovery budget. */
    fun retryPlayback() {
        recovery.reset()
        // It may still be waiting for a slow server, and would start a second stream beside this one.
        initialLoad?.cancel()
        if (channelId != null) {
            _state.update { it.copy(isLoading = true, error = null, errorRetryable = false) }
            val wanted = aimedAt ?: tuned?.channel?.id ?: channelId
            startWatchdog()
            renegotiate { watch { tuner.tune(wanted) } }
            return
        }
        val item = currentItem.takeIf { goesOnFrom == null }
        if (item == null) {
            _state.update { it.copy(isLoading = true, error = null, errorRetryable = false) }
            initialLoad = scope.launch { loadInitial() }
            return
        }
        val local = localKey
        if (local != null) {
            renegotiate {
                _state.update { it.copy(isLoading = true, error = null, errorRetryable = false) }
                val file = downloads.localVideoFile(local)
                if (file != null) {
                    prepareLocal(local, file)
                } else {
                    _state.update { it.copy(isLoading = false, error = uiText(R.string.player_download_load_failed)) }
                }
            }
            return
        }
        val posTicks = lastGoodPositionMs * Ticks.PER_MS
        renegotiate { prepare(item, posTicks, _state.value.selectedQuality, forceTranscode = forceTranscodeActive) }
    }

    // MARK: - Recovery

    /**
     * Runs one step of the recovery ladder at the same position: retry, fall
     * back to a transcode, step down a tier, or give up with a readable error
     * and Retry. See [PlaybackRecoveryPlan] for the policy.
     */
    private fun recover(failure: PlaybackFailure) {
        val item = currentItem
        val source = currentSource
        if (isLocalPlayback || item == null || source == null) {
            // A file on disk has no ladder: there is nothing to lower.
            _state.update {
                it.copy(isLoading = false, errorRetryable = true, error = failure.exhaustedWords)
            }
            return
        }
        // A step already in flight owns the next decision.
        if (prepareJob?.isActive == true) return

        val decision =
            recovery.next(
                failure = failure,
                isTranscoding = source.isTranscoding,
                currentBitrate = source.deliveredBitrate ?: source.negotiatedCap.takeIf { it in 1 until BitrateResolver.NO_CAP },
            )
        if (decision == RecoveryDecision.GiveUp) {
            player.stop()
            _state.update {
                it.copy(
                    isLoading = false,
                    switchingTo = null,
                    errorRetryable = true,
                    error = failure.exhaustedWords,
                )
            }
            return
        }
        recoveryNotice(decision)?.let(::showNotice)
        val posTicks = lastGoodPositionMs * Ticks.PER_MS
        val quality = _state.value.selectedQuality
        when (decision) {
            RecoveryDecision.Retry ->
                renegotiate { prepare(item, posTicks, quality, forceTranscode = forceTranscodeActive) }
            RecoveryDecision.ForceTranscode ->
                renegotiate { prepare(item, posTicks, quality, forceTranscode = true) }
            is RecoveryDecision.StepDown -> {
                // Remember what the link could not carry, so the next title's
                // Auto does not start above it again.
                if (failure == PlaybackFailure.STALL || failure == PlaybackFailure.NETWORK) {
                    source.deliveredBitrate?.let(engine::noteLinkLimit) ?: decision.to.maxBitrate?.let { engine.noteLinkLimit(it * 2) }
                    // A link step-down from Auto is Auto's own: it may step
                    // back up once the link recovers. A decode step-down is
                    // not, since going back up would fail the same way.
                    adaptiveAuto.onStepDown(fromViewerAuto = adaptiveAuto.isViewerOnAuto(settings.maxBitrate.value, quality))
                }
                // The step becomes the selected quality, so the menu and the
                // next episode match what is actually playing.
                renegotiate { prepare(item, posTicks, decision.to, forceTranscode = true) }
            }
            RecoveryDecision.GiveUp -> Unit
        }
    }

    // MARK: - Adaptive Auto

    /**
     * A reading of what the player just downloaded at: remembered for this
     * server and link, then asked whether Auto (or its own step-down) is now
     * holding the stream needlessly low.
     */
    private fun onThroughputReading(reading: ThroughputMeter.Reading) {
        if (isLocalPlayback || currentSource == null || !client.capabilities.adaptiveQuality) return
        engine.recordThroughput(reading.bitsPerSecond, reading.bytes)
        considerSustainedUpgrade()
    }

    /**
     * Rebuilds at the current position back on Auto when the link now carries
     * the source, or at least twice the current cap; the negotiation then
     * picks the best stream the link carries. See [AdaptiveAuto.sustainedUpgrade].
     */
    private fun considerSustainedUpgrade() {
        val item = currentItem ?: return
        val source = currentSource ?: return
        if (prepareJob?.isActive == true || isHandlingEnd) return
        val status = engine.autoStatus()
        val decision =
            AdaptiveAuto.sustainedUpgrade(
                SustainedUpgradeContext(
                    isAuto = adaptiveAuto.isViewerOnAuto(settings.maxBitrate.value, _state.value.selectedQuality),
                    linkKind = status.linkKind,
                    autoCap = status.cap,
                    activeCap = source.negotiatedCap,
                    sourceBitrate = source.sourceBitrate,
                    sustainedBitrate = status.sustainedBitrate,
                    isTranscoding = source.isTranscoding,
                    isBusy = player.playbackState == Player.STATE_BUFFERING,
                    msSinceRecovery = recovery.msSinceRecovery,
                    msSinceQualityChange = adaptiveAuto.msSinceQualityChange(),
                    failedUpgrades = adaptiveAuto.failedUpgrades,
                ),
            )
        if (decision != UpgradeDecision.Now) return
        adaptiveAuto.onUpgrade()
        val posTicks = absolutePositionMs * Ticks.PER_MS
        showNotice(uiText(R.string.player_notice_raising_quality))
        renegotiate { prepare(item, posTicks, QualityOption.AUTO, forceTranscode = recovery.transcodeRequiredByDevice) }
    }

    private fun showNotice(text: UiText) {
        noticeJob?.cancel()
        _state.update { it.copy(notice = text) }
        noticeJob =
            scope.launch {
                delay(NOTICE_MS)
                _state.update { if (it.notice == text) it.copy(notice = null) else it }
            }
    }

    /** Called from the tick loop: watches for stalls and for a long enough healthy stretch to reset the budget. */
    private fun watchHealth() {
        if (isLocalPlayback || currentSource == null || prepareJob?.isActive == true) return
        if (player.isPlaying) {
            lastGoodPositionMs = absolutePositionMs
            recovery.played(SEGMENT_POLL_MS)
        }
        val stalled =
            stallDetector.update(
                isBuffering = player.playbackState == Player.STATE_BUFFERING,
                wantsToPlay = player.playWhenReady,
                isPlaying = player.isPlaying,
            )
        if (stalled) recover(PlaybackFailure.STALL)
    }

    /**
     * Runs a re-negotiation as the ONLY one in flight.
     *
     * Every re-negotiation mints a fresh playSessionId server-side, and prepare()
     * tears down whatever currentSource happens to be at entry. Two overlapping
     * calls therefore both tore down the ORIGINAL source, both started a
     * transcode, and whichever playSessionId was not currentSource at teardown
     * was never passed to stopTranscode -- an orphaned ffmpeg process on the
     * server until it timed out, plus two overlapping sessions on the dashboard.
     *
     * That was easy to trigger because the settings sheet does not dismiss on
     * selection and the loading spinner is hidden behind it, so tapping a second
     * quality is the natural response to the first appearing to do nothing.
     */
    private fun renegotiate(block: suspend () -> Unit) {
        val previous = prepareJob
        prepareJob =
            scope.launch {
                // cancelAndJoin, not cancel: the prior call must be fully
                // unwound before this one reads currentSource, or we are back to
                // two coroutines tearing down the same source.
                previous?.cancelAndJoin()
                block()
            }
    }

    fun selectAudioTrack(track: AudioTrack) {
        desiredAudioLanguage = track.languageCode
        // Language alone cannot distinguish stereo / 5.1 / commentary, which are
        // routinely all tagged "eng" -- and a commentary track often has no
        // language tag at all, which made the tap a literal no-op. Remember the
        // index and override on it.
        desiredAudioIndex = track.index
        pick { it.copy(audio = AudioPick(track)) }
        tellServer(audio = track.index)
        _state.update { it.copy(selectedAudioIndex = track.index) }
        val source = currentSource
        val item = currentItem
        if (source != null && item != null && source.isTranscoding && !waitsForNextStream()) {
            // A transcode bakes the audio track server-side → re-negotiate.
            val posTicks = goOnTicks
            renegotiate {
                prepare(item, posTicks, _state.value.selectedQuality, forceTranscode = true)
            }
        } else {
            applyTrackSelections()
        }
    }

    fun selectSubtitle(index: Int) {
        val tracks = _state.value.subtitleTracks
        val from = desiredSubtitleTrack()
        val to = tracks.firstOrNull { !it.isOff && it.index == index }
        val source = currentSource
        val item = currentItem
        desiredSubtitleIndex = index
        isSubtitleAutomatic = false
        pick { it.copy(subtitle = SubtitlePick(to ?: SubtitleTrack.OFF)) }
        tellServer(subtitle = index)
        _state.update { it.copy(selectedSubtitleIndex = index) }
        val change =
            if (source == null || isLocalPlayback) {
                SubtitleChange.IN_PLAYER
            } else {
                SubtitleDecisions.change(from, to, source.carriesEmbeddedSubtitles).let {
                    val isStillToFetch = to?.delivery == SubtitleDelivery.EXTERNAL_FILE && !engine.servesSubtitleFilesAsVtt
                    if (it == SubtitleChange.IN_PLAYER && isStillToFetch) SubtitleChange.RELOAD else it
                }
            }
        when (change) {
            SubtitleChange.IN_PLAYER -> applyTrackSelections()
            SubtitleChange.RELOAD -> {
                // An embedded text track on a transcode: side-load it from
                // the server's VTT extraction. Same stream URL, so the server
                // transcode carries on; only the player's sources change.
                if (source != null && item != null) {
                    if (embeddedSubtitleFile(item.id, source, index) != null) {
                        val position = player.currentPosition
                        player.setMediaItem(buildMediaItem(item, source), position)
                        player.prepare()
                        applyTrackSelections()
                    } else {
                        // Reloads by itself once the track has been fetched.
                        fetchEmbeddedSubtitle(item, source, index)
                    }
                }
            }
            SubtitleChange.RENEGOTIATE -> {
                // Into or out of the stream, which only the server can do.
                serverSubtitle = SubtitleDecisions.needsServer(to, source?.carriesEmbeddedSubtitles == true)
                if (item != null && !waitsForNextStream()) {
                    val posTicks = goOnTicks
                    if (serverSubtitle) showNotice(uiText(R.string.player_notice_adding_subtitles))
                    renegotiate { prepare(item, posTicks, _state.value.selectedQuality, forceTranscode = forceTranscodeActive) }
                }
            }
        }
    }

    /** Where the server's own apps go by what was picked last, it is told: see [MediaServerClient.storeTrackPicks]. */
    private fun tellServer(
        audio: Int? = null,
        subtitle: Int? = null,
    ) {
        val source = currentSource?.takeUnless { isLocalPlayback } ?: return
        if (trailerItemId == null) scope.launch { runCatchingCancellable { client.storeTrackPicks(source.mediaSourceId, audio, subtitle) } }
    }

    /** Manual Skip Intro/Credits button. */
    fun skipCurrentSegment() {
        val segment = _state.value.skipSegment ?: return
        performSkip(segment)
    }

    private fun performSkip(segment: MediaSegmentDto) {
        segmentTracker?.markSkipped(segment.id)
        _state.update { it.copy(skipSegment = null) }
        val itemEndMs = endMs
        val targetMs = (segment.endSeconds * 1000).toLong()
        // A credit-skip that lands within 2s of the end, or past it, doesn't fire STATE_ENDED
        // on a seek, so run the end flow directly (Swift skipCurrentSegment).
        if (itemEndMs > 0 && targetMs >= itemEndMs - END_SLACK_MS) {
            onPlaybackEnded()
        } else {
            // Media segments are absolute item times; seekTo works on the
            // stream's timeline, which is the same unless the stream has an offset.
            player.seekTo(toTimelineMs(targetMs))
        }
    }

    // MARK: - Loops & reporting

    private fun startTickLoop() {
        tickJob?.cancel()
        tickJob =
            scope.launch {
                while (isActive) {
                    delay(SEGMENT_POLL_MS)
                    if (player.isPlaying) checkSegments()
                    watchHealth()
                }
            }
    }

    private fun startProgressLoop() {
        progressJob?.cancel()
        progressJob =
            scope.launch {
                while (isActive) {
                    delay(ProgressReporter.PROGRESS_INTERVAL_MS)
                    reportProgressNow()
                }
            }
    }

    private fun stopProgressLoop() {
        progressJob?.cancel()
        progressJob = null
    }

    private fun reportProgressNow() {
        // Once the item has ended it has been reported finished (and a download's
        // full runtime saved). The pause that holds the picture under the Up Next
        // screen must not report a credits position after that.
        if (isHandlingEnd || !isOwnMediaLoaded) return
        val posTicks = absolutePositionMs * Ticks.PER_MS
        // Local playback builds no ProgressReporter, so this loop used to be a
        // complete no-op for downloaded items: the ONLY persistence point was
        // onCleared. Streaming checkpointed every 5s while offline viewing had
        // no safety net at all, so an OS reclaim or a crash mid-item lost the
        // position entirely and the item restarted from zero.
        val local = localKey
        if (local != null && trailerItemId == null) {
            downloads.savePlaybackPosition(local, posTicks)
            // Fall through: a download watched online also reports live (the
            // reporter only exists when the server answered at start).
        }
        // Queued behind any report already in flight, so a pause report and the
        // next periodic one cannot reach the server in the wrong order.
        reports.progress(posTicks, isPaused = !player.isPlaying)
    }

    private var segmentsJob: Job? = null

    /**
     * Looks up [item]'s intro and credits beside playback, never as part of
     * starting it. Awaited there, a server slow to answer kept the spinner over
     * a picture already playing, and a stream that failed meanwhile was left
     * dead: [recover] takes a prepare still running for a step in flight.
     */
    private fun loadSegments(item: BaseItemDto) {
        segmentsJob?.cancel()
        segmentTracker = null
        _state.update { it.copy(skipSegment = null) }
        // Jellyfin finds them in episodes only; Plex marks a film's credits too.
        if (channelId != null || isForeignDownload || (item.type != ItemType.EPISODE && client.kind == ServerKind.JELLYFIN)) return
        segmentsJob =
            scope.launch {
                val segments = runCatchingCancellable { client.getMediaSegments(item.id) }.getOrDefault(emptyList())
                segmentTracker = SegmentSkipTracker(segments)
            }
    }

    private fun checkSegments() {
        val tracker = segmentTracker ?: return
        val posSeconds = absolutePositionMs / 1000.0
        val autoTarget = tracker.autoSkipTarget(posSeconds, settings.autoSkipIntro.value, settings.autoSkipCredits.value)
        if (autoTarget != null) {
            performSkip(autoTarget)
            return
        }
        val active = tracker.activeSegment(posSeconds)
        if (active?.id != _state.value.skipSegment?.id) {
            _state.update { it.copy(skipSegment = active) }
        }
    }

    internal fun onPlaybackEnded() {
        // Played on while the next one was looked up, the last one can end again.
        if (isHandlingEnd || !isOwnMediaLoaded) return
        isHandlingEnd = true
        stopProgressLoop()
        // A credit skip ends the item while the player is still running the
        // credits: hold it under the Up Next screen.
        player.pause()
        if (channelId != null) {
            val ended = tuned ?: return
            _state.update { it.copy(isLoading = true) }
            // On the way to another channel, which only comes back here when nothing else is on.
            if (isChangingChannel) return
            renegotiate { watch(goesOn = true) { tuner.next(ended) } }
            return
        }
        scope.launch {
            val item = currentItem
            // Absolute item runtime: for an offset transcode player.duration is
            // only the REMAINING runtime, which would report a resumed item as
            // having finished far short of its real length.
            val durationTicks = absoluteDurationMs * Ticks.PER_MS
            val local = localKey
            if (local != null && trailerItemId == null) {
                // No ProgressReporter exists for local playback, so markPlayed is
                // unreachable. Stash the full runtime instead: the pending-sync
                // path posts it as the stopped position, which the server scores
                // as watched.
                downloads.savePlaybackPosition(local, durationTicks)
            }
            reports.ended(durationTicks)

            // Looked up whatever the auto-play setting: with it off the Up Next
            // screen still offers the episode, just without a countdown.
            val autoPlay = settings.autoPlayNextEpisode.value
            val next = if (trailerItemId == null && item != null) neighbours.next ?: resolveNextEpisode(item) else null
            when (UpNext.onEnded(hasNext = next != null, autoPlay = autoPlay, inPip = inPip)) {
                EndOfItemAction.EXIT -> _state.update { it.copy(playbackEnded = true) }
                EndOfItemAction.AUTO_ADVANCE ->
                    if (next != null) renegotiate { advanceTo(next) } else _state.update { it.copy(playbackEnded = true) }
                EndOfItemAction.SHOW_UP_NEXT ->
                    if (next != null) showUpNext(next, autoPlay) else _state.update { it.copy(playbackEnded = true) }
            }
        }
    }

    /**
     * Plays [next] in place of the item that just ended, or was left. Always run through
     * [renegotiate]: a bare launch left prepareJob unset, so a quality pick or
     * a stall recovery during the next episode's negotiation started a second
     * prepare() alongside it and orphaned one transcode on the server.
     */
    private suspend fun advanceTo(
        next: BaseItemDto,
        /** Go on from where it was left, as when it is opened from its page. One that follows by itself starts at its start. */
        resumes: Boolean = false,
    ) {
        clearUpNext()
        isOwnMediaLoaded = false
        lastGoodPositionMs = 0
        isHandlingEnd = false
        _state.update { it.copy(isLoading = true) }
        currentItem = next
        startTracks(next)
        recovery.nextItem()
        // Mirror loadInitial: prefer a completed download. Without this,
        // auto-play-next always server-negotiated -- so with a whole
        // season downloaded it could not fire on a plane at all, and
        // online it streamed over cellular an episode already on disk.
        val nextLocal = runCatchingCancellable { localDownload(next.id) }.getOrNull()
        if (nextLocal != null) {
            prepareLocal(nextLocal.first, nextLocal.second)
        } else {
            // Streaming now: positions must stop going to the previous
            // episode's download row.
            localKey = null
            // Asked for rather than taken from the list: it may have been left a moment ago.
            val fresh = if (resumes) runCatchingCancellable { client.getItem(next.id) }.getOrNull() else null
            if (fresh != null) currentItem = fresh
            val item = fresh ?: next
            loadChapters(item)
            // The quality pick carries on to the next episode, as on
            // Apple and Roku: a step down for a weak link still holds.
            val quality = _state.value.selectedQuality
            prepare(item, if (resumes) resumeTicksFor(item, startsOver) else 0, quality, forceTranscode = quality.forcesTranscode)
        }
    }

    // MARK: - Previous and next episode

    /** The next episode. On Up Next that is the one it shows. */
    fun playNextEpisode() {
        if (_state.value.upNext != null) playUpNext() else neighbours.next?.let(::leaveFor)
    }

    fun playPreviousEpisode() {
        neighbours.previous?.let(::leaveFor)
    }

    /** A headset's or remote's key: the episode before, or where there is none the start of what plays. */
    private fun playPreviousOrRestart() {
        if (isChangingEpisode || isHandlingEnd || _state.value.isLoading) return
        if (neighbours.previous != null) playPreviousEpisode() else seekToAbsolute(0)
    }

    /**
     * From one episode to another, before the end: it is stopped, as when the player is closed, and not
     * finished. Where it was left decides whether that counts as watched.
     */
    private fun leaveFor(episode: BaseItemDto) {
        if (isChangingEpisode || isHandlingEnd) return
        isChangingEpisode = true
        stopProgressLoop()
        watchdogJob?.cancel()
        segmentsJob?.cancel()
        segmentTracker = null
        player.pause()
        val posTicks = absolutePositionMs * Ticks.PER_MS
        if (isOwnMediaLoaded) {
            // Told at once either way, when there is somebody to tell.
            localKey?.let {
                if (reports.current ==
                    null
                ) {
                    downloads.savePlaybackPositionAndSync(it, posTicks)
                } else {
                    downloads.savePlaybackPosition(it, posTicks)
                }
            }
        }
        reports.retire(posTicks)
        // Told already. What the player says from here on belongs to neither.
        isOwnMediaLoaded = false
        startsOver = false
        _state.update {
            it.copy(
                isLoading = true,
                error = null,
                errorRetryable = false,
                switchingTo = null,
                skipSegment = null,
                title = titleFor(episode),
                subtitle = subtitleFor(episode),
            )
        }
        val opening = initialLoad
        renegotiate {
            try {
                // It isn't one that the next [renegotiate] ends.
                opening?.cancelAndJoin()
                val prior = currentSource
                currentSource = null
                handoff.retire(prior?.takeIf { it.isTranscoding }?.playSessionId, positionMs = 0)
                // Going back soon after, it is resumed from here: the server has to know first.
                withTimeoutOrNull(SETTLE_MS) { reports.settle() }
                advanceTo(episode, resumes = true)
            } finally {
                isChangingEpisode = false
            }
        }
    }

    /** Beside playback, as the skips are: nothing waits for it. */
    private fun lookUpNeighbours(item: BaseItemDto) {
        neighboursJob?.cancel()
        if (item.type != ItemType.EPISODE || trailerItemId != null || channelId != null) return
        neighboursJob =
            scope.launch {
                if (isLocalPlayback) {
                    // At once, whether or not the server can be reached. It may know of others between them.
                    neighbours =
                        EpisodeNeighbours(downloadedNeighbour(item, EpisodeStep.PREVIOUS), downloadedNeighbour(item, EpisodeStep.NEXT))
                    updateEpisodeButtons()
                }
                val lists = mutableMapOf<String?, List<BaseItemDto>?>()

                suspend fun beside(step: EpisodeStep) =
                    neighbourOf(item, step) { series, season -> lists.getOrPut(season) { episodesOf(series, season) } }
                neighbours = EpisodeNeighbours(beside(EpisodeStep.PREVIOUS), beside(EpisodeStep.NEXT))
                updateEpisodeButtons()
            }
    }

    private fun updateEpisodeButtons() {
        val isEpisode = currentItem?.type == ItemType.EPISODE && trailerItemId == null && channelId == null
        val isPlaying = !isChangingEpisode && !isHandlingEnd
        val buttons =
            EpisodeButtons(
                canPlayPrevious = isPlaying && neighbours.previous != null,
                canPlayNext = _state.value.upNext != null || (isPlaying && neighbours.next != null),
            ).takeIf { isEpisode }
        if (buttons == _episodeButtons.value) return
        _episodeButtons.value = buttons
        episodePlayer?.onButtonsChanged()
    }

    /** A list of episodes comes without their chapters. */
    private fun loadChapters(listed: BaseItemDto) {
        if (listed.chapters != null) return
        scope.launch {
            // Without an answer it plays just the same, with no marks on the bar.
            val item = runCatchingCancellable { client.getItem(listed.id) }.getOrNull() ?: return@launch
            if (currentItem?.id == listed.id) chaptersOf = item
        }
    }

    // MARK: - Up Next

    private suspend fun showUpNext(
        next: BaseItemDto,
        autoPlay: Boolean,
    ) {
        upNextArtwork[next.id] = artworkFor(next)
        _state.update { it.copy(upNext = UpNextUi(UpNext.start(next, autoPlay), upNextArtwork[next.id])) }
        updateEpisodeButtons()
        // The lookup took a moment, and the viewer may have left meanwhile.
        if (isBackgrounded) dispatchUpNext(UpNextEvent.Pause)
        lookUpFollowing(next)
        upNextTicker?.cancel()
        upNextTicker =
            scope.launch {
                var last = android.os.SystemClock.elapsedRealtime()
                while (isActive) {
                    delay(UP_NEXT_TICK_MS)
                    val now = android.os.SystemClock.elapsedRealtime()
                    dispatchUpNext(UpNextEvent.Tick(now - last))
                    last = now
                }
            }
    }

    /** Finds the episode after [shown], for Skip, with its artwork ready. */
    private fun lookUpFollowing(shown: BaseItemDto) {
        followingJob?.cancel()
        followingJob =
            scope.launch {
                val following = resolveNextEpisode(shown)
                if (following != null && following.id !in upNextArtwork) upNextArtwork[following.id] = artworkFor(following)
                dispatchUpNext(UpNextEvent.FollowingResolved(shown.id, following))
            }
    }

    /**
     * The episode's own still: blurred it is the backdrop, crisp it is the card.
     * A downloaded episode uses the image saved with it, so the screen has
     * artwork on a plane; otherwise the server's, as everywhere else.
     */
    private suspend fun artworkFor(episode: BaseItemDto): Any? {
        val key =
            runCatchingCancellable { downloads.playableDownload(episode.id, localKey?.serverId ?: downloadServerId, activeServerId()) }
                .getOrNull()
        key?.let { OfflineImages.localThumbnail(it) }?.let { return it }
        if (isForeignDownload) return null
        return if (episode.imageTags?.containsKey("Primary") != false) {
            images.primary(episode, upNextArtWidth)
        } else {
            ItemImages.seriesBackdrop(episode)?.let { images.url(it, upNextArtWidth) }
        }
    }

    private fun dispatchUpNext(event: UpNextEvent) {
        val current = _state.value.upNext ?: return
        val step = UpNext.reduce(current.state, event)
        if (step.playNow) {
            val episode = step.state.episode
            // Stop ticking now: the advance suspends while it negotiates.
            upNextTicker?.cancel()
            renegotiate { advanceTo(episode) }
            return
        }
        if (step.state == current.state) return
        val moved = step.state.episode.id != current.state.episode.id
        _state.update { it.copy(upNext = UpNextUi(step.state, upNextArtwork[step.state.episode.id])) }
        if (moved) lookUpFollowing(step.state.episode)
    }

    private fun clearUpNext() {
        upNextTicker?.cancel()
        followingJob?.cancel()
        upNextTicker = null
        followingJob = null
        upNextArtwork.clear()
        if (_state.value.upNext != null) _state.update { it.copy(upNext = null) }
        updateEpisodeButtons()
    }

    /** Play: the shown episode now, countdown or not. */
    fun playUpNext() {
        val episode =
            _state.value.upNext
                ?.state
                ?.episode ?: return
        upNextTicker?.cancel()
        renegotiate { advanceTo(episode) }
    }

    /** Skip: show the episode after the shown one. It is not marked watched. */
    fun skipUpNext() = dispatchUpNext(UpNextEvent.Skip)

    /** Cancel (or Back): stop the countdown and offer Replay / Done. */
    fun cancelUpNext() = dispatchUpNext(UpNextEvent.Cancel)

    /** Replay: the episode that just ended, from the start. */
    fun replayEnded() {
        val item = currentItem ?: return
        clearUpNext()
        isOwnMediaLoaded = false
        lastGoodPositionMs = 0
        isHandlingEnd = false
        recovery.reset()
        val local = localKey
        if (local != null) {
            renegotiate {
                _state.update { it.copy(isLoading = true) }
                val file = downloads.localVideoFile(local)
                if (file != null) {
                    prepareLocal(local, file, startTicksOverride = 0)
                } else {
                    _state.update { it.copy(isLoading = false, error = uiText(R.string.player_download_load_failed)) }
                }
            }
            return
        }
        // A fresh negotiation: the old session was reported stopped at the end.
        renegotiate { prepare(item, startTicks = 0, _state.value.selectedQuality, forceTranscode = forceTranscodeActive) }
    }

    /** The app left the foreground (not for PiP): nothing plays or counts down until it is back. */
    fun onBackgrounded() {
        // A TV that is still being connected plays on, though this has to stop.
        if (!isBackgrounded) playedWhenLeft = isMeantToPlay()
        isBackgrounded = true
        player.pause()
        dispatchUpNext(UpNextEvent.Pause)
    }

    /**
     * The activity is being built again, for dark mode, a font size or a language,
     * and playback carries on. But the new one never starts when that happens with
     * the screen off or behind another app, and then nothing else would stop it.
     */
    fun onRebuilding() {
        if (isBackgrounded) return
        rebuild?.cancel()
        rebuild =
            scope.launch {
                delay(REBUILD_GRACE_MS)
                onBackgrounded()
            }
    }

    fun onForegrounded() {
        rebuild?.cancel()
        isBackgrounded = false
        dispatchUpNext(UpNextEvent.Resume)
    }

    fun setInPip(value: Boolean) {
        inPip = value
        // The screen is never shown in PiP; a running countdown advances at once.
        if (value) dispatchUpNext(UpNextEvent.EnteredPip)
    }

    private suspend fun <T> askServer(question: suspend () -> T): T? =
        if (isForeignDownload) null else runCatchingCancellable { question() }.getOrNull()

    private suspend fun resolveNextEpisode(current: BaseItemDto): BaseItemDto? = neighbourOf(current, EpisodeStep.NEXT, ::episodesOf)

    // Null on failure, not empty: an empty list reads as "last episode
    // of the season" and rolled over to the next season's first.
    private suspend fun episodesOf(
        seriesId: String,
        seasonId: String?,
    ) = askServer { client.getEpisodes(seriesId, seasonId) }

    private suspend fun neighbourOf(
        current: BaseItemDto,
        step: EpisodeStep,
        episodesOf: suspend (seriesId: String, seasonId: String?) -> List<BaseItemDto>?,
    ): BaseItemDto? =
        AutoPlayNextResolver.resolve(
            current,
            step,
            episodesOf = episodesOf,
            seasonsOf = { series -> askServer { client.getSeasons(series) } },
            fallback = { downloadedNeighbour(current, step) },
        )

    /**
     * The episode beside [current] in the downloads database rather than on the server.
     *
     * Everything above needs getEpisodes/getSeasons, so offline they all
     * return nothing and auto-play-next simply never fired -- with a whole season
     * downloaded, on the one occasion the feature matters most.
     */
    private suspend fun downloadedNeighbour(
        current: BaseItemDto,
        step: EpisodeStep,
    ): BaseItemDto? {
        val all = runCatchingCancellable { downloads.allDownloads() }.getOrNull() ?: return null
        // Stay on the server whose download is playing.
        val rows = localKey?.let { key -> all.filter { it.serverId == key.serverId } } ?: all
        return OfflineReconstruction.neighbour(rows, current, step)
    }

    // MARK: - Channels

    /** How far the broadcast has gone on without a viewer who paused. */
    val behindLiveMs: Long
        get() {
            val live = tuned?.takeIf { currentSource != null }?.livePositionMs(android.os.SystemClock.elapsedRealtime()) ?: return 0
            return (live - absolutePositionMs).coerceAtLeast(0)
        }

    /** Whether a pick has to wait: the programme has ended and the next isn't there yet, or the viewer is leaving this channel or episode. */
    private fun waitsForNextStream(): Boolean {
        if (isChangingChannel) hasPickWaiting = true
        return isChangingChannel || isChangingEpisode || (channelId != null && (isHandlingEnd || tuned?.now?.isBreak == true))
    }

    /**
     * Watches what [find] comes up with, after the break if one is on. Run through [renegotiate],
     * so that going to another channel puts an end to it.
     */
    private suspend fun watch(
        /** What was on has just ended by itself: one lost answer doesn't end an evening of it. */
        goesOn: Boolean = false,
        find: suspend () -> TunedChannel?,
    ) {
        var search = find
        var triesLeft = if (goesOn) NEXT_PROGRAMME_TRIES else 0
        while (true) {
            val answer = runCatchingCancellable { search() }
            if (answer.isFailure && triesLeft-- > 0) {
                delay(NEXT_PROGRAMME_RETRY_MS)
                continue
            }
            watchdogJob?.cancel()
            isChangingChannel = false
            hasPickWaiting = false
            val found = answer.getOrNull()
            if (found == null) {
                val error =
                    answer.exceptionOrNull()?.let { failed(ServerFailure.of(it), R.string.player_channel_tune_failed) }
                        ?: OFF_AIR_MESSAGE
                _channel.update { it?.copy(showsBar = false) }
                _state.update { it.copy(isLoading = false, switchingTo = null, error = error, errorRetryable = true) }
                return
            }
            tuned = found
            aimedAt = null
            isHandlingEnd = false
            if (!found.now.isBreak) {
                join(found)
                return
            }
            showBreak(found)
            triesLeft = NEXT_PROGRAMME_TRIES
            search = {
                // Nobody there to start the next programme for.
                outOfSight.first { !it }
                tuner.next(found)
            }
        }
    }

    /** Where the broadcast is, like everyone else who watches it. */
    private suspend fun join(found: TunedChannel) {
        currentItem = found.item
        startTracks(found.item)
        recovery.nextItem()
        _channel.value = ChannelUi(found.channel, showsBar = true)
        showChannelBar()
        val quality = _state.value.selectedQuality
        val live = found.livePositionMs(android.os.SystemClock.elapsedRealtime())
        prepare(found.item, live * Ticks.PER_MS, quality, forceTranscode = quality.forcesTranscode)
    }

    private suspend fun showBreak(found: TunedChannel) {
        channelBar?.cancel()
        stopProgressLoop()
        val prior = currentSource
        currentSource = null
        handoff.retire(prior?.takeIf { it.isTranscoding }?.playSessionId, positionMs = 0)
        currentItem = found.item
        _channel.value = ChannelUi(found.channel, upNext = found)
        _state.update {
            it.copy(
                isLoading = false,
                error = null,
                errorRetryable = false,
                switchingTo = null,
                title = titleFor(found.item),
                subtitle = subtitleFor(found.item),
            )
        }
    }

    /** To the next channel up or down the guide that has something on. The one that plays goes on until it is found. */
    fun changeChannel(up: Boolean) {
        val from = channelId ?: return
        stepsToGo += if (up) 1 else -1
        isChangingChannel = true
        initialLoad?.cancel()
        val hadError = _state.value.error != null
        if (hadError) _state.update { it.copy(isLoading = true, error = null, errorRetryable = false) }
        renegotiate {
            val base = aimedAt ?: tuned?.channel?.id ?: from
            val answer = runCatchingCancellable { tuner.channelsFrom(base, stepsToGo) }
            stepsToGo = 0
            goTo(answer.getOrDefault(emptyList()), answer.isFailure, hadError, uiText(R.string.player_notice_no_other_channel))
        }
    }

    /** To a channel picked in the guide. The one that plays goes on until it is found. */
    fun tuneTo(channel: VirtualChannel) {
        if (channelId == null) return
        val hadError = _state.value.error != null
        if (!isChangingChannel && !hadError && tuned?.channel?.isSameAs(channel.id) == true) {
            showChannelBar()
            return
        }
        stepsToGo = 0
        isChangingChannel = true
        initialLoad?.cancel()
        if (hadError) _state.update { it.copy(isLoading = true, error = null, errorRetryable = false) }
        renegotiate { goTo(listOf(channel), hasFailed = false, hadError, uiText(R.string.player_notice_channel_off_air, channel.name)) }
    }

    /** To the first of [channels] that has something on. With none, back to what was on, and [nothingOn] says why. */
    private suspend fun goTo(
        channels: List<VirtualChannel>,
        hasFailed: Boolean,
        hadError: Boolean,
        nothingOn: UiText,
    ) {
        var failed = hasFailed
        for (channel in channels) {
            aimedAt = channel.id
            channelBar?.cancel()
            // Answers the press at once; the picture takes a moment.
            _channel.value = ChannelUi(channel, showsBar = true)
            val tune = runCatchingCancellable { tuner.tune(channel.id) }
            val found = tune.getOrNull()
            if (found != null) {
                watch { found }
                return
            }
            failed = failed || tune.isFailure
            // The others would take as long to say nothing. A server that answers can have one bad channel.
            if (tune.isFailure && ServerFailure.of(tune.exceptionOrNull()) == ServerFailure.UNREACHABLE) break
        }
        aimedAt = null
        showNotice(if (failed) uiText(R.string.player_notice_channel_change_failed) else nothingOn)
        // An earlier press may already have taken the picture away.
        val before = tuned
        if (before != null && isHandlingEnd) {
            watch(goesOn = true) { tuner.next(before) }
        } else if (before == null || currentSource == null || hadError || player.playerError != null || hasPickWaiting) {
            watch { tuner.tune(before?.channel?.id ?: requireNotNull(channelId)) }
        } else {
            isChangingChannel = false
            _channel.value = ChannelUi(before.channel)
        }
    }

    /** Shows the bar for a while, or for as long as the picture stands still. */
    fun showChannelBar() {
        val shown = tuned?.takeUnless { it.now.isBreak } ?: return
        _channel.update { it?.copy(showsBar = true) }
        channelBar?.cancel()
        channelBar =
            scope.launch {
                val known = _channel.value?.onAir?.takeIf { Instant.now() < it.end }
                val onAir = known ?: tuner.onAir(shown)
                _channel.update { it?.copy(onAir = onAir) }
                _state.first { !it.isLoading && !it.showPlayButton }
                delay(readingTime(CHANNEL_BAR_MS))
                _channel.update { it?.copy(showsBar = false) }
            }
    }

    fun hideChannelBar() {
        channelBar?.cancel()
        _channel.update { it?.copy(showsBar = false) }
    }

    /** Longer for who has asked Android for more time. */
    private fun readingTime(ms: Long): Long {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q) return ms
        val accessibility = getApplication<Application>().getSystemService(AccessibilityManager::class.java) ?: return ms
        return accessibility.getRecommendedTimeoutMillis(ms.toInt(), AccessibilityManager.FLAG_CONTENT_TEXT).toLong()
    }

    // MARK: - Titles

    private fun titleFor(item: BaseItemDto): String =
        when {
            channelId != null -> item.programmeTitle
            item.type == ItemType.EPISODE -> item.seriesName ?: item.name
            else -> item.name
        }

    private fun subtitleFor(item: BaseItemDto): UiText? =
        if (channelId != null) {
            item.programmeDetail?.uiText()
        } else {
            subtitleOf(item)
        }

    private fun subtitleOf(item: BaseItemDto): UiText? =
        when (item.type) {
            ItemType.EPISODE -> {
                val s = item.parentIndexNumber
                val e = item.indexNumber
                val code = if (s != null && e != null) UiText.Episode(s, e, ":") else null
                uiFacts(code, item.name.takeIf { it.isNotEmpty() }?.let(UiText::Raw))
            }
            else -> item.productionYear?.let { UiText.Raw(it.toString()) }
        }

    override fun onCleared() {
        super.onCleared()
        cast?.forget(this)
        remotePresence.setPlaying(this, false)
        // A closed player may have finished an episode a kept show can now drop.
        keepNextSync.playerClosed(this)
        watchdogJob?.cancel()
        // After the end (the Up Next screen, or a credit skip that ended the
        // item early) the item is finished. Reporting the credits position here
        // instead could un-mark it on the server, when that position fell below
        // the server's played threshold, and overwrote a download's saved full
        // runtime.
        val posTicks = if (isHandlingEnd) absoluteDurationMs * Ticks.PER_MS else absolutePositionMs * Ticks.PER_MS
        // Local playback: stash the position for later server sync (Swift
        // savePlaybackPosition → syncPendingProgress). Trailers are never saved.
        //
        // Keyed on localKey, which follows currentItem, NOT the constructor's itemId: auto-play-next
        // advances currentItem while itemId stays pinned to the episode the user
        // originally opened. Saving against itemId wrote the NEXT episode's
        // position onto the PREVIOUS episode's row, and since savePlaybackPosition
        // also sets pendingProgressSync, that wrong position was then POSTed to
        // the server as the previous episode's stopped position, clobbering its
        // correct finished state.
        val local = localKey
        if (!isOwnMediaLoaded) {
            // The one before has saved its end already: only that is still to be told.
            downloads.syncNow()
        } else if (local != null && trailerItemId == null) {
            // Saved, then posted to the server right away when online: the
            // stopped report for a download goes through the pending-sync path
            // (one report, not two), and no longer waits for the next foreground.
            downloads.savePlaybackPositionAndSync(local, posTicks)
        }
        // After its position: one that was watched may be deleted from now on.
        downloads.nowPlaying(this, null)
        // The stopped report + transcode teardown go through the report queue,
        // which runs on a detached scope so it survives the ViewModel being
        // cleared, after any report still queued; then release the player.
        // A download's stop goes through the pending-sync path above instead.
        // After the end there is nothing current: the end report was the stop.
        val source = currentSource
        if (local == null) reports.retire(posTicks) else reports.drop()
        if (local == null && source?.isTranscoding == true) {
            source.playSessionId?.let { session -> reports.send { engine.stopTranscode(session) } }
        }
        reports.close()
        player.removeListener(playerListener)
        mediaSession.release()
        player.release()
    }

    class Factory(
        private val app: Application,
        private val client: MediaServerClient,
        private val itemId: String,
        private val startFromBeginning: Boolean,
        private val trailerItemId: String?,
        private val downloadServerId: String?,
        private val offersDownloads: Boolean = true,
        private val channelId: String? = null,
        private val serverId: String? = null,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T =
            PlayerViewModel(
                app = app,
                openedOn = client,
                sharedEngine = ServiceLocator.playbackEngine,
                settings = ServiceLocator.appSettings,
                downloads = ServiceLocator.downloadManager,
                itemId = itemId,
                startFromBeginning = startFromBeginning,
                trailerItemId = trailerItemId,
                downloadServerId = downloadServerId,
                activeServerId = { ServiceLocator.session.activeServerId.value },
                isFor = ServiceLocator.serverClients::isFor,
                remotePresence = ServiceLocator.remotePresence,
                keepNextSync = ServiceLocator.keepNextSync,
                continueWatchingHides = ServiceLocator.continueWatchingHides,
                trackMemory = ServiceLocator.trackMemory,
                offersDownloads = offersDownloads,
                channelId = channelId,
                serverId = serverId,
                cast = ServiceLocator.casting?.playback,
            ) as T
    }

    companion object {
        private const val SEGMENT_POLL_MS = 500L
        private const val CONNECT_WATCHDOG_MS = 5_000L
        private const val SETTLE_MS = 3_000L
        private const val REBUILD_GRACE_MS = 3_000L
        const val SEEK_INCREMENT_MS = 10_000L
        private const val END_SLACK_MS = 2_000L

        val OFF_AIR_MESSAGE = uiText(R.string.player_off_air)
        private const val CHANNEL_BAR_MS = 6_000L
        private const val NEXT_PROGRAMME_TRIES = 5
        private const val NEXT_PROGRAMME_RETRY_MS = 5_000L
        private val CONNECT_FAILED_OFFER_MESSAGE = uiText(R.string.player_connect_failed_offer_download)
        internal val OTHER_SERVER_MESSAGE = uiText(R.string.player_notice_other_server)

        /** The server is no longer saved, or signed out. */
        internal val NO_SERVER_MESSAGE = uiText(R.string.player_notice_no_server)
        val CONNECT_FAILED_MESSAGE = uiText(R.string.player_connect_failed)
        val NEGOTIATION_FAILED_MESSAGE = uiText(R.string.player_negotiation_failed)

        // Media-session artwork (notification / lock screen); the system scales it.
        private const val MEDIA_SESSION_ARTWORK_WIDTH = 600
        private const val NOTICE_MS = 4_000L
        private const val UP_NEXT_TICK_MS = 100L

        /**
         * The Up Next card is at most 560dp wide (stacked) and narrower side by
         * side, and about the screen's short side at most on a phone.
         */
        private val upNextArtWidth: Int by lazy {
            val metrics =
                android.content.res.Resources
                    .getSystem()
                    .displayMetrics
            val screenDp = minOf(metrics.widthPixels, metrics.heightPixels).coerceAtLeast(1) / metrics.density
            ImageSizing.requestWidth(minOf(screenDp, UP_NEXT_CARD_MAX_DP), metrics.density)
        }
        private const val UP_NEXT_CARD_MAX_DP = 560f
        private val sessionCounter = AtomicLong()
        private val teardownScope = CoroutineScope(SupervisorJob() + KeepsTrying + Dispatchers.IO)
    }
}
