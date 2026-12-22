package dev.bitstorm.sashimi

import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.seerr.SeerrSession
import dev.bitstorm.sashimi.core.seerr.SeerrSettingsStore
import dev.bitstorm.sashimi.core.session.TokenStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.TimeUnit

/**
 * The harness for a ViewModel test: `Dispatchers.Main` on virtual time, and a
 * [server] whose answers arrive on the test's own thread. Nothing runs until
 * the test lets it (`runCurrent()`, `advanceTimeBy()`, `advanceUntilIdle()`),
 * so a debounce or a retry's backoff costs no real time, "the answer landed
 * and nothing changed" needs no sleep, and answers arrive in the order the
 * test picks ([HeldServer.hold]).
 *
 * Calls that move to `Dispatchers.IO` themselves (Seerr, playlist and subtitle
 * fetches) are outside virtual time; a test that needs one waits on its result.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ViewModelRule : TestWatcher() {
    val main = StandardTestDispatcher()
    val server = HeldServer()

    /** A scope that outlives the ViewModel, as the app's own does. */
    val appScope = CoroutineScope(SupervisorJob() + main)

    override fun starting(description: Description) = Dispatchers.setMain(main)

    override fun finished(description: Description) = Dispatchers.resetMain()

    fun test(body: suspend TestScope.() -> Unit) =
        runTest(main) {
            try {
                body()
            } finally {
                // runTest ends by running what is still scheduled, and a player's polling loop never runs out.
                appScope.cancel()
            }
        }
}

/** [StubJellyfin] answering inline, with the option to keep some answers back. */
class HeldServer(
    private val stub: StubJellyfin = StubJellyfin(),
) {
    /** "METHOD path" or path -> (status, JSON); read when the answer is given, not when it was asked for. */
    val routes: MutableMap<String, Pair<Int, String>> get() = stub.routes

    /** Every request answered, as "METHOD path". */
    val requested: MutableList<String> get() = stub.requested

    /** See [StubJellyfin.answer]. */
    var answer: (Request) -> String? by stub::answer

    private var holding: Held? = null

    /** Requests kept back since [hold]; [release] answers them, oldest first. */
    class Held internal constructor() {
        private val waiting = ArrayDeque<Runnable>()

        val count: Int get() = waiting.size

        internal fun add(request: Runnable) = waiting.addLast(request)

        fun release() {
            while (true) (waiting.removeFirstOrNull() ?: return).run()
        }
    }

    /** From now until [resume], requests are sent but not answered. */
    fun hold(): Held = Held().also { holding = it }

    /** Answer new requests again. The ones already held stay held until released. */
    fun resume() {
        holding = null
    }

    private val inline =
        object : AbstractExecutorService() {
            override fun execute(command: Runnable) {
                holding?.add(command) ?: command.run()
            }

            override fun shutdown() = Unit

            override fun shutdownNow(): List<Runnable> = emptyList()

            override fun isShutdown() = false

            override fun isTerminated() = false

            override fun awaitTermination(
                timeout: Long,
                unit: TimeUnit,
            ) = true
        }

    val client: JellyfinClient =
        JellyfinClient(
            deviceId = "test",
            httpClient =
                OkHttpClient
                    .Builder()
                    .dispatcher(Dispatcher(inline).apply { maxRequestsPerHost = maxRequests })
                    .addInterceptor(stub)
                    .build(),
        ).also { it.configure(serverUrl = "http://stub.local", accessToken = "token", userId = StubJellyfin.USER) }

    fun json(
        route: String,
        body: String,
    ) {
        routes[route] = 200 to body
    }

    fun fail(
        route: String,
        status: Int = 400,
    ) {
        routes[route] = status to ""
    }

    fun asked(route: String): Int = synchronized(requested) { requested.count { it == route } }
}

/** A device with no Requests account: nothing stored, nothing kept. */
fun signedOutSeerr(): SeerrSession = SeerrSession(NoSeerrSettings, NoTokens)

object NoSeerrSettings : SeerrSettingsStore {
    override fun getString(key: String): String? = null

    override fun getInt(key: String): Int? = null

    override fun putString(
        key: String,
        value: String?,
    ) = Unit

    override fun putInt(
        key: String,
        value: Int?,
    ) = Unit
}

object NoTokens : TokenStore {
    override fun get(key: String): String? = null

    override fun save(
        value: String,
        key: String,
    ) = true

    override fun delete(key: String) = Unit
}
