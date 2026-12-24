package dev.bitstorm.sashimi.core.wrapped

import dev.bitstorm.sashimi.core.lists.StubServer
import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.network.JellyfinError
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.URLDecoder

class WrappedServiceTest {
    private val path = "GET /SashimiLists/Wrapped"
    private val stub = StubServer()

    private val client =
        JellyfinClient(deviceId = "test", httpClient = OkHttpClient.Builder().addInterceptor(stub).build()).also {
            it.configure(serverUrl = "http://stub.local", accessToken = "token", userId = "me")
        }

    private val service = WrappedService(client, zoneId = { "America/Denver" })

    @Test
    fun `fetch sends the device zone and no year`() =
        runTest {
            stub.routes[path] = 200 to WRAPPED_FULL
            assertEquals(2026, service.fetch()?.year)
            val call = URLDecoder.decode(stub.calls(path).single().call, "UTF-8")
            assertTrue(call, "tz=America/Denver" in call)
            assertFalse(call, "year=" in call)
        }

    @Test
    fun `a null name or date drops only that entry, not the whole wrapped`() =
        runTest {
            stub.routes[path] =
                200 to
                WRAPPED_FULL
                    .replace(""""name": "Doctor Who", "seconds": 252000, "episodes"""", """"name": null, "seconds": 252000, "episodes"""")
                    .replace(""""name": "Third Show"""", """"name": null""")
                    .replace(""""name": "The King's Speech"""", """"name": null""")
                    .replace(""""date": "2026-03-20"""", """"date": null""")
            val w = service.fetch()!!
            assertEquals(2026, w.year)
            assertNull(w.showOfYear)
            assertNull(w.movieOfYear)
            assertNull(w.biggestDay)
            assertEquals(listOf("Doctor Who", "Plex Only Show", "Fourth Show", "Fifth Show"), w.topShows.map { it.name })
        }

    @Test
    fun `a 404 means no wrapped`() =
        runTest {
            assertNull(service.fetch())
        }

    @Test
    fun `a 404 hides wrapped even after a good fetch`() =
        runTest {
            stub.queued[path] = ArrayDeque(listOf(200 to WRAPPED_FULL, 404 to ""))
            service.refresh(force = true)
            assertEquals(2026, service.current.value?.year)
            service.refresh(force = true)
            assertNull(service.current.value)
        }

    @Test
    fun `a 500 keeps the last wrapped for the same session`() =
        runTest {
            stub.queued[path] = ArrayDeque(listOf(200 to WRAPPED_FULL))
            stub.routes[path] = 500 to "" // the client retries a GET, so the 500 must outlast the queue
            service.refresh(force = true)
            service.refresh(force = true)
            assertEquals(2026, service.current.value?.year)
        }

    @Test
    fun `a network error keeps the last wrapped`() =
        runTest {
            stub.routes[path] = 200 to WRAPPED_FULL
            service.refresh(force = true)
            stub.unreachable += path
            service.refresh(force = true)
            assertEquals(2026, service.current.value?.year)
        }

    @Test
    fun `a session switch drops the old user's wrapped`() =
        runTest {
            stub.routes[path] = 200 to WRAPPED_FULL
            service.refresh()
            assertEquals(2026, service.current.value?.year)
            client.configure(serverUrl = "http://stub.local", accessToken = "token", userId = "other")
            stub.unreachable += path
            service.refresh()
            assertNull(service.current.value)
        }

    @Test
    fun `refresh fetches once per session unless forced`() =
        runTest {
            stub.routes[path] = 200 to WRAPPED_FULL
            service.refresh()
            service.refresh()
            assertEquals(1, stub.calls(path).size)
            service.refresh(force = true)
            assertEquals(2, stub.calls(path).size)
        }

    @Test
    fun `a screen that stays open asks again after some hours, and at once after a failure`() =
        runTest {
            var now = 1_000_000_000L
            val service = WrappedService(client, zoneId = { "UTC" }, now = { now })
            stub.routes[path] = 200 to WRAPPED_FULL
            service.refreshWhenOld()
            now += 5 * 3_600_000
            service.refreshWhenOld()
            assertEquals(1, stub.calls(path).size)
            now += 2 * 3_600_000
            stub.routes[path] = 404 to ""
            service.refreshWhenOld()
            assertEquals(2, stub.calls(path).size)
            assertNull("the weeks are over", service.current.value)

            service.clear()
            stub.unreachable += path
            service.refreshWhenOld()
            assertNull(service.current.value)
            stub.unreachable -= path
            stub.routes[path] = 200 to WRAPPED_FULL
            service.refreshWhenOld()
            assertEquals(2026, service.current.value?.year)
        }

    @Test
    fun `a screen that opens while the app is asking already doesn't ask again`() =
        runTest {
            stub.routes[path] = 200 to WRAPPED_FULL
            val launch = async(start = CoroutineStart.UNDISPATCHED) { service.refresh() }
            service.refreshWhenOld()
            launch.await()
            assertEquals(2026, service.current.value?.year)
            assertEquals(1, stub.calls(path).size)
        }

    @Test
    fun `clear forgets the wrapped and the session`() =
        runTest {
            stub.routes[path] = 200 to WRAPPED_FULL
            service.refresh()
            service.clear()
            assertNull(service.current.value)
            service.refresh()
            assertEquals(2, stub.calls(path).size)
        }

    @Test
    fun `malformed json is a decoding error`() =
        runTest {
            stub.routes[path] = 200 to "{"
            try {
                service.fetch()
                fail("expected DecodingError")
            } catch (e: JellyfinError.DecodingError) {
                // expected
            }
        }

    @Test
    fun `the zone is percent-encoded on the wire`() =
        runTest {
            stub.routes[path] = 200 to WRAPPED_FULL
            WrappedService(client, zoneId = { "Etc/GMT+7" }).fetch()
            val raw = stub.calls(path).single().call
            assertTrue(raw, "tz=Etc%2FGMT%2B7" in raw)
        }

    /** Starts a refresh whose answer is held on the wire; returns the job and a release switch. */
    private suspend fun kotlinx.coroutines.CoroutineScope.heldRefresh(): Pair<kotlinx.coroutines.Deferred<Unit>, () -> Unit> {
        stub.routes[path] = 200 to WRAPPED_FULL
        val latch = java.util.concurrent.CountDownLatch(1)
        stub.held[path] = latch
        val job = async(kotlinx.coroutines.Dispatchers.Default) { service.refresh() }
        withContext(kotlinx.coroutines.Dispatchers.Default) {
            withTimeout(5_000) { while (stub.calls(path).isEmpty()) delay(10) }
        }
        return job to { latch.countDown() }
    }

    @Test
    fun `an answer that lands after clear is discarded`() =
        runTest {
            val (job, release) = heldRefresh()
            try {
                service.clear()
            } finally {
                release()
            }
            job.await()
            assertNull(service.current.value)
            service.refresh()
            assertEquals("the key was forgotten, so the next refresh fetches", 2, stub.calls(path).size)
        }

    @Test
    fun `an answer for the old user is discarded after a session switch`() =
        runTest {
            val (job, release) = heldRefresh()
            try {
                client.configure(serverUrl = "http://stub.local", accessToken = "token", userId = "other")
            } finally {
                release()
            }
            job.await()
            assertNull(service.current.value)
        }

    private val wrapped2025 = WRAPPED_FULL.replace("\"year\": 2026", "\"year\": 2025")

    @Test
    fun `a past year is fetched with its year and the zone`() =
        runTest {
            stub.routes[path] = 200 to wrapped2025
            assertEquals(2025, service.loadYear(2025)?.year)
            val call = URLDecoder.decode(stub.calls(path).single().call, "UTF-8")
            assertTrue(call, "year=2025" in call)
            assertTrue(call, "tz=America/Denver" in call)
        }

    @Test
    fun `a past year is fetched once and then served from memory`() =
        runTest {
            stub.routes[path] = 200 to wrapped2025
            service.loadYear(2025)
            assertEquals(2025, service.loadYear(2025)?.year)
            assertEquals(2025, service.cachedYear(2025)?.year)
            assertEquals(1, stub.calls(path).size)
        }

    @Test
    fun `this year opens from the current wrapped without a fetch`() =
        runTest {
            stub.routes[path] = 200 to WRAPPED_FULL
            service.refresh()
            assertEquals(2026, service.loadYear(2026)?.year)
            assertEquals(1, stub.calls(path).size)
        }

    @Test
    fun `a past year the server has no wrapped for is a failure`() =
        runTest {
            try {
                service.loadYear(2025)
                fail("expected a failure")
            } catch (e: WrappedYearUnavailable) {
                assertEquals(2025, e.year)
            }
            assertNull(service.cachedYear(2025))
        }

    @Test
    fun `the past-year cache is dropped on clear and on a session switch`() =
        runTest {
            stub.routes[path] = 200 to wrapped2025
            service.loadYear(2025)
            client.configure(serverUrl = "http://stub.local", accessToken = "token", userId = "other")
            assertNull(service.cachedYear(2025))
            service.loadYear(2025)
            service.clear()
            assertNull(service.cachedYear(2025))
        }

    @Test
    fun `a past year answer for the old user is dropped after a session switch`() =
        runTest {
            stub.routes[path] = 200 to wrapped2025
            val latch = java.util.concurrent.CountDownLatch(1)
            stub.held[path] = latch
            val job = async(kotlinx.coroutines.Dispatchers.Default) { service.loadYear(2025) }
            withContext(kotlinx.coroutines.Dispatchers.Default) {
                withTimeout(5_000) { while (stub.calls(path).isEmpty()) delay(10) }
            }
            try {
                client.configure(serverUrl = "http://stub.local", accessToken = "token", userId = "other")
            } finally {
                latch.countDown()
            }
            assertNull("the old user's answer is never handed out", job.await())
            assertNull(service.cachedYear(2025))
        }

    @Test
    fun `a past year answer that lands after clear is dropped`() =
        runTest {
            stub.routes[path] = 200 to wrapped2025
            val latch = java.util.concurrent.CountDownLatch(1)
            stub.held[path] = latch
            val job = async(kotlinx.coroutines.Dispatchers.Default) { service.loadYear(2025) }
            withContext(kotlinx.coroutines.Dispatchers.Default) {
                withTimeout(5_000) { while (stub.calls(path).isEmpty()) delay(10) }
            }
            try {
                service.clear()
            } finally {
                latch.countDown()
            }
            assertNull(job.await())
            assertNull(service.cachedYear(2025))
        }
}
