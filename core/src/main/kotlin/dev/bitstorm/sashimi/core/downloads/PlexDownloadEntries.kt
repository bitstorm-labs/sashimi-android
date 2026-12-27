package dev.bitstorm.sashimi.core.downloads

import android.content.Context
import dev.bitstorm.sashimi.core.plex.PlexQueueEntry
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.concurrent.ConcurrentHashMap

/** A video a Plex server prepares, or has prepared, for one download on this device. */
@Serializable
data class PlexPreparedVideo(
    val queue: Int,
    val item: Int,
    /** [DownloadQuality.wireName]. */
    val quality: String,
    /** Milliseconds since 1970. */
    val added: Long,
    /** The text subtitle that is in it. */
    val subtitle: DownloadedSubtitle? = null,
) {
    internal val entry: PlexQueueEntry get() = PlexQueueEntry(queue, item)
}

@Serializable
data class PlexServerEntry(
    val serverId: String,
    val queue: Int,
    val item: Int,
)

/** Numbers of a server's queue, by saved server and item: no title, no address and no sign-in. */
@Serializable
data class PlexDownloadRecord(
    /** By `serverId/itemId`. */
    val kept: Map<String, PlexPreparedVideo> = emptyMap(),
    /** No longer needed here, and still to be deleted on their servers. */
    val done: List<PlexServerEntry> = emptyList(),
)

/** Where [PlexDownloadEntries] outlives the app. */
interface PlexDownloadRecordStore {
    fun load(): PlexDownloadRecord

    fun save(record: PlexDownloadRecord)
}

class InMemoryPlexDownloadRecordStore(
    private var record: PlexDownloadRecord = PlexDownloadRecord(),
) : PlexDownloadRecordStore {
    override fun load() = record

    override fun save(record: PlexDownloadRecord) {
        this.record = record
    }
}

/** Beside the download list rather than in it, as [TierEncodeLedger] is: nothing of the list has to change for it. */
class PrefsPlexDownloadRecordStore(
    context: Context,
) : PlexDownloadRecordStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** One that can't be read costs a video prepared again, and one left on the server until it expires. */
    override fun load(): PlexDownloadRecord =
        prefs.getString(KEY, null)?.let { text ->
            runCatchingCancellable { JSON.decodeFromString<PlexDownloadRecord>(text) }.getOrNull()
        } ?: PlexDownloadRecord()

    override fun save(record: PlexDownloadRecord) {
        prefs.edit().putString(KEY, JSON.encodeToString(record)).apply()
    }

    private companion object {
        const val PREFS = "sashimi_plex_downloads"
        const val KEY = "record"
        val JSON = Json { ignoreUnknownKeys = true }
    }
}

/** What Plex servers are preparing for this device, or have prepared. */
class PlexDownloadEntries(
    private val store: PlexDownloadRecordStore,
) {
    private var loaded: PlexDownloadRecord? = null

    private val record: PlexDownloadRecord get() = loaded ?: store.load().also { loaded = it }

    /** Of what isn't kept at the moment, but was: how long it has been waited for doesn't start over. */
    private val waitingSince = ConcurrentHashMap<DownloadKey, Long>()

    /** Prepared a second time since the app started or the person asked again. */
    private val preparedAgain: MutableSet<DownloadKey> = ConcurrentHashMap.newKeySet()

    private val allowedAt = ConcurrentHashMap<DownloadKey, Long>()

    private fun change(transform: (PlexDownloadRecord) -> PlexDownloadRecord) {
        val changed = transform(record)
        if (changed == record) return
        loaded = changed
        store.save(changed)
    }

    @Synchronized
    fun of(key: DownloadKey): PlexPreparedVideo? = record.kept[key.text]

    @Synchronized
    fun keep(
        key: DownloadKey,
        video: PlexPreparedVideo,
    ) = change { it.copy(kept = it.kept + (key.text to video)) }

    /** This device no longer needs what the server prepared for [key]. */
    @Synchronized
    fun finish(key: DownloadKey) {
        val video = record.kept[key.text] ?: return
        change { it.copy(kept = it.kept - key.text, done = it.done + PlexServerEntry(key.serverId, video.queue, video.item)) }
    }

    /** The download is over, one way or another. */
    fun end(key: DownloadKey) {
        startOver(key)
        allowedAt -= key
        finish(key)
    }

    /** The person asked again: the wait begins now. */
    @Synchronized
    fun startOver(key: DownloadKey) {
        waitingSince -= key
        preparedAgain -= key
    }

    /** It is gone from the server. False when that has happened before: a third one would go the same way. */
    @Synchronized
    fun mayPrepareAgain(key: DownloadKey): Boolean {
        of(key)?.let { waitingSince[key] = it.added }
        finish(key)
        return preparedAgain.add(key)
    }

    /**
     * Since when [key] has been waited for. One that has been gone longer than anybody waits, as with a phone that was
     * off for days, begins again.
     */
    fun waitingSince(
        key: DownloadKey,
        now: Long,
    ): Long = waitingSince[key]?.takeIf { now - it < PATIENCE_MS } ?: now

    /** Those of [serverId] that hold others up; a long one doesn't for ever. */
    @Synchronized
    fun underWay(
        serverId: String,
        now: Long,
    ): Int =
        record.kept.count { (key, video) ->
            key.substringBeforeLast('/') == serverId && now - video.added < TURN_MS
        }

    @Synchronized
    fun done(): List<PlexServerEntry> = record.done

    @Synchronized
    fun deleted(entry: PlexServerEntry) = change { it.copy(done = it.done - entry) }

    /** The server isn't saved here any more, so nothing can be deleted there. */
    @Synchronized
    fun forget(serverId: String) =
        change { record ->
            PlexDownloadRecord(
                kept = record.kept.filterKeys { it.substringBeforeLast('/') != serverId },
                done = record.done.filter { it.serverId != serverId },
            )
        }

    fun allowed(
        key: DownloadKey,
        askedAt: Long,
    ) {
        allowedAt[key] = askedAt
    }

    fun allowedAt(key: DownloadKey): Long? = allowedAt[key]

    /** An item id never has a slash in it. */
    private val DownloadKey.text: String get() = "$serverId/$itemId"

    companion object {
        /** On one server at a time. */
        const val MOST_UNDER_WAY = 3
        const val PATIENCE_MS = 12 * 60 * 60_000L
        private const val TURN_MS = 60 * 60_000L
    }
}
