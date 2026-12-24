package dev.bitstorm.sashimi.ui.wrapped

import dev.bitstorm.sashimi.HeldServer
import dev.bitstorm.sashimi.core.wrapped.WrappedService
import dev.bitstorm.sashimi.ui.nav.WrappedRoute
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OpenWrappedTest {
    private val server = HeldServer()
    private val service = WrappedService(server.client)
    private var failures = 0

    private suspend fun open(year: Int) = service.routeTo(year, current = 2026) { failures++ }

    @Test
    fun `this year opens at once, an earlier one when it is there`() =
        runTest {
            assertEquals(WrappedRoute(), open(2026))
            assertEquals(0, server.requested.size)
            server.json("/SashimiLists/Wrapped", """{"year":2025,"eligible":true}""")
            assertEquals(WrappedRoute(2025), open(2025))
            assertEquals(0, failures)
        }

    @Test
    fun `an earlier year that can't be had stays where it was, and says so`() =
        runTest {
            server.fail("/SashimiLists/Wrapped", 404)
            assertNull(open(2025))
            assertEquals(1, failures)
        }
}
