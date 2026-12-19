package dev.bitstorm.sashimi.ui.lists

import dev.bitstorm.sashimi.core.lists.WatchlistPlexLinker
import dev.bitstorm.sashimi.core.lists.WatchlistService
import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.seerr.SeerrSession
import dev.bitstorm.sashimi.core.seerr.SeerrSettingsStore
import dev.bitstorm.sashimi.core.session.TokenStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Watchlist reloads (#319): a newer load wins over an older one that answers last. */
@OptIn(ExperimentalCoroutinesApi::class)
class WatchlistReloadTest {
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val watchlistCalls = AtomicInteger()
    private val firstArrived = CountDownLatch(1)

    private fun view(title: String) = """{"entries":[{"id":"$title","type":"Movie","title":"$title","addedAt":"2026-11-08T10:00:00Z"}]}"""

    private inner class FakeServer : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val path = chain.request().url.encodedPath
            val body =
                when (path) {
                    "/SashimiLists/Watchlist" ->
                        if (watchlistCalls.getAndIncrement() == 0) {
                            firstArrived.countDown()
                            Thread.sleep(800)
                            view("old")
                        } else {
                            view("new")
                        }
                    else -> null
                }
            return Response
                .Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(if (body == null) 404 else 200)
                .message("stub")
                .body((body ?: "").toResponseBody("application/json".toMediaType()))
                .build()
        }
    }

    private val client =
        JellyfinClient(
            deviceId = "test",
            httpClient = OkHttpClient.Builder().addInterceptor(FakeServer()).build(),
        ).also { it.configure(serverUrl = "http://stub.local", accessToken = "token", userId = "u1") }

    private fun noSeerr() =
        SeerrSession(
            object : SeerrSettingsStore {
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
            },
            object : TokenStore {
                override fun get(key: String): String? = null

                override fun save(
                    value: String,
                    key: String,
                ) = true

                override fun delete(key: String) = Unit
            },
        )

    @Before fun setUp() = Dispatchers.setMain(main)

    @After fun tearDown() {
        Dispatchers.resetMain()
        main.close()
    }

    @Test
    fun `an older load that answers last does not overwrite a newer one`() =
        runBlocking {
            val service = WatchlistService(client)
            val vm =
                withContext(main) {
                    WatchlistViewModel(service, noSeerr(), WatchlistPlexLinker(service, CoroutineScope(SupervisorJob()), { false }))
                }
            // init's load is the slow one; this reload answers first.
            assertTrue(firstArrived.await(5, TimeUnit.SECONDS))
            withContext(main) { vm.load() }

            withTimeout(5_000) { vm.state.first { it.view != null } }
            // Let the slow first answer land.
            Thread.sleep(1_200)
            assertEquals(
                listOf("new"),
                vm.state.value.view!!
                    .entries
                    .map { it.title },
            )
        }
}
