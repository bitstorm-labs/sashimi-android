package dev.bitstorm.sashimi.core.wrapped

import dev.bitstorm.sashimi.core.lists.StubServer
import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.network.JellyfinError
import kotlinx.coroutines.test.runTest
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
}
