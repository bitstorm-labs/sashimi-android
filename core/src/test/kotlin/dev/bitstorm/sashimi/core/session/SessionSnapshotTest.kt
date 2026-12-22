package dev.bitstorm.sashimi.core.session

import dev.bitstorm.sashimi.core.model.UserDto
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SessionSnapshotTest {
    @Test
    fun `every sign-in, switch and sign-out is a new snapshot, and nothing else is`() =
        runTest {
            val auth = MutableStateFlow(false)
            val server = MutableStateFlow<String?>(null)
            val user = MutableStateFlow<UserDto?>(null)
            val seen = mutableListOf<SessionSnapshot>()
            backgroundScope.launch { SessionSnapshot.of(auth, server, user).collect(seen::add) }
            runCurrent()
            assertEquals("the signed-out start counts", listOf(SessionSnapshot(false, null, null)), seen)

            server.value = "a"
            user.value = UserDto(id = "u1", name = "A")
            auth.value = true
            runCurrent()
            assertEquals(SessionSnapshot(true, "a", "u1"), seen.last())

            val signedIn = seen.size
            user.value = UserDto(id = "u1", name = "Renamed")
            runCurrent()
            assertEquals("the same account", signedIn, seen.size)

            user.value = UserDto(id = "u2", name = "B")
            runCurrent()
            assertEquals(SessionSnapshot(true, "a", "u2"), seen.last())

            auth.value = false
            runCurrent()
            assertEquals(SessionSnapshot(false, "a", "u2"), seen.last())
        }
}
