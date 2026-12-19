package dev.bitstorm.sashimi.ui.home

import dev.bitstorm.sashimi.StubJellyfin
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A failed Recently Added load must not be mistaken for (and cached as) an empty library. */
class RecentlyAddedLoaderTest {
    private val stub = StubJellyfin()

    @Test
    fun `a server failure is an error, not an empty row`() =
        runTest {
            stub.routes["/Users/${StubJellyfin.USER}/Items"] = 500 to ""

            val result = runCatching { RecentlyAddedLoader.load(stub.client(), "lib", "Movies", "movies") }

            assertTrue("load failed: $result", result.isFailure)
        }

    @Test
    fun `an empty answer is an empty row`() =
        runTest {
            stub.routes["/Users/${StubJellyfin.USER}/Items"] = 200 to StubJellyfin.items()

            val data = RecentlyAddedLoader.load(stub.client(), "lib", "Movies", "movies")

            assertEquals(emptyList<Any>(), data.items)
            assertTrue("an empty answer is kept", data.isSettled)
        }

    @Test
    fun `a failed row is not kept, so the next Home load asks again`() {
        assertFalse(RecentlyAddedData(failed = true).isSettled)
    }
}
