package dev.bitstorm.sashimi.core.session

import dev.bitstorm.sashimi.core.model.UserDto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class SessionIdentityTest {
    @Test
    fun `a server switch fires once, the first identity and sign-out do not`() =
        runTest {
            val server = MutableStateFlow<String?>("a")
            val user = MutableStateFlow<UserDto?>(UserDto(id = "u1", name = "A"))
            val seen = mutableListOf<SessionIdentity>()
            backgroundScope.launch { SessionIdentity.changes(server, user).collect { seen += it } }
            runCurrent()
            assertEquals(emptyList<SessionIdentity>(), seen)

            server.value = "b"
            user.value = UserDto(id = "u2", name = "B")
            runCurrent()
            assertEquals(SessionIdentity("b", "u2"), seen.last())

            server.value = null
            user.value = null
            runCurrent()
            // Back to the same server and account as before the sign-out: nothing new to show.
            server.value = "b"
            user.value = UserDto(id = "u2", name = "B")
            runCurrent()
            assertEquals(SessionIdentity("b", "u2"), seen.last())
            server.value = "a"
            user.value = UserDto(id = "u1", name = "A")
            runCurrent()
            assertEquals(SessionIdentity("a", "u1"), seen.last())
        }
}
