package dev.bitstorm.sashimi.core.util

import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class BoundedParallelTest {
    @Test
    fun `runs up to the limit at once and keeps input order`() =
        runTest {
            val inFlight = AtomicInteger()
            val peak = AtomicInteger()
            val out =
                (1..10).mapBounded(limit = 3) { n ->
                    peak.accumulateAndGet(inFlight.incrementAndGet(), ::maxOf)
                    // Later inputs finish first, so order must come from the input.
                    delay(100L - n)
                    inFlight.decrementAndGet()
                    n * 2
                }
            assertEquals((1..10).map { it * 2 }, out)
            assertEquals(3, peak.get())
        }
}
