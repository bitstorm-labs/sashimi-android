package dev.bitstorm.sashimi.core.quickconnect

import dev.bitstorm.sashimi.core.network.JellyfinError
import dev.bitstorm.sashimi.core.network.SignInFailure
import dev.bitstorm.sashimi.core.session.SessionError
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException

private const val SERVER = "http://stub.local"
private const val CODE = "482917"
private const val INTERVAL = 3_000L

/** A scripted server: each poll takes the next answer (the last one repeats), and every call is recorded. */
private class StubSignInService(
    private val answers: List<Result<Boolean>>,
) : QuickConnectSignInService {
    var enabled = true
    var initiateFailure: Exception? = null
    var signInFailure: Exception? = null

    /** When set, initiate answers only once it completes, even if the caller has gone. */
    var initiateGate: CompletableDeferred<Unit>? = null
    var initiations = 0
    var polls = 0
    val signedInSecrets = mutableListOf<String>()

    override suspend fun isEnabled(serverUrl: String) = enabled

    override suspend fun initiate(serverUrl: String): PendingQuickConnect {
        val mine = ++initiations
        initiateGate?.let { withContext(NonCancellable) { it.await() } }
        initiateFailure?.let { throw it }
        return PendingQuickConnect("device-$mine", QuickConnectRequest(secret = "secret-$mine", code = CODE))
    }

    override suspend fun isApproved(
        serverUrl: String,
        pending: PendingQuickConnect,
    ): Boolean = answers[minOf(polls++, answers.lastIndex)].getOrThrow()

    override suspend fun signIn(
        serverUrl: String,
        pending: PendingQuickConnect,
    ) {
        signedInSecrets += pending.request.secret
        signInFailure?.let { throw it }
    }
}

private val pending = Result.success(false)
private val approved = Result.success(true)

private fun failing(error: Exception) = Result.failure<Boolean>(error)

/** The port of the Apple QuickConnectTests, on virtual time. */
@OptIn(ExperimentalCoroutinesApi::class)
class QuickConnectSignInTest {
    private fun TestScope.model(service: StubSignInService) =
        QuickConnectSignIn(service, backgroundScope, pollIntervalMillis = INTERVAL, maxConsecutiveFailures = 3)

    private fun TestScope.passPolls(count: Int) {
        advanceTimeBy(INTERVAL * count)
        runCurrent()
    }

    @Test
    fun `an approved request signs in once with its secret`() =
        runTest {
            val service = StubSignInService(listOf(pending, pending, approved))
            val model = model(service)

            model.start(SERVER)
            assertEquals(QuickConnectSignInPhase.Requesting, model.phase.value)
            runCurrent()
            assertEquals(QuickConnectSignInPhase.Waiting(CODE), model.phase.value)

            passPolls(2)
            assertEquals(QuickConnectSignInPhase.Waiting(CODE), model.phase.value)
            passPolls(1)

            assertEquals(QuickConnectSignInPhase.SignedIn, model.phase.value)
            assertEquals(listOf("secret-1"), service.signedInSecrets)
            passPolls(5)
            assertEquals("nothing is asked once signed in", 3, service.polls)
        }

    @Test
    fun `an expired request stops polling, and a new code is a fresh request`() =
        runTest {
            val service = StubSignInService(listOf(pending, failing(QuickConnectError.Expired), approved))
            val model = model(service)

            model.start(SERVER)
            passPolls(2)
            assertEquals(QuickConnectSignInPhase.Expired, model.phase.value)
            passPolls(10)
            assertEquals(2, service.polls)
            assertTrue(service.signedInSecrets.isEmpty())

            model.requestNewCode()
            runCurrent()
            assertEquals(QuickConnectSignInPhase.Waiting(CODE), model.phase.value)
            passPolls(1)
            assertEquals(listOf("secret-2"), service.signedInSecrets)
        }

    @Test
    fun `cancelling stops polling and returns to the form`() =
        runTest {
            val service = StubSignInService(listOf(pending))
            val model = model(service)

            model.start(SERVER)
            passPolls(2)
            model.cancel()
            passPolls(20)

            assertEquals(QuickConnectSignInPhase.Idle, model.phase.value)
            assertEquals(2, service.polls)
        }

    @Test
    fun `a code that arrives after cancelling is neither shown nor polled`() =
        runTest {
            val service = StubSignInService(listOf(pending))
            val gate = CompletableDeferred<Unit>()
            service.initiateGate = gate
            val model = model(service)

            model.start(SERVER)
            runCurrent()
            model.cancel()
            gate.complete(Unit)
            passPolls(5)

            assertEquals(QuickConnectSignInPhase.Idle, model.phase.value)
            assertEquals(0, service.polls)
        }

    @Test
    fun `a failure that arrives after cancelling is not shown`() =
        runTest {
            val service = StubSignInService(listOf(pending))
            val gate = CompletableDeferred<Unit>()
            service.initiateGate = gate
            service.initiateFailure = JellyfinError.HttpError(500)
            val model = model(service)

            model.start(SERVER)
            runCurrent()
            model.cancel()
            gate.complete(Unit)
            runCurrent()

            assertEquals(QuickConnectSignInPhase.Idle, model.phase.value)
        }

    @Test
    fun `starting again drops the earlier request`() =
        runTest {
            val service = StubSignInService(listOf(pending, approved))
            val model = model(service)

            model.start(SERVER)
            passPolls(1)
            model.start(SERVER)
            passPolls(10)

            assertEquals(2, service.polls)
            assertEquals(listOf("secret-2"), service.signedInSecrets)
        }

    @Test
    fun `a failed poll is retried`() =
        runTest {
            val blip = failing(JellyfinError.NetworkError(SocketTimeoutException()))
            // Never three in a row, so the count has to start over after an answer.
            val service = StubSignInService(listOf(blip, blip, pending, blip, blip, approved))
            val model = model(service)

            model.start(SERVER)
            passPolls(6)

            assertEquals(QuickConnectSignInPhase.SignedIn, model.phase.value)
        }

    @Test
    fun `repeated failures give up with the reason`() =
        runTest {
            val service = StubSignInService(listOf(failing(JellyfinError.NetworkError(SocketTimeoutException()))))
            val model = model(service)

            model.start(SERVER)
            passPolls(10)

            assertEquals(3, service.polls)
            assertEquals(QuickConnectSignInPhase.Failed(QuickConnectFailure.SignIn(SignInFailure.TIMED_OUT)), model.phase.value)
        }

    @Test
    fun `a server with Quick Connect off says so and is never polled`() =
        runTest {
            val service = StubSignInService(listOf(pending))
            service.enabled = false
            service.initiateFailure = QuickConnectError.Disabled
            val model = model(service)

            assertFalse(model.isAvailable(SERVER))
            model.start(SERVER)
            passPolls(3)

            assertEquals(QuickConnectSignInPhase.Failed(QuickConnectFailure.TurnedOff), model.phase.value)
            assertEquals(0, service.polls)
        }

    @Test
    fun `a failed exchange is reported, not retried, and never blames a password`() =
        runTest {
            val service = StubSignInService(listOf(approved))
            service.signInFailure = JellyfinError.InvalidCredentials
            val model = model(service)

            model.start(SERVER)
            passPolls(5)

            assertEquals(1, service.signedInSecrets.size)
            assertEquals(QuickConnectSignInPhase.Failed(QuickConnectFailure.SignInRefused), model.phase.value)
        }

    @Test
    fun `an approval that expired before the exchange offers a new code`() =
        runTest {
            val service = StubSignInService(listOf(approved))
            service.signInFailure = QuickConnectError.Expired
            val model = model(service)

            model.start(SERVER)
            passPolls(1)

            assertEquals(QuickConnectSignInPhase.Expired, model.phase.value)
        }

    @Test
    fun `a server already added keeps its own message`() =
        runTest {
            val service = StubSignInService(listOf(approved))
            service.signInFailure = SessionError.DuplicateServer
            val model = model(service)

            model.start(SERVER)
            passPolls(1)

            assertEquals(QuickConnectSignInPhase.Failed(QuickConnectFailure.Session(SessionError.DuplicateServer)), model.phase.value)
        }

    @Test
    fun `an unknown error never puts its own text on screen`() {
        val leaky = IllegalStateException("GET $SERVER/QuickConnect/Connect?secret=abc123")
        // What the app says for these two is checked there, in ErrorWordsTest.
        assertEquals(QuickConnectFailure.Unknown, QuickConnectSignIn.failure(leaky))
        val network = JellyfinError.NetworkError(leaky)
        assertEquals(QuickConnectFailure.Server(network), QuickConnectSignIn.failure(network))
    }

    @Test
    fun `the secret is not in the request's text form`() {
        assertFalse(QuickConnectRequest(secret = "abc123", code = CODE).toString().contains("abc123"))
    }

    @Test
    fun `the code is split in two halves`() {
        assertEquals("482 917", QuickConnectSignIn.spaced(CODE))
    }
}
