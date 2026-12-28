package dev.bitstorm.sashimi.core.cast

import dev.bitstorm.sashimi.core.downloads.KeepNextEpisodesSync
import dev.bitstorm.sashimi.core.home.ContinueWatchingHides
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.EpisodeLetters
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.model.MediaSegmentDto
import dev.bitstorm.sashimi.core.playback.AudioPick
import dev.bitstorm.sashimi.core.playback.AudioTrack
import dev.bitstorm.sashimi.core.playback.AutoBitrate
import dev.bitstorm.sashimi.core.playback.AutoPlayNextResolver
import dev.bitstorm.sashimi.core.playback.BitrateResolver
import dev.bitstorm.sashimi.core.playback.EndOfItemAction
import dev.bitstorm.sashimi.core.playback.EpisodeNeighbours
import dev.bitstorm.sashimi.core.playback.EpisodeStep
import dev.bitstorm.sashimi.core.playback.LanguageMatcher
import dev.bitstorm.sashimi.core.playback.PlaybackEngine
import dev.bitstorm.sashimi.core.playback.PlaybackError
import dev.bitstorm.sashimi.core.playback.PlaybackReports
import dev.bitstorm.sashimi.core.playback.PlaybackSource
import dev.bitstorm.sashimi.core.playback.PlayerChapter
import dev.bitstorm.sashimi.core.playback.ProgressReporter
import dev.bitstorm.sashimi.core.playback.QualityOption
import dev.bitstorm.sashimi.core.playback.ReceiverStream
import dev.bitstorm.sashimi.core.playback.ResumeTimeline
import dev.bitstorm.sashimi.core.playback.SegmentSkipTracker
import dev.bitstorm.sashimi.core.playback.SubtitleDecisions
import dev.bitstorm.sashimi.core.playback.SubtitlePick
import dev.bitstorm.sashimi.core.playback.SubtitleTrack
import dev.bitstorm.sashimi.core.playback.TrackMemory
import dev.bitstorm.sashimi.core.playback.TrackPicks
import dev.bitstorm.sashimi.core.playback.UpNext
import dev.bitstorm.sashimi.core.playback.UpNextEvent
import dev.bitstorm.sashimi.core.playback.UpNextState
import dev.bitstorm.sashimi.core.playback.playerChapters
import dev.bitstorm.sashimi.core.plex.PlexError
import dev.bitstorm.sashimi.core.remote.RemoteControlPresence
import dev.bitstorm.sashimi.core.server.MediaServerClient
import dev.bitstorm.sashimi.core.server.ServerKind
import dev.bitstorm.sashimi.core.settings.AppSettings
import dev.bitstorm.sashimi.core.time.Ticks
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.net.InetAddress

/** What to play on the TV. */
data class CastRequest(
    /** Of the item's server, and staying with it. */
    val client: MediaServerClient,
    val serverId: String,
    val itemId: String,
    /** Null for where the server has it. */
    val startMs: Long? = null,
    val quality: QualityOption = QualityOption.AUTO,
    val plays: Boolean = true,
)

/** What is on the TV, for whoever shows it. */
data class CastState(
    val tvName: String,
    val serverId: String,
    val itemId: String,
    /** Null until the server has said what it is. */
    val item: BaseItemDto? = null,
    /** On its way to the TV, or the TV waits for more. */
    val isLoading: Boolean = true,
    val isPlaying: Boolean = false,
    /** The TV is out of reach for now. */
    val isLost: Boolean = false,
    val durationMs: Long = 0,
    val chapters: List<PlayerChapter> = emptyList(),
    val audioTracks: List<AudioTrack> = emptyList(),
    val subtitleTracks: List<SubtitleTrack> = emptyList(),
    val selectedAudioIndex: Int? = null,
    val selectedSubtitleIndex: Int = SubtitleTrack.OFF.index,
    val quality: QualityOption = QualityOption.AUTO,
    val skipSegment: MediaSegmentDto? = null,
    val neighbours: EpisodeNeighbours = EpisodeNeighbours(),
    val upNext: UpNextState? = null,
    /** The subtitle asked for isn't in the picture. */
    val lacksSubtitle: Boolean = false,
    /** Counts the jumps, for whoever reckons the position on from the last one. */
    val jumps: Int = 0,
)

/** Why the TV doesn't play it, or no longer. */
enum class CastTrouble {
    CONNECTION,

    /** The TV is on none of this device's networks, so it couldn't get anything from here. */
    OTHER_NETWORK,
    SERVER,
    NOT_CONVERTED,

    /** The VPN runs over mobile data, which the viewer hasn't allowed. */
    MOBILE_DATA,
    TV,

    /** Nobody's fault: the TV's remote, somebody else's phone, or the TV is gone. */
    STOPPED,
}

/** Casting is over. */
data class CastEnd(
    val tvName: String,
    val trouble: CastTrouble?,
)

/** For a player on this device to go on from. */
data class CastHandBack(
    val serverId: String,
    val itemId: String,
    val positionMs: Long,
    val quality: QualityOption,
    val plays: Boolean,
    val tvName: String,
    val trouble: CastTrouble?,
    /** It played to the end, and there was nothing after it. */
    val hasEnded: Boolean = false,
)

/**
 * What plays on a TV: asks the server for a stream, hands it on through a [CastRelay] and follows the TV. It belongs to
 * the app and not to a screen, since the TV goes on without one.
 *
 * The rules are the player's: progress and the watched mark, what plays next, the tracks picked. The TV is only connected
 * while something is cast: whatever ends that, [finish] is the one way out, and closes the relay.
 *
 * For the main thread.
 */
class CastPlayback(
    private val devices: CastDevices,
    /** Null when the TV is on none of this device's networks. Throws an [IOException] when there is no port. */
    private val startRelay: (tv: InetAddress) -> CastRelay?,
    /** Whether a relay started for this TV would be at the same address as one there is. */
    private val isStillAt: (tv: InetAddress, relayUrl: String) -> Boolean,
    private val engineFor: (MediaServerClient) -> PlaybackEngine,
    private val settings: AppSettings,
    private val trackMemory: TrackMemory,
    private val ledger: CastLedger,
    private val presence: RemoteControlPresence,
    private val keepNext: KeepNextEpisodesSync?,
    private val hides: ContinueWatchingHides?,
    private val scope: CoroutineScope,
    private val now: () -> Long,
    /** The relay didn't ask the server, as that would have taken mobile data: see [RelayRoute.refusals]. */
    refusals: Flow<Unit> = emptyFlow(),
) {
    private val _state = MutableStateFlow<CastState?>(null)

    /** Null while nothing is cast. */
    val state: StateFlow<CastState?> = _state.asStateFlow()

    private val _isInUse = MutableStateFlow(false)

    /** From the moment a TV is picked, before it is connected, until nothing is cast. The app has to live that long. */
    val isInUse: StateFlow<Boolean> = _isInUse.asStateFlow()

    private val _connectingTo = MutableStateFlow<String?>(null)

    /** The name of the TV that was picked and isn't connected yet. */
    val connectingTo: StateFlow<String?> = _connectingTo.asStateFlow()

    private val _ends = MutableSharedFlow<CastEnd>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val ends: SharedFlow<CastEnd> = _ends.asSharedFlow()

    private val reports = PlaybackReports(scope)

    /** Who asked to be on the TV once it is connected, and what they play by then. */
    private var waiting: Waiting? = null
        set(value) {
            field = value
            tellUse()
        }

    /** The player the title came from, while it is there, and what it is to go on from. */
    private var giver: Any? = null
    private var left: Pair<Long, CastHandBack>? = null
    private var tv: CastTv? = null
    private var request: CastRequest? = null
    private var engine: PlaybackEngine? = null
    private var relay: CastRelay? = null

    /** The one the relay answers. */
    private var relayTv: InetAddress? = null
    private var source: PlaybackSource? = null

    /** Ends [source] on its server, which can be another than the next title's. */
    private var endSource: (suspend () -> Unit)? = null

    /** The address the TV was given. What it says about any other is not about this title. */
    private var url: String? = null

    /** All it was given. A TV can say something of the last one when it has the next already. */
    private val ownUrls = mutableSetOf<String>()

    /** From the moment another stream is wanted until the TV has it: what the TV says is about the one before. */
    private var isPreparing = false
    private var isHandlingEnd = false

    /** Where the viewer is while the TV can't say: before it plays, and when it is out of reach. */
    private var heldMs: Long? = 0
    private var lastMs = 0L

    /** A seek the TV hasn't followed yet, and until when it is believed. */
    private var seek: Pair<Long, Long>? = null
    private var playedMs = 0L

    private var prepareJob: Job? = null
    private var statusJob: Job? = null
    private var tickJob: Job? = null
    private var progressJob: Job? = null
    private var besideJob: Job? = null
    private var segmentsJob: Job? = null
    private var upNextJob: Job? = null
    private var followingJob: Job? = null

    private var tracker: SegmentSkipTracker? = null
    private var picks = TrackPicks()
    private var hasChosenTracks = false
    private var audioIndex: Int? = null
    private var subtitleIndex = SubtitleDecisions.NO_SERVER_SUBTITLE

    /** Somebody looks at the controls. */
    private var isShown = false
    private var handBack: Pair<Long, CastHandBack>? = null

    init {
        scope.launch { devices.connection.collect(::onConnection) }
        scope.launch { refusals.collect { finish(CastTrouble.MOBILE_DATA) } }
    }

    /** Where the title is, by its own clock. */
    val positionMs: Long
        get() {
            heldMs?.let { return it }
            val said = tv?.positionMs ?: return lastMs
            val (target, until) = seek ?: return said
            if (now() < until && kotlin.math.abs(said - target) > SEEK_SLACK_MS) return target
            seek = null
            return said
        }

    /** Of the TV, from 0 to 1. */
    var volume: Float
        get() = tv?.volume ?: 0f
        set(value) {
            tv?.volume = value.coerceIn(0f, 1f)
        }

    // MARK: - Beginning

    /** Connects to the device [id] and then plays what [request] says. [owner] can still [forget] it until then. */
    fun castTo(
        id: String,
        owner: Any,
        request: () -> CastRequest?,
    ) {
        val name =
            devices.devices.value
                .firstOrNull { it.id == id }
                ?.name
                .orEmpty()
        val asked = Waiting(owner, name, request)
        waiting = asked
        scope.launch {
            // The library gives up by itself. Should it say nothing, the app isn't kept awake for it.
            delay(CONNECT_MS)
            if (waiting === asked) {
                waiting = null
                devices.disconnect(stopsTv = true)
                _ends.tryEmit(CastEnd(name, CastTrouble.CONNECTION))
            }
        }
        devices.connect(id)
    }

    private class Waiting(
        val owner: Any,
        val tvName: String,
        val request: () -> CastRequest?,
    )

    private fun tellUse() {
        _connectingTo.value = waiting?.tvName
        _isInUse.value = waiting != null || _state.value != null
    }

    /** The one who wanted to be on the TV is gone. */
    fun forget(owner: Any) {
        if (giver === owner) {
            giver = null
            left = null
        }
        if (waiting?.owner === owner) stopWaiting()
    }

    private fun stopWaiting() {
        waiting = null
        devices.disconnect(stopsTv = true)
    }

    /** Another title, on the TV that is connected. The one that plays already just goes on. */
    fun play(next: CastRequest) {
        val current = request
        if (tv == null) return
        if (current != null && next.startMs == null && next.itemId == current.itemId && next.serverId == current.serverId) return
        leave()
        begin(next)
    }

    private fun onConnection(connection: CastConnection) {
        when (connection) {
            is CastConnection.Connected -> if (connection.tv === tv) onBackInReach() else onConnected(connection.tv)
            is CastConnection.Lost -> if (connection.tv === tv) onLost()
            is CastConnection.Failed -> {
                waiting = null
                _ends.tryEmit(CastEnd(connection.name, CastTrouble.CONNECTION))
            }
            CastConnection.None -> {
                waiting = null
                if (tv != null) finish(CastTrouble.STOPPED, stopsTv = false, plays = false)
            }
            is CastConnection.Connecting -> Unit
        }
    }

    private fun onConnected(connected: CastTv) {
        val asked = waiting
        val wanted = asked?.request?.invoke()
        if (wanted == null) {
            waiting = null
            devices.disconnect(stopsTv = false)
            return
        }
        tv = connected
        giver = asked.owner
        left = null
        keepNext?.playerOpened(this)
        statusJob = scope.launch { connected.status.collect(::onStatus) }
        tickJob =
            scope.launch {
                while (isActive) {
                    delay(TICK_MS)
                    onTick()
                }
            }
        begin(wanted)
        // Only now, or it would look for a moment as if nobody wanted the TV.
        waiting = null
    }

    private fun begin(next: CastRequest) {
        val name = tv?.name ?: return
        clearUpNext()
        request = next
        engine = engineFor(next.client)
        picks = TrackPicks()
        isHandlingEnd = false
        isPreparing = true
        heldMs = next.startMs ?: 0
        _state.value = CastState(name, next.serverId, next.itemId, quality = next.quality)
        renegotiate {
            val item = runCatchingCancellable { next.client.getItem(next.itemId) }.getOrNull()
            if (item == null) finish(CastTrouble.SERVER) else open(item, next.startMs ?: resumeMs(item), next.plays)
        }
    }

    private fun resumeMs(item: BaseItemDto): Long {
        val savedMs = (item.userData?.playbackPositionTicks ?: 0) / Ticks.PER_MS
        return if (savedMs > settings.resumeThresholdSeconds.value * 1_000L) savedMs else 0
    }

    /** A title nothing is known of yet. */
    private suspend fun open(
        item: BaseItemDto,
        startMs: Long,
        plays: Boolean,
    ) {
        val client = request?.client ?: return
        picks = trackMemory.recall(owner(client), item).takeUnless { it.isEmpty } ?: picks
        trackMemory.remember(owner(client), item, picks)
        hasChosenTracks = false
        audioIndex = null
        subtitleIndex = SubtitleDecisions.NO_SERVER_SUBTITLE
        _state.update {
            it?.copy(
                itemId = item.id,
                item = item,
                durationMs = (item.runTimeTicks ?: 0) / Ticks.PER_MS,
                chapters = item.playerChapters(),
                audioTracks = emptyList(),
                subtitleTracks = emptyList(),
                neighbours = EpisodeNeighbours(),
            )
        }
        lookBeside(item)
        prepare(startMs, plays)
        scope.launch { runCatchingCancellable { hides?.onPlaybackStarted(client, item) } }
    }

    private fun owner(client: MediaServerClient) = if (client.kind == ServerKind.JELLYFIN) client.currentUserId else client.storageKey

    // MARK: - A stream for the TV

    /** As the only one: see the player's own. */
    private fun renegotiate(work: suspend () -> Unit) {
        val before = prepareJob
        prepareJob =
            scope.launch {
                before?.cancelAndJoin()
                work()
            }
    }

    /** The same title from [startMs], with the tracks and the quality in force. */
    private suspend fun prepare(
        startMs: Long,
        plays: Boolean,
    ) {
        val item = _state.value?.item ?: return
        val tv = tv ?: return
        val client = request?.client ?: return
        val engine = engine ?: return
        isPreparing = true
        heldMs = startMs
        lastMs = startMs
        seek = null
        playedMs = 0
        _state.update { it?.copy(isLoading = true, lacksSubtitle = false) }
        // Before the relay stops, or it is an error to the TV and not a pause.
        tv.pause()
        letGo(startMs)

        val stream =
            try {
                negotiate(engine, item, startMs, ReceiverStream.of(tv.model))
            } catch (e: PlaybackError.NotConverted) {
                return finish(CastTrouble.NOT_CONVERTED)
            } catch (e: PlexError.PlaybackRefused) {
                return finish(CastTrouble.NOT_CONVERTED)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                return finish(CastTrouble.SERVER)
            }
        source = stream
        endSource = { stream.playSessionId?.let { engine.stopTranscode(it) } }
        ledger.save(CastRecord(request?.serverId.orEmpty(), item.id, stream.playSessionId, startMs))
        choseTracks(stream)

        val address = addressFor(tv, stream, client) ?: return finish(CastTrouble.OTHER_NETWORK)
        url = address
        ownUrls += address
        reports.start(
            ProgressReporter(client, item.id, stream.playSessionId, stream.playMethod.reportedPlayMethod, startMs * Ticks.PER_MS, now),
            startMs * Ticks.PER_MS,
        )
        // What the TV is sent is not in this phone's language.
        val (title, subtitle) = titlesOf(item, EpisodeLetters.ENGLISH)
        val video = TvVideo(address, title, subtitle, stream.playerStartPositionMs, _state.value?.durationMs ?: 0, plays)
        val isPlaying = withTimeoutOrNull(LOAD_MS) { tv.load(video) } == true
        if (!isPlaying) return finish(CastTrouble.TV)
        isPreparing = false
        heldMs = null
        // It counts from the title's own start, and may take a moment to say so.
        seek = startMs to now() + SEEK_MS
        loadSegments(client, item)
        startReporting()
        onStatus(tv.status.value)
    }

    private suspend fun negotiate(
        engine: PlaybackEngine,
        item: BaseItemDto,
        startMs: Long,
        receiver: ReceiverStream,
    ): PlaybackSource {
        val quality = _state.value?.quality ?: QualityOption.AUTO
        val cap = BitrateResolver.effectiveMaxBitrate(quality.maxBitrate, settings.maxBitrate.value)
        return engine.negotiate(
            itemId = item.id,
            resumeTicks = startMs * Ticks.PER_MS,
            maxBitrate = cap,
            maxWidth = quality.maxWidth ?: cap?.takeIf { it != BitrateResolver.NO_CAP }?.let { AutoBitrate.maxWidth(it) },
            audioStreamIndex = audioIndex,
            subtitleStreamIndex = subtitleIndex,
            preferredAudioLanguage = settings.preferredAudioLanguage.value.ifEmpty { null },
            picks = if (hasChosenTracks) TrackPicks() else picks,
            defaultSubtitle = { tracks, _ -> if (hasChosenTracks) null else fromSettings(tracks) },
            receiver = receiver,
        )
    }

    private fun fromSettings(tracks: List<SubtitleTrack>): SubtitleTrack? =
        SubtitleDecisions.initialSelection(
            tracks,
            settings.subtitlesEnabled.value,
            settings.preferredSubtitleLanguage.value,
            LanguageMatcher::matches,
        )

    private fun choseTracks(stream: PlaybackSource) {
        val wanted =
            if (hasChosenTracks) {
                subtitleIndex
            } else {
                (picks.subtitle?.findIn(stream.subtitleTracks) ?: fromSettings(stream.subtitleTracks))?.index
                    ?: SubtitleDecisions.NO_SERVER_SUBTITLE
            }
        if (!hasChosenTracks) audioIndex = picks.audio?.findIn(stream.audioTracks)?.index
        hasChosenTracks = true
        subtitleIndex = stream.appliedSubtitleIndex ?: wanted
        val language = settings.preferredAudioLanguage.value
        val audio =
            audioIndex
                ?: stream.audioTracks.firstOrNull { language.isNotEmpty() && LanguageMatcher.matches(it.languageCode, language) }?.index
                ?: stream.defaultAudioIndex
        _state.update {
            it?.copy(
                audioTracks = stream.audioTracks,
                subtitleTracks = stream.subtitleTracks,
                selectedAudioIndex = audio,
                selectedSubtitleIndex = subtitleIndex,
                lacksSubtitle = wanted != subtitleIndex,
            )
        }
    }

    /** Null when nothing here can be reached from the TV. */
    private suspend fun addressFor(
        tv: CastTv,
        stream: PlaybackSource,
        client: MediaServerClient,
    ): String? {
        val address = tv.address ?: return null
        val served = CastSource(stream.streamUrl, client::awaitAddress)
        // One from before the TV or this device got another address reaches nobody.
        val before = relay?.takeIf { relayTv == address }?.serve(served)
        if (before != null && isStillAt(address, before)) return before
        closeRelay()
        // Kept or closed before this can be cancelled: one that was started and forgotten would go on listening.
        return withContext(NonCancellable) {
            val open =
                withContext(Dispatchers.IO) {
                    try {
                        startRelay(address)
                    } catch (_: IOException) {
                        null
                    }
                }
            if (open != null && (this@CastPlayback.tv !== tv || relay != null)) {
                // It ended meanwhile.
                withContext(Dispatchers.IO) { open.close() }
                return@withContext null
            }
            relay = open
            relayTv = address
            open?.serve(served)
        }
    }

    /** What the TV has is over, for the server and for the relay. */
    private suspend fun letGo(atMs: Long) {
        progressJob?.cancel()
        url = null
        relay?.stopServing()
        reports.retire(atMs * Ticks.PER_MS)
        endOnServer()
        // First what was seen of it, then its end, and only then the next one is asked for.
        withTimeoutOrNull(SETTLE_MS) { reports.settle() }
    }

    /** After the reports there are, and whatever becomes of the job that asked for it. */
    private fun endOnServer() {
        val stream = source ?: return
        val end = endSource
        source = null
        endSource = null
        reports.send {
            end?.invoke()
            if (ledger.load()?.playSessionId == stream.playSessionId) ledger.save(null)
        }
    }

    // MARK: - What the TV does

    private fun onStatus(status: TvStatus) {
        val tv = tv ?: return
        // Of somebody else, who has the TV now. Theirs isn't ours to stop.
        if (!isPreparing && status.state != TvState.IDLE && status.url != null && status.url !in ownUrls) {
            finish(CastTrouble.STOPPED, stopsTv = false, plays = false)
            return
        }
        if (isPreparing || isHandlingEnd) return
        // Said of the stream before.
        if (status.url != null && status.url != url) return
        if (status.state == TvState.IDLE) {
            when (status.end) {
                TvEnd.FINISHED -> if (isNearEnd()) onEnded() else onFailed()
                TvEnd.FAILED -> onFailed()
                TvEnd.STOPPED -> finish(CastTrouble.STOPPED, plays = false)
                TvEnd.NONE -> Unit
            }
            return
        }
        val isPlaying = status.state == TvState.PLAYING
        val wasPlaying = _state.value?.isPlaying
        _state.update { it?.copy(isLoading = status.state == TvState.BUFFERING, isPlaying = isPlaying) }
        presence.setPlaying(this, isPlaying)
        if (wasPlaying != isPlaying) {
            lastMs = tv.positionMs
            report()
        }
    }

    /** A stream that broke off early can look like one that is over, and the title would count as watched. */
    private fun isNearEnd(): Boolean {
        val durationMs = _state.value?.durationMs ?: return true
        return durationMs <= 0 || lastMs >= durationMs - maxOf(END_MS, durationMs / END_PART)
    }

    /** Once more from the same place if it has played, or it is back to the phone. */
    private fun onFailed() {
        val hasPlayed = playedMs >= PLAYED_MS
        playedMs = 0
        if (!hasPlayed) return finish(CastTrouble.TV)
        val atMs = lastMs
        isPreparing = true
        renegotiate { prepare(atMs, plays = true) }
    }

    private fun onTick() {
        if (isPreparing || isHandlingEnd || _state.value?.isLost == true) return
        if (_state.value?.isPlaying != true) return
        playedMs += TICK_MS
        lastMs = positionMs
        checkSegments()
    }

    private fun onLost() {
        if (_state.value?.isLost == true) return
        heldMs = heldMs ?: lastMs
        progressJob?.cancel()
        presence.setPlaying(this, false)
        _state.update { it?.copy(isLost = true, isPlaying = false) }
    }

    /** The TV may have gone on by itself, or this device may have another address on another Wi-Fi. */
    private fun onBackInReach() {
        val tv = tv ?: return
        if (_state.value?.isLost != true) return
        _state.update { it?.copy(isLost = false) }
        if (isPreparing || isHandlingEnd) return
        val address = tv.address
        val url = url
        val isSame = address != null && url != null && isStillAt(address, url)
        if (isSame && tv.status.value.state != TvState.IDLE && tv.status.value.url == url) {
            heldMs = null
            startReporting()
            onStatus(tv.status.value)
            return
        }
        val atMs = heldMs ?: lastMs
        isPreparing = true
        renegotiate { prepare(atMs, plays = true) }
    }

    // MARK: - Reports

    private fun startReporting() {
        progressJob?.cancel()
        progressJob =
            scope.launch {
                while (isActive) {
                    delay(ProgressReporter.PROGRESS_INTERVAL_MS)
                    report()
                }
            }
    }

    private fun report() {
        if (isPreparing || isHandlingEnd || heldMs != null) return
        val atMs = positionMs
        ledger.load()?.let { ledger.save(it.copy(positionMs = atMs)) }
        reports.progress(atMs * Ticks.PER_MS, isPaused = _state.value?.isPlaying != true)
    }

    // MARK: - The controls

    fun playPause() {
        val state = _state.value ?: return
        if (state.isPlaying) pause() else play()
    }

    fun play() {
        if (!isPreparing && !isHandlingEnd) tv?.play()
    }

    fun pause() {
        if (!isPreparing && !isHandlingEnd) tv?.pause()
    }

    fun seekTo(ms: Long) {
        val durationMs = _state.value?.durationMs ?: 0
        if (isPreparing || isHandlingEnd || heldMs != null || (durationMs in 1 until ms)) return
        val target = ms.coerceAtLeast(0)
        seek = target to now() + SEEK_MS
        lastMs = target
        tv?.seekTo(target)
        _state.update { it?.copy(jumps = it.jumps + 1) }
    }

    fun skipBy(deltaMs: Long) = seekTo(ResumeTimeline.skipTargetMs(positionMs, deltaMs, _state.value?.durationMs ?: 0))

    fun selectAudio(track: AudioTrack) {
        if (track.index == _state.value?.selectedAudioIndex) return
        audioIndex = track.index
        _state.update { it?.copy(selectedAudioIndex = track.index) }
        picked(audio = track.index) { it.copy(audio = AudioPick(track)) }
    }

    fun selectSubtitle(track: SubtitleTrack) {
        if (track.index == _state.value?.selectedSubtitleIndex) return
        subtitleIndex = if (track.isOff) SubtitleDecisions.NO_SERVER_SUBTITLE else track.index
        _state.update { it?.copy(selectedSubtitleIndex = subtitleIndex) }
        picked(subtitle = subtitleIndex) { it.copy(subtitle = SubtitlePick(track)) }
    }

    fun selectQuality(quality: QualityOption) {
        if (quality == _state.value?.quality) return
        _state.update { it?.copy(quality = quality) }
        again()
    }

    private fun picked(
        audio: Int? = null,
        subtitle: Int? = null,
        change: (TrackPicks) -> TrackPicks,
    ) {
        val client = request?.client ?: return
        val item = _state.value?.item ?: return
        picks = change(picks)
        trackMemory.remember(owner(client), item, picks)
        source?.let { stream ->
            scope.launch { runCatchingCancellable { client.storeTrackPicks(stream.mediaSourceId, audio, subtitle) } }
        }
        again()
    }

    /** The subtitle and the sound are in the stream, so another pick is another stream. */
    private fun again() {
        // One that is still being opened hasn't got its tracks, and the end has another title after it.
        if (isHandlingEnd || !hasChosenTracks || _state.value?.isLost == true) return
        val atMs = positionMs
        val plays = isPreparing || _state.value?.isPlaying == true || _state.value?.isLoading == true
        isPreparing = true
        renegotiate { prepare(atMs, plays) }
    }

    /** Ends it. With [bringsBack] the phone goes on from the same place, for whoever looks at the controls. */
    fun stop(bringsBack: Boolean) {
        if (tv != null) {
            finish(trouble = null, plays = bringsBack)
        } else if (waiting != null) {
            stopWaiting()
        }
    }

    // MARK: - Intro and credits

    private fun loadSegments(
        client: MediaServerClient,
        item: BaseItemDto,
    ) {
        segmentsJob?.cancel()
        tracker = null
        _state.update { it?.copy(skipSegment = null) }
        if (item.type != ItemType.EPISODE && client.kind == ServerKind.JELLYFIN) return
        segmentsJob =
            scope.launch {
                tracker = SegmentSkipTracker(runCatchingCancellable { client.getMediaSegments(item.id) }.getOrDefault(emptyList()))
            }
    }

    private fun checkSegments() {
        val tracker = tracker ?: return
        val seconds = lastMs / 1_000.0
        val auto = tracker.autoSkipTarget(seconds, settings.autoSkipIntro.value, settings.autoSkipCredits.value)
        if (auto != null) return skip(auto)
        val active = tracker.activeSegment(seconds)
        if (active?.id != _state.value?.skipSegment?.id) _state.update { it?.copy(skipSegment = active) }
    }

    fun skipSegment() {
        _state.value?.skipSegment?.let(::skip)
    }

    private fun skip(segment: MediaSegmentDto) {
        if (isPreparing || isHandlingEnd) return
        tracker?.markSkipped(segment.id)
        _state.update { it?.copy(skipSegment = null) }
        val durationMs = _state.value?.durationMs ?: 0
        val target = (segment.endSeconds * 1_000).toLong()
        if (durationMs > 0 && target >= durationMs - END_SLACK_MS) onEnded() else seekTo(target)
    }

    // MARK: - The next one

    private fun lookBeside(item: BaseItemDto) {
        besideJob?.cancel()
        if (item.type != ItemType.EPISODE) return
        besideJob =
            scope.launch {
                val found = EpisodeNeighbours(beside(item, EpisodeStep.PREVIOUS), beside(item, EpisodeStep.NEXT))
                _state.update { if (it?.itemId == item.id) it.copy(neighbours = found) else it }
            }
    }

    private suspend fun beside(
        item: BaseItemDto,
        step: EpisodeStep,
    ): BaseItemDto? {
        val client = request?.client ?: return null
        return AutoPlayNextResolver.resolve(
            item,
            step,
            episodesOf = { series, season -> runCatchingCancellable { client.getEpisodes(series, season) }.getOrNull() },
            seasonsOf = { series -> runCatchingCancellable { client.getSeasons(series) }.getOrNull() },
        )
    }

    fun playNext() {
        if (_state.value?.upNext != null) return playUpNext()
        _state.value
            ?.neighbours
            ?.next
            ?.let(::leaveFor)
    }

    fun playPrevious() {
        _state.value
            ?.neighbours
            ?.previous
            ?.let(::leaveFor)
    }

    private fun leaveFor(episode: BaseItemDto) {
        if (isHandlingEnd || (isPreparing && _state.value?.item == null)) return
        leave()
        goTo(episode, resumes = true)
    }

    /** What is on is left where it is, and hasn't ended. */
    private fun leave() {
        progressJob?.cancel()
        besideJob?.cancel()
        segmentsJob?.cancel()
        tracker = null
        reports.retire(positionMs * Ticks.PER_MS)
        tv?.pause()
    }

    private fun goTo(
        episode: BaseItemDto,
        resumes: Boolean,
    ) {
        val current = request ?: return
        clearUpNext()
        isPreparing = true
        isHandlingEnd = false
        heldMs = 0
        request = current.copy(itemId = episode.id, startMs = null)
        _state.update { it?.copy(itemId = episode.id, item = episode, isLoading = true, isPlaying = false, skipSegment = null) }
        renegotiate {
            if (resumes) withTimeoutOrNull(SETTLE_MS) { reports.settle() }
            // A list comes without chapters, and with a place that may be old.
            val item = runCatchingCancellable { current.client.getItem(episode.id) }.getOrNull() ?: episode
            open(item, if (resumes) resumeMs(item) else 0, plays = true)
        }
    }

    private fun onEnded() {
        if (isHandlingEnd) return
        isHandlingEnd = true
        progressJob?.cancel()
        tv?.pause()
        val state = _state.value ?: return
        val item = state.item
        lastMs = state.durationMs
        heldMs = state.durationMs
        reports.ended(state.durationMs * Ticks.PER_MS)
        ledger.load()?.let { ledger.save(it.copy(positionMs = state.durationMs)) }
        presence.setPlaying(this, false)
        _state.update { it?.copy(isPlaying = false, skipSegment = null) }
        scope.launch {
            val next = item?.let { state.neighbours.next ?: beside(it, EpisodeStep.NEXT) }
            // Something else was asked for meanwhile, or it is over.
            if (!isHandlingEnd || _state.value?.itemId != state.itemId) return@launch
            val autoPlay = settings.autoPlayNextEpisode.value
            // With nobody looking there is nobody to ask, as in picture-in-picture.
            when (if (next == null) EndOfItemAction.EXIT else UpNext.onEnded(hasNext = true, autoPlay, inPip = !isShown)) {
                EndOfItemAction.EXIT -> finish(trouble = null, plays = false)
                EndOfItemAction.AUTO_ADVANCE -> goTo(requireNotNull(next), resumes = false)
                EndOfItemAction.SHOW_UP_NEXT -> showUpNext(requireNotNull(next), autoPlay)
            }
        }
    }

    private fun showUpNext(
        next: BaseItemDto,
        autoPlay: Boolean,
    ) {
        _state.update { it?.copy(upNext = UpNext.start(next, autoPlay), isLoading = false) }
        lookUpFollowing(next)
        upNextJob =
            scope.launch {
                var last = now()
                while (isActive) {
                    delay(UP_NEXT_TICK_MS)
                    val time = now()
                    tellUpNext(UpNextEvent.Tick(time - last))
                    last = time
                }
            }
    }

    private fun lookUpFollowing(shown: BaseItemDto) {
        followingJob?.cancel()
        followingJob = scope.launch { tellUpNext(UpNextEvent.FollowingResolved(shown.id, beside(shown, EpisodeStep.NEXT))) }
    }

    private fun tellUpNext(event: UpNextEvent) {
        val current = _state.value?.upNext ?: return
        val step = UpNext.reduce(current, event)
        if (step.playNow) return goTo(step.state.episode, resumes = false)
        _state.update { it?.copy(upNext = step.state) }
        if (step.state.episode.id != current.episode.id) lookUpFollowing(step.state.episode)
    }

    fun playUpNext() {
        _state.value?.upNext?.let { goTo(it.episode, resumes = false) }
    }

    fun skipUpNext() = tellUpNext(UpNextEvent.Skip)

    fun cancelUpNext() = tellUpNext(UpNextEvent.Cancel)

    /** The one that just ended, from its start. */
    fun replay() {
        val item = _state.value?.item ?: return
        clearUpNext()
        isHandlingEnd = false
        isPreparing = true
        renegotiate { prepare(0, plays = true) }
        lookBeside(item)
    }

    private fun clearUpNext() {
        upNextJob?.cancel()
        followingJob?.cancel()
        _state.update { it?.copy(upNext = null) }
    }

    /** Somebody looks at the controls, or no longer: then the next episode doesn't wait to be seen. */
    fun setShown(value: Boolean) {
        isShown = value
        if (!value) tellUpNext(UpNextEvent.EnteredPip)
    }

    // MARK: - The end

    /** What a player for [itemId] is to go on from, once, and only right after it came back from the TV. */
    fun takeHandBack(
        itemId: String,
        serverId: String?,
    ): CastHandBack? {
        val (until, back) = handBack ?: return null
        handBack = null
        return back.takeIf { now() < until && it.itemId == itemId && (serverId == null || it.serverId == serverId) }
    }

    /**
     * What the player that handed its title over goes on from, now that it is over on the TV: however long ago that was,
     * but after a while without playing by itself. Null for any other player.
     */
    fun takeBack(owner: Any): CastHandBack? {
        if (giver !== owner || _isInUse.value) return null
        val (until, back) = left ?: return null
        giver = null
        left = null
        handBack = null
        return back.copy(plays = back.plays && now() < until)
    }

    /** The title there is to go on with on this device, for whoever was at the controls when it ended. */
    fun handedBack(): CastHandBack? = handBack?.takeIf { now() < it.first }?.second

    private fun finish(
        trouble: CastTrouble?,
        stopsTv: Boolean = true,
        /** The phone goes on, rather than standing still at the place. */
        plays: Boolean = true,
    ) {
        val name = tv?.name ?: return
        val state = _state.value
        val hasEnded = isHandlingEnd
        // Not the TV's own by now: it may be playing something else.
        val atMs = heldMs ?: if (stopsTv && trouble == null) positionMs else lastMs
        tv = null
        listOf(statusJob, tickJob, progressJob, besideJob, segmentsJob, upNextJob, followingJob).forEach { it?.cancel() }
        val preparing = prepareJob
        prepareJob = null
        tracker = null
        val isWanted = !hasEnded && (plays || trouble != null)
        val back =
            state?.let {
                now() + HAND_BACK_MS to CastHandBack(it.serverId, it.itemId, atMs, it.quality, plays, name, trouble, hasEnded)
            }
        handBack = back.takeIf { isWanted }
        left = back.takeIf { giver != null }
        reports.retire(atMs * Ticks.PER_MS)
        endOnServer()
        url = null
        ownUrls.clear()
        // Closed for the TV before anything else gets a turn.
        relay?.stopServing()
        scope.launch { closeRelay() }
        request = null
        isPreparing = false
        isHandlingEnd = false
        heldMs = 0
        seek = null
        picks = TrackPicks()
        presence.setPlaying(this, false)
        keepNext?.playerClosed(this)
        _state.value = null
        _ends.tryEmit(CastEnd(name, trouble))
        devices.disconnect(stopsTv)
        tellUse()
        // Last: it may be the one running this.
        preparing?.cancel()
    }

    private suspend fun closeRelay() {
        val open = relay ?: return
        relay = null
        withContext(NonCancellable + Dispatchers.IO) { open.close() }
    }

    companion object {
        /** What the TV shows: a series leads with its name. */
        fun titlesOf(
            item: BaseItemDto,
            letters: EpisodeLetters,
        ): Pair<String, String?> {
            if (item.type != ItemType.EPISODE) return item.name to item.productionYear?.toString()
            val season = item.parentIndexNumber
            val number = item.indexNumber
            val code = if (season != null && number != null) letters.code(season, number, ":") else null
            return (item.seriesName ?: item.name) to listOfNotNull(code, item.name).joinToString(" · ").ifEmpty { null }
        }

        private const val TICK_MS = 500L
        private const val UP_NEXT_TICK_MS = 100L

        /** A server can take a while to begin converting. */
        private const val LOAD_MS = 60_000L
        private const val CONNECT_MS = 60_000L
        private const val SEEK_MS = 5_000L
        private const val SEEK_SLACK_MS = 3_000L
        private const val SETTLE_MS = 3_000L
        private const val HAND_BACK_MS = 10_000L
        private const val PLAYED_MS = 10_000L
        private const val END_MS = 60_000L
        private const val END_PART = 10
        private const val END_SLACK_MS = 2_000L
    }
}
