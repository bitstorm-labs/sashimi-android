package dev.bitstorm.sashimi.core.plex

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.lang.ref.WeakReference

/** A subtitle stored on the account for a stream, to be put back after it. Numbers only: no title and no sign-in. */
@Serializable
data class PlexPutBack(
    val itemId: String,
    val partId: String,
    /** What the file had before; 0 for none. */
    val before: Int,
    /** What this app asked to have stored since. */
    val stored: Set<Int>,
)

/** Keeps what is still to be put back on this device, for when the app is killed before it is. */
interface PlexPutBackStore {
    /** [account] is one person's on one server, as in [PlexClient.storageKey]. */
    fun load(account: String): List<PlexPutBack>

    fun save(
        account: String,
        putBacks: List<PlexPutBack>,
    )
}

/**
 * What this app has done to the subtitles an account has stored on a server. The clients of one account share it:
 * a film that goes on after a switch has a client of its own.
 */
class PlexStoredSubtitles internal constructor(
    private val account: String,
    private val store: PlexPutBackStore?,
) {
    private class Entry(
        val putBack: PlexPutBack,
        /** Whose stream it is for; null, or gone, once nobody's. */
        val owner: WeakReference<Any>?,
    )

    /** A subtitle this app stored for a file or put back, as the [order]-th. */
    private class Written(
        val subtitle: Int,
        val order: Long,
    )

    private val lock = Mutex()

    // Changed under the lock only, as is [writes].
    private var entries: MutableMap<String, Entry>? = null
    private val written = mutableMapOf<String, Written>()

    @Volatile internal var writes = 0L
        private set

    internal suspend fun <T> locked(work: suspend PlexStoredSubtitles.() -> T): T = lock.withLock { work() }

    private suspend fun entries(): MutableMap<String, Entry> =
        entries ?: withContext(Dispatchers.IO) { store?.load(account).orEmpty() }
            .associateTo(mutableMapOf()) { it.partId to Entry(it, owner = null) }
            .also { entries = it }

    private suspend fun save(entries: Map<String, Entry>) {
        val putBacks = entries.values.map { it.putBack }
        if (store != null) withContext(Dispatchers.IO) { store.save(account, putBacks) }
    }

    internal suspend fun of(partId: String): PlexPutBack? = entries()[partId]?.putBack

    /** Those of [owner]'s streams, and those nobody's stream has any more. */
    internal suspend fun open(owner: Any): List<PlexPutBack> =
        entries().values.filter { entry -> entry.owner?.get().let { it == null || it === owner } }.map { it.putBack }

    internal suspend fun keep(
        putBack: PlexPutBack,
        owner: Any?,
    ) {
        val isKnown = entries().put(putBack.partId, Entry(putBack, owner?.let(::WeakReference)))?.putBack == putBack
        if (!isKnown) save(entries())
    }

    internal suspend fun drop(partId: String) {
        if (entries().remove(partId) != null) save(entries())
    }

    internal fun wrote(
        partId: String,
        subtitle: Int,
    ) {
        written[partId] = Written(subtitle, ++writes)
    }

    /** What this app stored last for the file, if that was after [writesBefore]. */
    internal fun writtenSince(
        partId: String,
        writesBefore: Long,
    ): Int? = written[partId]?.takeIf { it.order > writesBefore }?.subtitle
}
