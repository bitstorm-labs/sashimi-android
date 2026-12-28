package dev.bitstorm.sashimi.core.cast

import kotlinx.coroutines.flow.StateFlow
import java.net.InetAddress

/** Something on the network that shows video and can be cast to. */
data class CastDeviceInfo(
    val id: String,
    /** What the household calls it: "Living Room TV". */
    val name: String,
)

/**
 * The Cast devices on this network and the connection to one of them. Google's library is behind this, and nothing of
 * it in front: a TV and a phone without Play services have none of these, and the tests a made-up one.
 *
 * For the main thread, as the library is.
 */
interface CastDevices {
    /** Empty until somebody looks: see [look]. */
    val devices: StateFlow<List<CastDeviceInfo>>

    val connection: StateFlow<CastConnection>

    /** Searches for as long as any [viewer] wants to know. */
    fun look(
        viewer: Any,
        wants: Boolean,
    )

    fun connect(id: String)

    /** [stopsTv] ends what the TV shows. Not when that is somebody else's by now. */
    fun disconnect(stopsTv: Boolean)
}

sealed interface CastConnection {
    data object None : CastConnection

    data class Connecting(
        val name: String,
    ) : CastConnection

    data class Connected(
        val tv: CastTv,
    ) : CastConnection

    /** Out of reach for now; the library goes on trying. */
    data class Lost(
        val tv: CastTv,
    ) : CastConnection

    /** It didn't come to a connection. No data class: failing twice in a row is told twice. */
    class Failed(
        val name: String,
    ) : CastConnection
}

/** What a TV is asked to play. All of it can be read by everybody on the network. */
data class TvVideo(
    /** The relay's, never the server's. */
    val url: String,
    val title: String,
    val subtitle: String?,
    val startMs: Long,
    val durationMs: Long,
    val plays: Boolean,
)

/** What the TV says of itself. */
data class TvStatus(
    val state: TvState = TvState.IDLE,
    /** Of what it has loaded, or had last. */
    val url: String? = null,
    /** Why it is [TvState.IDLE]. */
    val end: TvEnd = TvEnd.NONE,
)

enum class TvState { IDLE, BUFFERING, PLAYING, PAUSED }

enum class TvEnd {
    NONE,

    /** It played to the end. */
    FINISHED,

    /** It couldn't play it, or not any further. */
    FAILED,

    /** Somebody stopped it, with the TV's remote or another phone. */
    STOPPED,
}

/** The TV that is connected. */
interface CastTv {
    val name: String

    /** What it says it is: see [dev.bitstorm.sashimi.core.playback.ReceiverStream.of]. */
    val model: String?

    /** On the network it shares with this device. */
    val address: InetAddress?

    val status: StateFlow<TvStatus>

    /** Of what it plays, from its own clock. */
    val positionMs: Long

    /** False when it can't play it. */
    suspend fun load(video: TvVideo): Boolean

    fun play()

    fun pause()

    fun seekTo(ms: Long)

    /** From 0 to 1. */
    var volume: Float
}
