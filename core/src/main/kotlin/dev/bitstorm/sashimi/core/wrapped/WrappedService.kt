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
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val mutex = Mutex()
    private val lock = Any()
    private val generation = AtomicLong()
    private val state = MutableStateFlow<Wrapped?>(null)

    /** Past years opened from the Home row, for [yearsKey]'s session only. Guarded by [lock]. */
    private val years = mutableMapOf<Int, Wrapped>()
    private var yearsKey: String? = null

    /** The session key [state] was last settled for; null before the first answer or after [clear]. */
    private var loadedKey: String? = null
    private var loadedAt = 0L

    val current: StateFlow<Wrapped?> = state.asStateFlow()

    private fun sessionKey(): String = "${client.currentServerUrl}|${client.currentUserId}"

    /**
     * Null only on a 404. Other failures throw; a body that isn't Wrapped throws [JellyfinError.DecodingError].
     * With no [year] the server picks the current one.
     */
    suspend fun fetch(year: Int? = null): Wrapped? {
        val query = listOfNotNull(year?.let { "year" to it.toString() }, "tz" to zoneId())
        val body =
            try {
                client.listsRequest("GET", "/SashimiLists/Wrapped", query)
            } catch (e: JellyfinError.HttpError) {
                if (e.statusCode == 404) return null
                throw e
            }
        return try {
            decodeWrapped(body)
        } catch (e: Exception) {
            throw JellyfinError.DecodingError
        }
    }

    /**
     * For a screen that stays open for days, as on a TV: asks again when the last answer is some hours
     * old, so the row comes and goes with the window, and at once when there has been none.
     */
    suspend fun refreshWhenOld() = refreshIf { now() - loadedAt !in 0..<OLD_MS }

    /**
     * Fetches once per session unless [force]. A 404 clears [current]; any other failure keeps it
     * for the same session and drops it when the session changed. An answer that arrives after
     * [clear] or a session switch is discarded, so one user's Wrapped never shows for another.
     */
    suspend fun refresh(force: Boolean = false) = refreshIf { force }

    /** [isDue] is asked once a request that was already running has answered. */
    private suspend fun refreshIf(isDue: () -> Boolean) {
        mutex.withLock {
            val key = sessionKey()
            if (synchronized(lock) { loadedKey == key && !isDue() }) return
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
                    loadedAt = now()
                } else if (loadedKey != key) {
                    reset()
                }
            }
        }
    }

    /** [year]'s Wrapped if this session already has it in memory (the current one or a loaded past year). */
    fun cachedYear(year: Int): Wrapped? {
        val key = sessionKey()
        synchronized(lock) {
            if (yearsKey == key) years[year]?.let { return it }
            if (loadedKey == key) state.value?.takeIf { it.year == year }?.let { return it }
            return null
        }
    }

    /**
     * [year]'s Wrapped (a Home row card), fetched once per session and then kept in memory.
     * Returns null when the answer arrived after [clear] or a session switch: it belongs to
     * someone else and is dropped. Throws [WrappedYearUnavailable] on a 404 and passes any other
     * failure through.
     */
    suspend fun loadYear(year: Int): Wrapped? {
        cachedYear(year)?.let { return it }
        val key = sessionKey()
        val startGeneration = generation.get()
        val w = fetch(year) ?: throw WrappedYearUnavailable(year)
        synchronized(lock) {
            if (generation.get() != startGeneration || sessionKey() != key) return null
            if (yearsKey != key) {
                years.clear()
                yearsKey = key
            }
            years[year] = w
        }
        return w
    }

    /** Safe to call from any thread, including while a [refresh] is in flight. */
    fun clear() {
        synchronized(lock) {
            generation.incrementAndGet()
            reset()
            years.clear()
            yearsKey = null
        }
    }

    private fun reset() {
        state.value = null
        loadedKey = null
    }

    private companion object {
        const val OLD_MS = 6 * 60 * 60_000L
    }
}

/** The server has no Wrapped for [year] (a 404). */
class WrappedYearUnavailable(
    val year: Int,
) : Exception("No Wrapped for $year")
