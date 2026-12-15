package dev.bitstorm.sashimi.core.quickconnect

import dev.bitstorm.sashimi.core.network.JellyfinError
import dev.bitstorm.sashimi.core.network.SignInMessages
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.UnknownHostException

private class StubApprovalClient(
    var enabled: Boolean = true,
    var answer: Result<Boolean> = Result.success(true),
) : QuickConnectApprovalClient {
    val authorizedCodes = mutableListOf<String>()

    /** When set, authorize waits on it, so a test can look at the state mid-request. */
    var gate: CompletableDeferred<Unit>? = null

    /** When set, the availability check waits on it. */
    var enabledGate: CompletableDeferred<Unit>? = null

    override suspend fun isQuickConnectEnabled(): Boolean {
        enabledGate?.await()
        return enabled
    }

    override suspend fun authorizeQuickConnect(code: String): Boolean {
        authorizedCodes += code
        gate?.await()
        return answer.getOrThrow()
    }
}

private const val SERVER_A = "server-a"
private const val SERVER_B = "server-b"

/** Settings › Sign In a TV: the port of the Apple QuickConnectApprovalTests. */
@OptIn(ExperimentalCoroutinesApi::class)
class QuickConnectApprovalTest {
    private val state get() = model.state.value
    private val client = StubApprovalClient()
    private val model = QuickConnectApproval(client)

    @Test
    fun `the row is hidden while the server is being asked`() {
        assertEquals(QuickConnectAvailability.CHECKING, state.availability)
        assertFalse(state.showsRow)
    }

    @Test
    fun `the row is hidden when Quick Connect is off`() =
        runTest {
            client.enabled = false
            model.refreshAvailability(SERVER_A)
            assertEquals(QuickConnectAvailability.UNAVAILABLE, state.availability)
            assertFalse(state.showsRow)
        }

    @Test
    fun `the row is shown when Quick Connect is on`() =
        runTest {
            model.refreshAvailability(SERVER_A)
            assertEquals(QuickConnectAvailability.AVAILABLE, state.availability)
            assertTrue(state.showsRow)
        }

    @Test
    fun `a new check (server switch) hides the row until the server answers`() =
        runTest {
            model.refreshAvailability(SERVER_A)
            assertTrue(state.showsRow)

            val gate = CompletableDeferred<Unit>()
            client.enabledGate = gate
            client.enabled = false
            launch { model.refreshAvailability(SERVER_B) }
            runCurrent()
            assertFalse(state.showsRow)

            gate.complete(Unit)
            runCurrent()
            assertEquals(QuickConnectAvailability.UNAVAILABLE, state.availability)
        }

    @Test
    fun `re-checking the same server keeps the row while it asks`() =
        runTest {
            model.refreshAvailability(SERVER_A)

            val gate = CompletableDeferred<Unit>()
            client.enabledGate = gate
            launch { model.refreshAvailability(SERVER_A) }
            runCurrent()
            assertTrue(state.showsRow)
            gate.complete(Unit)
        }

    @Test
    fun `approve is enabled only with all six digits`() {
        assertFalse(state.canApprove)
        model.setCode("48291")
        assertFalse(state.canApprove)
        model.setCode("482917")
        assertTrue(state.canApprove)
    }

    @Test
    fun `the code keeps digits only and at most six`() {
        model.setCode("48 29-17 99")
        assertEquals("482917", state.code)
        model.setCode("abc")
        assertEquals("", state.code)
        // Non-ASCII digits (Arabic-Indic, fullwidth) are not Jellyfin code digits.
        model.setCode("٤٨２")
        assertEquals("", state.code)
    }

    @Test
    fun `approving sends the code and reports the TV signed in`() =
        runTest {
            model.setCode("482917")
            model.approve()
            assertEquals(listOf("482917"), client.authorizedCodes)
            assertEquals(QuickConnectPhase.Approved, state.phase)
        }

    @Test
    fun `while approving the button is off and a second tap sends nothing`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            client.gate = gate
            model.setCode("482917")
            launch { model.approve() }
            runCurrent()
            assertEquals(QuickConnectPhase.Approving, state.phase)
            assertFalse(state.canApprove)
            model.approve()
            gate.complete(Unit)
            runCurrent()
            assertEquals(listOf("482917"), client.authorizedCodes)
            assertEquals(QuickConnectPhase.Approved, state.phase)
        }

    @Test
    fun `a false answer reads as an unknown code`() =
        runTest {
            client.answer = Result.success(false)
            model.setCode("482917")
            model.approve()
            assertEquals(QuickConnectPhase.Failed(QuickConnectApproval.NOT_FOUND_MESSAGE), state.phase)
        }

    @Test
    fun `an unknown or expired code says so`() =
        runTest {
            client.answer = Result.failure(JellyfinError.HttpError(404))
            model.setCode("000000")
            model.approve()
            assertEquals(QuickConnectPhase.Failed("Code not found or expired"), state.phase)
        }

    @Test
    fun `an incomplete code is never sent`() =
        runTest {
            model.setCode("4829")
            model.approve()
            assertTrue(client.authorizedCodes.isEmpty())
            assertEquals(QuickConnectPhase.Entering, state.phase)
        }

    @Test
    fun `editing the code clears the last result`() =
        runTest {
            client.answer = Result.failure(JellyfinError.HttpError(404))
            model.setCode("000000")
            model.approve()
            model.setCode("00000")
            assertEquals(QuickConnectPhase.Entering, state.phase)
        }

    @Test
    fun `the sheet is closed until opened, and each opening is a clean screen`() =
        runTest {
            assertFalse(state.isOpen)
            model.open()
            model.setCode("482917")
            model.approve()
            model.close()
            assertFalse(state.isOpen)
            model.open()
            assertTrue(state.isOpen)
            assertEquals("", state.code)
            assertEquals(QuickConnectPhase.Entering, state.phase)
        }

    @Test
    fun `the open sheet and the typed code stay put until closed`() {
        model.open()
        model.setCode("123")
        // Nothing but close() hides it: no availability check, no edit.
        model.setCode("1234")
        assertTrue(state.isOpen)
        assertEquals("1234", state.code)
    }

    @Test
    fun `an answer that arrives after the sheet was closed and reopened is dropped`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            client.gate = gate
            model.setCode("482917")
            launch { model.approve() }
            runCurrent()
            model.close()
            model.open()
            gate.complete(Unit)
            runCurrent()
            assertEquals(QuickConnectPhase.Entering, state.phase)
        }

    // MARK: - messages

    @Test
    fun `400 404 and 500 all read as an unknown or used code`() {
        for (status in listOf(400, 404, 500)) {
            assertEquals(
                QuickConnectApproval.NOT_FOUND_MESSAGE,
                QuickConnectApproval.message(JellyfinError.HttpError(status)),
            )
        }
    }

    @Test
    fun `a refused approval says Quick Connect may be off, not wrong password`() {
        assertEquals(
            "The server refused the approval. Quick Connect may be turned off.",
            QuickConnectApproval.message(JellyfinError.InvalidCredentials),
        )
    }

    @Test
    fun `a network failure uses the shared sign-in copy`() {
        assertEquals(
            SignInMessages.UNREACHABLE,
            QuickConnectApproval.message(JellyfinError.NetworkError(UnknownHostException("host"))),
        )
    }

    @Test
    fun `anything else falls back to the client's own message`() {
        assertEquals(
            JellyfinError.DecodingError.userMessage,
            QuickConnectApproval.message(JellyfinError.DecodingError),
        )
        assertEquals(
            "Something went wrong. Please try again.",
            QuickConnectApproval.message(IllegalStateException("boom")),
        )
    }
}
