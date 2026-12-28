package dev.bitstorm.sashimi.cast

import android.content.Context
import androidx.core.content.ContextCompat
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
import com.google.android.gms.cast.CastDevice
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.HlsSegmentFormat
import com.google.android.gms.cast.HlsVideoSegmentFormat
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaSeekOptions
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManager
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import dev.bitstorm.sashimi.core.cast.CastConnection
import dev.bitstorm.sashimi.core.cast.CastDeviceInfo
import dev.bitstorm.sashimi.core.cast.CastDevices
import dev.bitstorm.sashimi.core.cast.CastTv
import dev.bitstorm.sashimi.core.cast.TvEnd
import dev.bitstorm.sashimi.core.cast.TvState
import dev.bitstorm.sashimi.core.cast.TvStatus
import dev.bitstorm.sashimi.core.cast.TvVideo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.IOException
import java.net.InetAddress
import kotlin.coroutines.resume

/**
 * [CastDevices] with Google's Cast library. Nothing of the library is loaded, and nothing searched for, until somebody
 * looks for a device.
 */
class GoogleCastDevices private constructor(
    private val context: Context,
) : CastDevices {
    private val _devices = MutableStateFlow<List<CastDeviceInfo>>(emptyList())
    override val devices: StateFlow<List<CastDeviceInfo>> = _devices.asStateFlow()

    private val _connection = MutableStateFlow<CastConnection>(CastConnection.None)
    override val connection: StateFlow<CastConnection> = _connection.asStateFlow()

    private val viewers = mutableSetOf<Any>()
    private var isOpening = false
    private var isSearching = false
    private var sessions: SessionManager? = null

    /** The one that counts. What the library says of any other is about something that is over here. */
    private var session: CastSession? = null
    private var tv: SessionTv? = null

    private val router by lazy { MediaRouter.getInstance(context) }
    private val selector by lazy {
        MediaRouteSelector
            .Builder()
            .addControlCategory(CastMediaControlIntent.categoryForCast(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID))
            .build()
    }

    private val found =
        object : MediaRouter.Callback() {
            override fun onRouteAdded(
                router: MediaRouter,
                route: MediaRouter.RouteInfo,
            ) = list()

            override fun onRouteRemoved(
                router: MediaRouter,
                route: MediaRouter.RouteInfo,
            ) = list()

            override fun onRouteChanged(
                router: MediaRouter,
                route: MediaRouter.RouteInfo,
            ) = list()
        }

    private val listener =
        object : SessionManagerListener<CastSession> {
            override fun onSessionStarting(session: CastSession) {
                this@GoogleCastDevices.session = session
                _connection.value = CastConnection.Connecting(session.castDevice?.friendlyName.orEmpty())
            }

            override fun onSessionStarted(
                session: CastSession,
                sessionId: String,
            ) = whenCurrent(session) {
                tv = SessionTv(session).also { it.follow() }
                tv?.let { _connection.value = CastConnection.Connected(it) }
            }

            override fun onSessionStartFailed(
                session: CastSession,
                error: Int,
            ) = whenCurrent(session) {
                letGo()
                _connection.value = CastConnection.Failed(session.castDevice?.friendlyName.orEmpty())
            }

            override fun onSessionSuspended(
                session: CastSession,
                reason: Int,
            ) = whenCurrent(session) { tv?.let { _connection.value = CastConnection.Lost(it) } }

            override fun onSessionResumed(
                session: CastSession,
                wasSuspended: Boolean,
            ) = whenCurrent(session) {
                tv?.let {
                    it.follow()
                    _connection.value = CastConnection.Connected(it)
                }
            }

            override fun onSessionResumeFailed(
                session: CastSession,
                error: Int,
            ) = onSessionEnded(session, error)

            override fun onSessionEnded(
                session: CastSession,
                error: Int,
            ) = whenCurrent(session) {
                letGo()
                _connection.value = CastConnection.None
            }

            override fun onSessionEnding(session: CastSession) = Unit

            override fun onSessionResuming(
                session: CastSession,
                sessionId: String,
            ) = Unit
        }

    private inline fun whenCurrent(
        session: CastSession,
        act: () -> Unit,
    ) {
        if (session === this.session) act()
    }

    private fun letGo() {
        tv?.leave()
        tv = null
        session = null
    }

    override fun look(
        viewer: Any,
        wants: Boolean,
    ) {
        if (wants) viewers += viewer else viewers -= viewer
        search()
    }

    private fun search() {
        val wants = viewers.isNotEmpty()
        if (wants && sessions == null) return open()
        if (wants == isSearching) return
        isSearching = wants
        if (wants) {
            router.addCallback(selector, found, MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY)
            list()
        } else {
            router.removeCallback(found)
        }
    }

    private fun open() {
        if (isOpening) return
        isOpening = true
        CastContext
            .getSharedInstance(context, ContextCompat.getMainExecutor(context))
            .addOnSuccessListener { cast ->
                isOpening = false
                sessions = cast.sessionManager.also { it.addSessionManagerListener(listener, CastSession::class.java) }
                search()
            }.addOnFailureListener { isOpening = false } // Play services too old for it, or half updated: no devices.
    }

    private fun list() {
        _devices.value =
            router.routes
                .filter { it.isEnabled && it.matchesSelector(selector) && showsVideo(it) }
                .map { CastDeviceInfo(it.id, it.name) }
                .sortedBy { it.name.lowercase() }
    }

    private fun showsVideo(route: MediaRouter.RouteInfo): Boolean =
        CastDevice.getFromBundle(route.extras)?.hasCapability(CastDevice.CAPABILITY_VIDEO_OUT) == true

    override fun connect(id: String) {
        val route = router.routes.firstOrNull { it.id == id }
        if (route == null) {
            _connection.value =
                CastConnection.Failed(
                    devices.value
                        .firstOrNull { it.id == id }
                        ?.name
                        .orEmpty(),
                )
            return
        }
        // One left selected starts nothing.
        if (route.isSelected) router.unselect(MediaRouter.UNSELECT_REASON_DISCONNECTED)
        _connection.value = CastConnection.Connecting(route.name)
        route.select()
    }

    override fun disconnect(stopsTv: Boolean) {
        val isOpen = session != null
        letGo()
        _connection.value = CastConnection.None
        if (isOpen) sessions?.endCurrentSession(stopsTv) else router.unselect(MediaRouter.UNSELECT_REASON_DISCONNECTED)
    }

    companion object {
        /** Null for a device without Play services: it has no way to cast. */
        fun ifAvailable(context: Context): CastDevices? {
            val app = context.applicationContext
            val has = GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(app) == ConnectionResult.SUCCESS
            return if (has) GoogleCastDevices(app) else null
        }
    }
}

/** What the library's numbers say. Null while the TV has said nothing. */
internal fun tvStatus(
    playerState: Int?,
    idleReason: Int?,
    contentId: String?,
): TvStatus {
    val state =
        when (playerState) {
            MediaStatus.PLAYER_STATE_PLAYING -> TvState.PLAYING
            MediaStatus.PLAYER_STATE_PAUSED -> TvState.PAUSED
            MediaStatus.PLAYER_STATE_BUFFERING, MediaStatus.PLAYER_STATE_LOADING -> TvState.BUFFERING
            else -> TvState.IDLE
        }
    val end =
        when (idleReason.takeIf { state == TvState.IDLE }) {
            MediaStatus.IDLE_REASON_FINISHED -> TvEnd.FINISHED
            MediaStatus.IDLE_REASON_ERROR -> TvEnd.FAILED
            MediaStatus.IDLE_REASON_CANCELED -> TvEnd.STOPPED
            // Interrupted: by another video, which says so itself.
            else -> TvEnd.NONE
        }
    return TvStatus(state, contentId, end)
}

private class SessionTv(
    private val session: CastSession,
) : CastTv {
    private val device = session.castDevice
    override val name: String = device?.friendlyName.orEmpty()
    override val model: String? = device?.modelName

    // It may have come back with another.
    override val address: InetAddress? get() = session.castDevice?.inetAddress

    private val _status = MutableStateFlow(TvStatus())
    override val status: StateFlow<TvStatus> = _status.asStateFlow()

    private var client: RemoteMediaClient? = null
    private val callback =
        object : RemoteMediaClient.Callback() {
            override fun onStatusUpdated() = refresh()
        }

    fun follow() {
        leave()
        client = session.remoteMediaClient?.also { it.registerCallback(callback) }
        refresh()
    }

    fun leave() {
        client?.unregisterCallback(callback)
        client = null
    }

    private fun refresh() {
        val said = client?.mediaStatus
        _status.value = tvStatus(said?.playerState, said?.idleReason, said?.mediaInfo?.contentId)
    }

    override val positionMs: Long get() = client?.approximateStreamPosition ?: 0

    override suspend fun load(video: TvVideo): Boolean {
        val client = client ?: return false
        val isLoaded =
            suspendCancellableCoroutine { waiting ->
                val asked = client.load(castRequest(video))
                asked.setResultCallback { if (waiting.isActive) waiting.resume(it.status.isSuccess) }
                waiting.invokeOnCancellation { asked.cancel() }
            }
        refresh()
        return isLoaded
    }

    override fun play() {
        client?.play()
    }

    override fun pause() {
        client?.pause()
    }

    override fun seekTo(ms: Long) {
        client?.seek(MediaSeekOptions.Builder().setPosition(ms).build())
    }

    override var volume: Float
        get() =
            try {
                session.volume.toFloat()
            } catch (_: IllegalStateException) {
                // Out of reach.
                0f
            }
        set(value) {
            try {
                session.volume = value.coerceIn(0f, 1f).toDouble()
            } catch (_: IOException) {
                // Out of reach, and it isn't worth a word.
            } catch (_: IllegalStateException) {
                // The same.
            }
        }
}

/** Everything the TV is sent, and so what others on the network can read. */
internal fun castRequest(video: TvVideo): MediaLoadRequestData {
    val words = MediaMetadata(MediaMetadata.MEDIA_TYPE_MOVIE)
    words.putString(MediaMetadata.KEY_TITLE, video.title)
    video.subtitle?.let { words.putString(MediaMetadata.KEY_SUBTITLE, it) }
    val media =
        MediaInfo
            .Builder(video.url)
            .setStreamType(MediaInfo.STREAM_TYPE_BUFFERED)
            .setContentType("application/x-mpegURL")
            // Said, or the TV takes the pieces for something else and shows nothing.
            .setHlsSegmentFormat(HlsSegmentFormat.TS)
            .setHlsVideoSegmentFormat(HlsVideoSegmentFormat.MPEG2_TS)
            .setMetadata(words)
            .apply { if (video.durationMs > 0) setStreamDuration(video.durationMs) }
            .build()
    return MediaLoadRequestData
        .Builder()
        .setMediaInfo(media)
        .setAutoplay(video.plays)
        .setCurrentTime(video.startMs)
        .build()
}
