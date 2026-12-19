package dev.bitstorm.sashimi.core.downloads

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettledConnectivityTest {
    @Test
    fun `a brief drop is ignored and a lasting one comes through`() =
        runTest {
            val online = MutableStateFlow(true)
            val seen = mutableListOf<Boolean>()
            val job = launch { online.settled(settleMs = 2_500).collect { seen += it } }
            advanceTimeBy(3_000)

            // Flapping: off and back on within the window.
            online.value = false
            advanceTimeBy(1_000)
            online.value = true
            advanceTimeBy(5_000)
            assertEquals(listOf(true), seen)

            online.value = false
            advanceTimeBy(2_000)
            assertEquals(listOf(true), seen)
            advanceTimeBy(1_000)
            runCurrent()
            assertEquals(listOf(true, false), seen)
            job.cancel()
        }
}
