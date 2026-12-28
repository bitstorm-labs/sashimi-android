package dev.bitstorm.sashimi.core.cast

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import java.net.InetAddress

/** A TV that does as it is told, or as a test says. */
class FakeTv(
    override val name: String = "Living Room TV",
    override val model: String? = "Chromecast",
) : CastTv {
    override var address: InetAddress? = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
    override val status = MutableStateFlow(TvStatus())
    override var positionMs = 0L
    override var volume = 0.5f

    val loaded = mutableListOf<TvVideo>()
    val told = mutableListOf<String>()

    /** False for a TV that can't play it; one that isn't complete for a TV that says nothing. */
    var answer = CompletableDeferred(true)

    val video get() = loaded.last()

    override suspend fun load(video: TvVideo): Boolean {
        loaded += video
        if (!answer.await()) {
            says(TvState.IDLE, TvEnd.FAILED)
            return false
        }
        positionMs = video.startMs
        says(if (video.plays) TvState.PLAYING else TvState.PAUSED)
        return true
    }

    fun says(
        state: TvState,
        end: TvEnd = TvEnd.NONE,
        url: String? = loaded.lastOrNull()?.url,
    ) {
        status.value = TvStatus(state, url, end)
    }

    override fun play() {
        told += "play"
        if (status.value.state == TvState.PAUSED) says(TvState.PLAYING)
    }

    override fun pause() {
        told += "pause"
        if (status.value.state == TvState.PLAYING) says(TvState.PAUSED)
    }

    override fun seekTo(ms: Long) {
        told += "seek $ms"
        positionMs = ms
    }
}

class FakeCastDevices(
    val tv: FakeTv = FakeTv(),
) : CastDevices {
    override val devices = MutableStateFlow(listOf(CastDeviceInfo("tv", tv.name)))
    override val connection = MutableStateFlow<CastConnection>(CastConnection.None)
    val lookers = mutableSetOf<Any>()

    /** False for a TV that takes its time: it stays at that until a test connects it. */
    var answers = true

    /** What [disconnect] was told, once it was. */
    var stoppedTv: Boolean? = null

    override fun look(
        viewer: Any,
        wants: Boolean,
    ) {
        if (wants) lookers += viewer else lookers -= viewer
    }

    override fun connect(id: String) {
        connection.value = if (answers) CastConnection.Connected(tv) else CastConnection.Connecting(tv.name)
    }

    override fun disconnect(stopsTv: Boolean) {
        stoppedTv = stopsTv
        connection.value = CastConnection.None
    }
}

class InMemoryCastLedger(
    private var record: CastRecord? = null,
) : CastLedger {
    val written = mutableListOf<CastRecord>()

    override fun load() = record

    override fun save(record: CastRecord?) {
        this.record = record
        record?.let(written::add)
    }
}
