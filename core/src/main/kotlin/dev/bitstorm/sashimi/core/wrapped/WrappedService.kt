package dev.bitstorm.sashimi.core.wrapped

import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.network.JellyfinError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicLong

/**
 * The signed-in user's Wrapped, from the Sashimi Lists plugin (`GET /SashimiLists/Wrapped`).
 * Only a 404 means "no Wrapped"; a network error or a 5xx is never absence.
 */
class WrappedService(
    private val client: JellyfinClient,
    private val zoneId: () -> String = { ZoneId.systemDefault().id },
) {
    private val mutex = Mutex()
    private val lock = Any()
    private val generation = AtomicLong()
    private val state = MutableStateFlow<Wrapped?>(null)

    /** The session key [state] was last settled for; null before the first answer or after [clear]. */
    private var loadedKey: String? = null

    val current: StateFlow<Wrapped?> = state.asStateFlow()

    private fun sessionKey(): String = "${client.currentServerUrl}|${client.currentUserId}"

    /** Null only on a 404. Other failures throw; a body that isn't Wrapped throws [JellyfinError.DecodingError]. */
    suspend fun fetch(): Wrapped? {
        val body =
            try {
                client.listsRequest("GET", "/SashimiLists/Wrapped", listOf("tz" to zoneId()))
            } catch (e: JellyfinError.HttpError) {
                if (e.statusCode == 404) return null
                throw e
            }
        return try {
            WrappedJson.decodeFromString<Wrapped>(body)
        } catch (e: Exception) {
            throw JellyfinError.DecodingError
        }
    }

    /**
     * Fetches once per session unless [force]. A 404 clears [current]; any other failure keeps it
     * for the same session and drops it when the session changed. An answer that arrives after
     * [clear] or a session switch is discarded, so one user's Wrapped never shows for another.
     */
    suspend fun refresh(force: Boolean = false) {
        mutex.withLock {
            val key = sessionKey()
            if (!force && synchronized(lock) { loadedKey == key }) return
            val startGeneration = generation.get()
            val result: Result<Wrapped?> =
                try {
                    Result.success(fetch())
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Result.failure(e)
                }
            synchronized(lock) {
                if (generation.get() != startGeneration) return // clear() already reset everything
                if (sessionKey() != key) {
                    reset() // the session moved on mid-fetch: the answer is for someone else
                } else if (result.isSuccess) {
                    state.value = result.getOrNull()
                    loadedKey = key
                } else if (loadedKey != key) {
                    reset()
                }
            }
        }
    }

    /** Safe to call from any thread, including while a [refresh] is in flight. */
    fun clear() {
        synchronized(lock) {
            generation.incrementAndGet()
            reset()
        }
    }

    private fun reset() {
        state.value = null
        loadedKey = null
    }
}
