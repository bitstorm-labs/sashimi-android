package dev.bitstorm.sashimi.themesong

import android.content.Context
import android.media.AudioFocusRequest
import android.media.AudioManager
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import dev.bitstorm.sashimi.core.server.MediaServerClient
import dev.bitstorm.sashimi.core.settings.AppSettings
import dev.bitstorm.sashimi.core.themesong.OtherAudioProbe
import dev.bitstorm.sashimi.core.themesong.ThemeEndStep
import dev.bitstorm.sashimi.core.themesong.ThemeEndWatch
import dev.bitstorm.sashimi.core.themesong.ThemeSongPolicy
import dev.bitstorm.sashimi.core.themesong.ThemeStartDecision
import dev.bitstorm.sashimi.core.themesong.ThemeStartPolicy
import dev.bitstorm.sashimi.core.themesong.ThemeTarget
import dev.bitstorm.sashimi.core.themesong.ThemeVisitAction
import dev.bitstorm.sashimi.core.themesong.ThemeVisitState
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import dev.bitstorm.sashimi.ui.player.serverMediaSources
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Plays a show's theme song while its detail screen is on the back stack.
 *
 * This is an app-level singleton (see
 * [dev.bitstorm.sashimi.di.ServiceLocator.themeSongs]) and it owns **all** of
 * the decisions: the ExoPlayer, the visit bookkeeping, the resolved-id cache
 * and the fades. Screens only report intent — "a detail screen for show X
 * became current" / "…went away" — and never start or stop playback
 * themselves. That is the same shape as the tvOS, iOS and Roku clients, and it
 * is what keeps the interesting logic in one testable place
 * ([ThemeVisitState], in `:core`).
 *
 * Behaviour, matched to the other clients:
 *  - one play per show-visit, keyed on series id;
 *  - [START_DELAY_MS] before anything is heard, so flicking through a row of
 *    shows does not blip audio;
 *  - fades: in [FADE_IN_MS], show-change [FADE_SHOW_CHANGE_MS], end-of-track
 *    [FADE_END_MS] started *before* the track runs out, and a
 *    [FADE_HARD_CUT_MS] cut when video or a trailer starts — deliberately the
 *    fastest of the four, because the theme has to be gone before the player's
 *    own audio begins;
 *  - [TARGET_VOLUME] of system volume;
 *  - every failure path is silence. No toasts, no snackbars, no dialogs.
 *
 * **A theme song never takes audio away from anybody.** Decoration does not get
 * to interrupt something the user deliberately started, so this class never
 * holds `AUDIOFOCUS_GAIN`:
 *
 *  - if other audio is already playing, the theme silently does not happen at
 *    all ([ThemeStartPolicy]);
 *  - when it does play it requests `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK` with
 *    ExoPlayer's own focus handling switched **off**, so anything that starts
 *    mid-theme ducks us instead of being stopped by us, and calls and navigation
 *    prompts still interrupt us properly;
 *  - focus is abandoned the moment the theme stops.
 *
 * Commands are serialised through [submit] and every one of them runs on the
 * main dispatcher, which is both what ExoPlayer requires and what makes the
 * plain (unsynchronised) [ThemeVisitState] and cache safe.
 */
@OptIn(UnstableApi::class)
class ThemeSongService(
    context: Context,
    /**
     * The client for a show's server (null = the active server). A title opened
     * from another server resolves and streams its theme from that server,
     * without switching the active one.
     */
    private val clientFor: (serverId: String?) -> MediaServerClient?,
    private val settings: AppSettings,
    appScope: CoroutineScope,
    /** A film on the TV, with this device as its remote. */
    private val isCasting: () -> Boolean = { false },
) {
    private val appContext = context.applicationContext

    private val scope = CoroutineScope(appScope.coroutineContext + Dispatchers.Main.immediate)

    private val visits = ThemeVisitState()

    /**
     * Resolved theme item id per series and user for the process lifetime, **including
     * misses** (a present key with a null value). Without caching the misses,
     * the ~41% of a library that has no theme would be re-queried on every
     * single visit. A failed *request* is deliberately not cached — that is
     * "could not ask", not "there is none".
     */
    private val resolved = mutableMapOf<String, String?>()

    /** The show (and its server) behind each visit key seen so far. */
    private val targets = mutableMapOf<String, ThemeTarget>()

    private var player: ExoPlayer? = null

    /** Whose theme it plays. Read on the player's own thread. */
    @Volatile private var playingFrom: MediaServerClient? = null

    private val _isPlaying = MutableStateFlow(false)

    /**
     * True from the moment a theme starts until it is torn down. The hero
     * trailer stays silent while it is.
     */
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _endingNaturally = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /**
     * Fires when a theme reaches its natural end: as its end fade begins, or
     * when it simply stops at the end of the track. A series hero trailer ends
     * with it. [isPlaying] only turns false after the fade has finished.
     */
    val endingNaturally: SharedFlow<Unit> = _endingNaturally.asSharedFlow()

    /** The single in-flight command, so a later one cannot race an earlier one. */
    private var command: Job? = null

    private val audioManager = appContext.getSystemService(AudioManager::class.java)

    /** The focus request currently held, so exactly it can be abandoned again. */
    private var focusRequest: AudioFocusRequest? = null

    private val startPolicy =
        ThemeStartPolicy(
            OtherAudioProbe { audioManager?.isMusicActive == true },
        )

    private val listener =
        object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                submit { cut(0) }
            }
        }

    private val focusListener =
        AudioManager.OnAudioFocusChangeListener { change ->
            when (change) {
                // Permanent loss, and transient loss (a call, a navigation
                // prompt) alike: stop. A thirty-second theme is not worth
                // resuming three minutes later, so there is deliberately no
                // resume path — stopping *is* ending the visit's audio, and the
                // depth bookkeeping keeps it from restarting on its own.
                AudioManager.AUDIOFOCUS_LOSS,
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
                -> submit { cut(0) }
                // AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK: the framework ducks us
                // automatically (willPauseWhenDucked is left at its default
                // false), and we do not fight it. Listed so the intent is
                // explicit rather than an accident of the `when`.
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> Unit
                else -> Unit
            }
        }

    // Compact until a detail screen says otherwise: the safe side, since a phone is the default-off case.
    private val compactWidth = MutableStateFlow(true)

    /** The window width class the detail screen is in; it decides the setting's default until the user picks. */
    fun setCompactWidth(isCompact: Boolean) {
        compactWidth.value = isCompact
    }

    private fun settingOn(): Boolean = !isCasting() && ThemeSongPolicy.settingOn(settings.themeSongsEnabled.value, compactWidth.value)

    init {
        // Turning the setting off mid-play stops what is already playing.
        scope.launch {
            combine(settings.themeSongsEnabled, compactWidth) { stored, compact -> ThemeSongPolicy.settingOn(stored, compact) }
                .collect { enabled ->
                    if (!enabled) submit { cut(FADE_HARD_CUT_MS) }
                }
        }
    }

    // MARK: - Intent reported by screens

    /** A detail screen for [target]'s show joined the back stack. */
    fun detailAppeared(target: ThemeTarget) {
        targets[target.visitKey] = target
        val action = visits.appeared(target.visitKey)
        if (action is ThemeVisitAction.Start) {
            submit { play(action.seriesId, replacing = action.replacing != null) }
        }
    }

    /** A detail screen for [target]'s show left the back stack for good. */
    fun detailDisappeared(target: ThemeTarget) {
        if (visits.disappeared(target.visitKey) is ThemeVisitAction.Stop) {
            submit { cut(FADE_SHOW_CHANGE_MS) }
        }
    }

    // MARK: - Intent reported by the app

    /**
     * Video playback or a trailer is starting. The fastest fade of the four on
     * purpose: the theme must be silent before the player's audio begins.
     */
    fun stopForPlayback() {
        submit { cut(FADE_HARD_CUT_MS) }
    }

    /** The app left the foreground. Nothing ambient should outlive that. */
    fun onAppBackgrounded() {
        submit { cut(0) }
    }

    // MARK: - Execution

    /**
     * Runs [block] after the previous command has fully unwound. Serialising
     * this way means every command can assume it is the only one touching the
     * player, and that a fade it interrupts left the player in a state the next
     * command handles (each one either fades from wherever the volume is, or
     * replaces the player outright).
     */
    private fun submit(block: suspend () -> Unit) {
        val previous = command
        command =
            scope.launch {
                previous?.cancelAndJoin()
                block()
            }
    }

    /** [visitKey] is a [ThemeTarget.visitKey]; see [targets]. */
    private suspend fun play(
        visitKey: String,
        replacing: Boolean,
    ) {
        // Captured before the cut below, because after it the answer is always
        // "no" and the AudioManager probe would be looking at the tail of our
        // own theme. See ThemeStartPolicy.
        val alreadyOwnsAudio = player != null

        // Whatever the previous show was playing goes first.
        if (alreadyOwnsAudio) cut(if (replacing) FADE_SHOW_CHANGE_MS else FADE_HARD_CUT_MS)

        delay(START_DELAY_MS)

        // Deferring to the user's own audio is checked here rather than earlier:
        // after the delay, so a show flicked past never queries anything, and
        // before the lookup, so a skipped visit costs no request either.
        val decision = startPolicy.decide(settingOn(), alreadyOwnsAudio)
        if (decision != ThemeStartDecision.PLAY) return

        val target = targets[visitKey] ?: return
        // A server that has since been removed or signed out is one more silence.
        // Pinned: the theme's id says nothing to the next server, should the viewer switch in between.
        val client = clientFor(target.serverId)?.pinned() ?: return
        val themeId = resolveThemeId(visitKey, target.seriesId, client) ?: return
        val url = client.themeAudioStreamUrl(themeId) ?: return
        // The visit can have moved on while the lookup was in flight.
        if (visits.currentKey != visitKey) return

        // Denied focus is one more silent no-op: something more important than a
        // theme song is using the audio.
        if (!requestFocus()) return

        val active = obtainPlayer()
        active.volume = 0f
        playingFrom = client
        active.setMediaItem(MediaItem.fromUri(url))
        active.prepare()
        active.play()
        _isPlaying.value = true
        fadeTo(TARGET_VOLUME, FADE_IN_MS)
        awaitEnd(active)
    }

    /**
     * Requests **transient, duckable** focus — never `AUDIOFOCUS_GAIN`. The
     * difference is the whole point: `GAIN` would stop the user's music or
     * podcast outright and leave them to restart it by hand, whereas
     * `GAIN_TRANSIENT_MAY_DUCK` means anything that starts while a theme is
     * playing simply ducks it.
     */
    private fun requestFocus(): Boolean {
        val manager = audioManager ?: return false
        val request =
            AudioFocusRequest
                .Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(
                    // The platform AudioAttributes, not Media3's — a focus
                    // request takes android.media's type.
                    android.media.AudioAttributes
                        .Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                ).setOnAudioFocusChangeListener(focusListener)
                .build()
        val granted = manager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        // Only a granted request is worth remembering; recording a denied one
        // would leave [release] abandoning focus it never held.
        focusRequest = if (granted) request else null
        return granted
    }

    private fun abandonFocus() {
        val request = focusRequest ?: return
        focusRequest = null
        audioManager?.abandonAudioFocusRequest(request)
    }

    /**
     * The theme item id for [seriesId], from cache when known. Only a definite
     * answer from the server is cached; a thrown request is left uncached so a
     * transient failure does not permanently mute a show.
     */
    private suspend fun resolveThemeId(
        visitKey: String,
        seriesId: String,
        client: MediaServerClient,
    ): String? {
        // Per signed-in user too: what a library holds depends on who asks, so
        // an id (or a miss) resolved for one account is not reused for another
        // account on the same server after a user switch. And per server: two of
        // one Plex account can each have a show with this id.
        val cacheKey = "$visitKey@${client.storageKey}"
        if (resolved.containsKey(cacheKey)) return resolved[cacheKey]
        val result = runCatchingCancellable { client.getThemeSongItemId(seriesId) }
        if (result.isFailure) return null
        val id = result.getOrNull()
        resolved[cacheKey] = id
        return id
    }

    /**
     * Waits out the track, starting the long fade [FADE_END_MS] *before* the end
     * rather than after it — fading a track that has already finished is
     * silence fading into silence.
     */
    private suspend fun awaitEnd(active: ExoPlayer) {
        // Also gives up on a stream that never gets ready (see ThemeEndWatch):
        // that is one more silence, so it is not announced as a natural end.
        val watch = ThemeEndWatch(fadeEndMs = FADE_END_MS)
        while (true) {
            delay(END_POLL_MS)
            val step =
                watch.poll(
                    elapsedMs = END_POLL_MS,
                    isReady = active.playbackState == Player.STATE_READY,
                    isEnded = active.playbackState == Player.STATE_ENDED,
                    durationMs = active.duration.takeIf { it != C.TIME_UNSET },
                    positionMs = active.currentPosition,
                )
            when (step) {
                ThemeEndStep.CONTINUE -> continue
                ThemeEndStep.ENDED -> _endingNaturally.tryEmit(Unit)
                ThemeEndStep.FADE_OUT -> {
                    _endingNaturally.tryEmit(Unit)
                    fadeTo(0f, FADE_END_MS)
                }
                ThemeEndStep.GIVE_UP -> Unit
            }
            break
        }
        release()
    }

    /** Fades out over [fadeMs] and tears the player down. A no-op when silent. */
    private suspend fun cut(fadeMs: Long) {
        if (player == null) return
        fadeTo(0f, fadeMs)
        release()
    }

    private suspend fun fadeTo(
        target: Float,
        durationMs: Long,
    ) {
        val active = player ?: return
        if (durationMs <= 0L) {
            active.volume = target
            return
        }
        val from = active.volume
        val steps = (durationMs / FADE_STEP_MS).toInt().coerceAtLeast(1)
        for (step in 1..steps) {
            delay(FADE_STEP_MS)
            active.volume = from + (target - from) * (step.toFloat() / steps)
        }
        active.volume = target
    }

    private fun obtainPlayer(): ExoPlayer {
        player?.let { return it }
        val created =
            ExoPlayer
                .Builder(appContext)
                .setMediaSourceFactory(serverMediaSources(appContext) { playingFrom?.awaitAddress(it) })
                .build()
                .apply {
                    setAudioAttributes(
                        AudioAttributes
                            .Builder()
                            .setUsage(C.USAGE_MEDIA)
                            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                            .build(),
                        // handleAudioFocus = FALSE. ExoPlayer's built-in handler
                        // derives AUDIOFOCUS_GAIN from USAGE_MEDIA and offers no
                        // way to ask for anything gentler, so letting it manage
                        // focus is exactly what would stop the user's music.
                        // Focus is requested by hand in requestFocus() instead.
                        false,
                    )
                    repeatMode = Player.REPEAT_MODE_OFF
                    addListener(listener)
                }
        player = created
        return created
    }

    /**
     * Released rather than kept idle: a theme plays rarely and briefly, and
     * tearing it down is what hands the transient focus back. Granting and
     * building the player are adjacent and unsuspended in [play], so a held
     * focus request always has a player to be released alongside it.
     */
    private fun release() {
        player?.let {
            it.removeListener(listener)
            it.stop()
            it.release()
        }
        player = null
        _isPlaying.value = false
        abandonFocus()
    }

    companion object {
        /** Long enough that flicking through a row of shows never blips audio. */
        const val START_DELAY_MS = 750L
        const val FADE_IN_MS = 1000L
        const val FADE_SHOW_CHANGE_MS = 400L
        const val FADE_END_MS = 1500L
        const val FADE_HARD_CUT_MS = 250L
        const val TARGET_VOLUME = 0.6f

        private const val FADE_STEP_MS = 40L
        private const val END_POLL_MS = 200L
    }
}
