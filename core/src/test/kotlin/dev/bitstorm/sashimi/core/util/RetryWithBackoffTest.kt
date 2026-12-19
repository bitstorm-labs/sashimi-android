package dev.bitstorm.sashimi.core.util

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class RetryWithBackoffTest {
    @Test
    fun `a failure is retried after each delay until it succeeds`() =
        runTest {
            var calls = 0
            val value =
                retryWithBackoff(listOf(1_000, 5_000)) {
                    calls += 1
                    if (calls < 3) throw IOException("down")
                    "ok"
                }

            assertEquals("ok", value)
            assertEquals(3, calls)
            assertEquals(6_000L, currentTime)
        }

    @Test
    fun `every attempt failing gives null after the last delay's attempt`() =
        runTest {
            var calls = 0
            val value =
                retryWithBackoff<String>(listOf(1_000, 1_000)) {
                    calls += 1
                    throw IOException("down")
                }

            assertNull(value)
            assertEquals(3, calls)
        }
}
