package dev.bitstorm.sashimi.core.util

import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppScopeTest {
    @Test
    fun `an uncaught throw in one child is handled and siblings keep running`() =
        runBlocking {
            val caught = mutableListOf<Throwable>()
            val scope = appCoroutineScope { caught += it }
            var sibling = 0
            val sleeper =
                scope.launch {
                    repeat(3) {
                        delay(5)
                        sibling++
                    }
                }
            scope.launch { throw IllegalStateException("boom") }.join()
            sleeper.join()
            assertEquals(1, caught.size)
            assertEquals("boom", caught.single().message)
            assertEquals(3, sibling)
            assertTrue(scope.coroutineContext[kotlinx.coroutines.Job]!!.isActive)
        }
}
