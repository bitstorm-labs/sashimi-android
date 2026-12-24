package dev.bitstorm.sashimi.core.session

import dev.bitstorm.sashimi.core.model.AuthenticationResult
import dev.bitstorm.sashimi.core.model.PublicSystemInfo
import dev.bitstorm.sashimi.core.model.UserDto
import dev.bitstorm.sashimi.core.network.Credential
import dev.bitstorm.sashimi.core.network.JellyfinAuthGateway
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

/** In-memory [ServerStore]. */
private open class FakeServerStore : ServerStore {
    var servers: MutableList<ServerConfig> = mutableListOf()
    var activeId: String? = null

    override fun loadServers(): List<ServerConfig> = servers.toList()

    override fun saveServers(servers: List<ServerConfig>) {
        this.servers = servers.toMutableList()
    }

    override fun getActiveServerId(): String? = activeId

    override fun setActiveServerId(id: String?) {
        activeId = id
    }
}

/** In-memory [TokenStore]. [saveSucceeds] toggles the Keychain-write-failed path. */
private class FakeTokenStore : TokenStore {
    val tokens = mutableMapOf<String, String>()
    var saveSucceeds = true

    /** Thrown by a write when set: the real store's keys can be lost under it. */
    var writeFailure: Exception? = null

    override fun get(key: String): String? = tokens[key]

    override fun save(
        value: String,
        key: String,
    ): Boolean {
        writeFailure?.let { throw it }
        if (!saveSucceeds) return false
        tokens[key] = value
        return true
    }

    override fun delete(key: String) {
        writeFailure?.let { throw it }
        tokens.remove(key)
    }
}

/** Fake gateway: records configure() calls and returns a scripted auth result. */
private class FakeGateway : JellyfinAuthGateway {
    override val installId = "install"
    override var currentServerUrl: String? = null
    override var sessionExpiredHandler: ((serverUrl: String, refusedToken: String?) -> Unit)? = null

    var authUserId = "user-1"
    var authUserName = "Alice"
    var authToken = "token-abc"
    var clearCredentialsCalls = 0
    val currentToken: String? get() = currentCredential?.token
    var currentCredential: Credential? = null

    /** When set, the answer to a sign-in waits on it. */
    var authGate: CompletableDeferred<Unit>? = null

    var authCalls = 0

    /** Every server signed in to, or tried. */
    val signInUrls = mutableListOf<String>()

    /** Thrown by [authenticate] when set: a wrong password or an unreachable server. */
    var authFailure: Exception? = null

    override fun configure(
        serverUrl: String,
        credential: Credential?,
        userId: String?,
    ) {
        currentServerUrl = serverUrl
        currentCredential = credential
    }

    override fun clearCredentials() {
        clearCredentialsCalls++
        currentServerUrl = null
        currentCredential = null
    }

    /** The answers are this fake's own; what matters is that [configure] is never part of it. */
    override fun forSignIn(
        serverUrl: String,
        deviceId: String,
    ): JellyfinAuthGateway {
        signInUrls += serverUrl
        return this
    }

    override suspend fun endSession(
        serverUrl: String,
        credential: Credential,
    ) = Unit

    override suspend fun authenticate(
        username: String,
        password: String,
    ): AuthenticationResult {
        authCalls++
        // As set when the request went out: a test may script the next one before this is answered.
        val gate = authGate
        val failure = authFailure
        val answer =
            AuthenticationResult(
                user = UserDto(id = authUserId, name = authUserName),
                accessToken = authToken,
                serverId = "srv-1",
            )
        gate?.await()
        failure?.let { throw it }
        return answer
    }

    override suspend fun authenticateWithQuickConnect(secret: String): AuthenticationResult = authenticate("", "")

    override suspend fun getPublicSystemInfo(): PublicSystemInfo = PublicSystemInfo(serverName = "Test Server")
}

@OptIn(ExperimentalCoroutinesApi::class)
class SessionManagerTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)

    private fun manager(
        gateway: FakeGateway = FakeGateway(),
        serverStore: FakeServerStore = FakeServerStore(),
        tokenStore: FakeTokenStore = FakeTokenStore(),
        onAccountGone: (JellyfinAccount, Boolean) -> Unit = { _, _ -> },
        main: CoroutineContext = EmptyCoroutineContext,
        onAccount: (JellyfinAccount?) -> Unit = {},
    ): Triple<SessionManager, FakeGateway, Pair<FakeServerStore, FakeTokenStore>> {
        var counter = 0
        val sm =
            SessionManager(
                gateway = gateway,
                serverStore = serverStore,
                tokenStore = tokenStore,
                scope = scope,
                main = main,
                idGenerator = { "id-${counter++}" },
                onAccount = onAccount,
                onAccountGone = onAccountGone,
            )
        return Triple(sm, gateway, serverStore to tokenStore)
    }

    @Test
    fun `isRestoring starts true so a signed-in user never sees the sign-in screen`() =
        runTest {
            val (sm, _, _) = manager()
            // Before any restore: not authenticated, but that must NOT be read as
            // "signed out" -- that conflation is what flashed Connect to Server
            // on every cold launch.
            assertTrue(sm.isRestoring.value)
            assertFalse(sm.isAuthenticated.value)
        }

    @Test
    fun `isRestoring clears even when there is no saved session to restore`() =
        runTest {
            val (sm, _, _) = manager()
            sm.restoreSession()
            // restoreSession early-returns when there is no server or no token,
            // so the flag has to be cleared in a finally or the splash is
            // permanent for a genuinely signed-out user.
            assertFalse(sm.isRestoring.value)
            assertFalse(sm.isAuthenticated.value)
        }

    @Test
    fun `isRestoring clears after a successful restore`() =
        runTest {
            val (sm, _, _) = manager()
            sm.login("https://media.example.com", "alice", "pw")
            sm.restoreSession()

            assertFalse(sm.isRestoring.value)
            assertTrue(sm.isAuthenticated.value)
        }

    @Test
    fun `login adds server and authenticates`() =
        runTest {
            val (sm, _, stores) = manager()
            sm.login("https://media.example.com", "alice", "pw")

            assertTrue(sm.isAuthenticated.value)
            assertEquals(1, sm.servers.value.size)
            assertEquals(
                "Test Server",
                sm.servers.value
                    .first()
                    .name,
            )
            assertNotNull(stores.second.get("accessToken.id-0"))
            assertEquals("id-0", sm.activeServerId.value)
        }

    @Test
    fun `login recovers a saved-but-tokenless server instead of erroring duplicate`() =
        runTest {
            // Seed a server that survived a session expiry: entry kept, token gone.
            val serverStore = FakeServerStore()
            val existing =
                ServerConfig(
                    id = "existing-1",
                    name = "Test Server",
                    url = "https://media.example.com",
                    username = "Alice",
                    userId = "user-1",
                )
            serverStore.servers = mutableListOf(existing)
            serverStore.activeId = "existing-1"
            val tokenStore = FakeTokenStore() // no token for existing-1

            val (sm, _, _) = manager(serverStore = serverStore, tokenStore = tokenStore)
            // Startup loads the saved (tokenless) entry into the live state.
            sm.restoreSession()

            // Same URL + same userId as the saved entry → recover, not duplicate.
            sm.login("https://media.example.com", "alice", "pw")

            assertTrue(sm.isAuthenticated.value)
            assertEquals(1, sm.servers.value.size)
            assertEquals("existing-1", sm.activeServerId.value)
            assertEquals("token-abc", tokenStore.get("accessToken.existing-1"))
        }

    @Test
    fun `login throws duplicate when there is a live session for that server`() =
        runTest {
            val (sm, _, _) = manager()
            sm.login("https://media.example.com", "alice", "pw")

            // Second login to the same server with a live session → duplicate.
            val ex = runCatching { sm.login("https://media.example.com", "alice", "pw") }.exceptionOrNull()
            assertTrue(ex is SessionError.DuplicateServer)
            assertTrue(sm.isAuthenticated.value)
            assertEquals(1, sm.servers.value.size)
        }

    @Test
    fun `adding the server you are signed in to keeps you signed in, on the token it just issued`() =
        runTest {
            val signIns: List<suspend (SessionManager) -> Unit> =
                listOf(
                    { it.login("https://media.example.com", "alice", "pw") },
                    { it.loginWithQuickConnect("https://media.example.com", "secret") },
                )
            for (again in signIns) {
                val (sm, gateway, stores) = manager()
                sm.login("https://media.example.com", "alice", "pw")
                val key = "accessToken.${sm.activeServerId.value}"

                // The server issues a new token and revokes the old one.
                gateway.authToken = "token-new"
                val ex = runCatching { again(sm) }.exceptionOrNull()

                assertTrue(ex is SessionError.DuplicateServer)
                assertEquals("token-new", stores.second.get(key))
                assertEquals("token-new", gateway.currentToken)
                assertTrue(sm.isAuthenticated.value)
            }
        }

    @Test
    fun `while a sign-in is under way the live session keeps its server and token`() =
        runTest {
            val (sm, gateway, _) = twoServers(mapOf("a" to "tok-a"))
            sm.restoreSession()
            val answer = CompletableDeferred<Unit>()
            gateway.authGate = answer
            val attempt = launch { sm.login("https://candidate.example.com", "carol", "pw") }
            runCurrent()

            assertEquals(listOf("https://candidate.example.com"), gateway.signInUrls)
            assertEquals("https://a.example.com", gateway.currentServerUrl)
            assertEquals("tok-a", gateway.currentToken)

            answer.complete(Unit)
            attempt.join()
            assertEquals("https://candidate.example.com", gateway.currentServerUrl)
        }

    @Test
    fun `backing out as the server issues a new token keeps the new one, and stays signed in`() =
        runTest {
            val (sm, gateway, stores) = manager()
            sm.login("https://media.example.com", "alice", "pw")
            val key = "accessToken.${sm.activeServerId.value}"
            val answer = CompletableDeferred<Unit>()
            gateway.authGate = answer
            gateway.authToken = "token-new"
            val attempt = launch { sm.login("https://media.example.com", "alice", "pw") }
            runCurrent()

            attempt.cancel()
            answer.complete(Unit)
            attempt.join()

            assertTrue(attempt.isCancelled)
            assertEquals("token-new", stores.second.get(key))
            assertEquals("token-new", gateway.currentToken)
            assertTrue(sm.isAuthenticated.value)
        }

    @Test
    fun `a retry asks only once the cancelled attempt before it is over, so the last token saved is the live one`() =
        runTest {
            val (sm, gateway, stores) = manager()
            sm.login("https://media.example.com", "alice", "pw")
            val key = "accessToken.${sm.activeServerId.value}"
            val late = CompletableDeferred<Unit>()
            gateway.authGate = late
            gateway.authToken = "token-first"
            val first = launch { sm.login("https://media.example.com", "alice", "pw") }
            runCurrent()
            first.cancel()
            gateway.authGate = null
            gateway.authToken = "token-retry"
            val asked = gateway.authCalls
            val retry = launch { runCatching { sm.login("https://media.example.com", "alice", "pw") } }
            runCurrent()
            val askedMeanwhile = gateway.authCalls
            // Answered before anything is asserted: the first can't be cancelled, so a failure here would wait for it.
            late.complete(Unit)
            retry.join()
            // The server revokes in the order it gets to them, which is not always the order they were sent.
            assertEquals("the retry waits", asked, askedMeanwhile)
            assertEquals("token-retry", stores.second.get(key))
            assertEquals("token-retry", gateway.currentToken)
        }

    @Test
    fun `a retry cancelled while it waits never asks`() =
        runTest {
            val (sm, gateway, _) = manager()
            val late = CompletableDeferred<Unit>()
            gateway.authGate = late
            val first = launch { runCatching { sm.login("https://media.example.com", "alice", "pw") } }
            runCurrent()
            val retry = launch { sm.login("https://media.example.com", "alice", "pw") }
            runCurrent()
            retry.cancel()
            late.complete(Unit)
            first.join()
            retry.join()
            assertEquals(1, gateway.authCalls)
        }

    @Test
    fun `an attempt that fails after it was cancelled ends as cancelled, not with an error to show`() =
        runTest {
            val (sm, gateway, _) = manager()
            val late = CompletableDeferred<Unit>()
            gateway.authGate = late
            gateway.authFailure = IllegalStateException("wrong password")
            var ending: Throwable? = null
            val attempt =
                launch {
                    try {
                        sm.login("https://media.example.com", "alice", "wrong")
                    } catch (e: Throwable) {
                        ending = e
                        throw e
                    }
                }
            runCurrent()
            attempt.cancel()
            late.complete(Unit)
            attempt.join()
            assertTrue("$ending", ending is CancellationException)
        }

    /** The server the shared client points at, noted each time the active server changes. */
    private fun TestScope.urlsAsActiveServerChanges(
        sm: SessionManager,
        gateway: FakeGateway,
    ): List<Pair<String?, String?>> {
        val seen = mutableListOf<Pair<String?, String?>>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            sm.activeServerId.drop(1).collect { seen += it to gateway.currentServerUrl }
        }
        return seen
    }

    @Test
    fun `whoever hears the active server changed can already ask the new one`() =
        runTest {
            val (sm, gateway, _) = twoServers(mapOf("a" to "tok-a", "b" to "tok-b"))
            sm.restoreSession()
            val seen = urlsAsActiveServerChanges(sm, gateway)

            sm.switchServer("b")
            sm.login("https://new.example.com", "carol", "pw")
            gateway.authUserId = "user-a"
            sm.login("https://a.example.com", "alice", "pw") // saved, and not the active one
            sm.removeServer("a")

            assertEquals(
                listOf(
                    "b" to "https://b.example.com",
                    "id-0" to "https://new.example.com",
                    "a" to "https://a.example.com",
                    "b" to "https://b.example.com",
                ),
                seen,
            )
        }

    @Test
    fun `a restored session is announced once the client is ready for it`() =
        runTest {
            val (sm, gateway, _) = twoServers(mapOf("b" to "tok-b"))
            val seen = urlsAsActiveServerChanges(sm, gateway)
            sm.restoreSession()
            assertEquals(listOf("b" to "https://b.example.com"), seen)
        }

    @Test
    fun `backing out of adding a new server adds nothing`() =
        runTest {
            val (sm, gateway, stores) = twoServers(mapOf("a" to "tok-a"))
            sm.restoreSession()
            val answer = CompletableDeferred<Unit>()
            gateway.authGate = answer
            val attempt = launch { sm.login("https://candidate.example.com", "carol", "pw") }
            runCurrent()

            attempt.cancel()
            answer.complete(Unit)
            attempt.join()

            assertEquals(listOf("a", "b"), sm.servers.value.map { it.id })
            assertEquals("a", sm.activeServerId.value)
            assertEquals(setOf("accessToken.a"), stores.second.tokens.keys)
            assertEquals("tok-a", gateway.currentToken)
        }

    @Test
    fun `login fails visibly when token store rejects the write`() =
        runTest {
            val tokenStore = FakeTokenStore().apply { saveSucceeds = false }
            val gateway = FakeGateway()
            val (sm, _, _) = manager(gateway = gateway, tokenStore = tokenStore)

            val ex = runCatching { sm.login("https://media.example.com", "alice", "pw") }.exceptionOrNull()
            assertTrue(ex is SessionError.CredentialStorageFailed)
            assertFalse(sm.isAuthenticated.value)
            assertEquals(0, sm.servers.value.size)
            assertNull(gateway.currentToken)
        }

    @Test
    fun `a token store that throws fails the sign-in too, and removing a server still removes it`() =
        runTest {
            val (sm, gateway, stores) = twoServers(mapOf("a" to "tok-a", "b" to "tok-b"))
            sm.restoreSession()
            stores.second.writeFailure = SecurityException("no key")

            val ex = runCatching { sm.login("https://new.example.com", "carol", "pw") }.exceptionOrNull()
            assertTrue("$ex", ex is SessionError.CredentialStorageFailed)
            assertEquals("tok-a", gateway.currentToken)

            sm.removeServer("a")
            assertEquals(listOf("b"), sm.servers.value.map { it.id })
            assertEquals("tok-b", gateway.currentToken)
        }

    @Test
    fun `each entry is used with the device id its token was given to, an older one with the install's`() =
        runTest {
            val (sm, gateway, stores) = twoServers(mapOf("a" to "tok-a", "b" to "tok-b"))
            stores.second.tokens["deviceId.b"] = "id-b"
            sm.restoreSession()
            assertEquals(Credential("tok-a", "install"), gateway.currentCredential)
            assertEquals(Credential("tok-b", "id-b"), sm.credentialFor("b"))

            sm.switchServer("b")
            assertEquals(Credential("tok-b", "id-b"), gateway.currentCredential)
        }

    @Test
    fun `signing in saves the device id with the token, and an expired session drops both`() =
        runTest {
            val (sm, gateway, stores) = manager()
            sm.login("https://media.example.com", "alice", "pw")
            assertEquals(mapOf("accessToken.id-0" to "token-abc", "deviceId.id-0" to "install"), stores.second.tokens)

            gateway.sessionExpiredHandler!!.invoke("https://media.example.com", "token-abc")
            assertFalse(sm.isAuthenticated.value)
            assertEquals(emptyMap<String, String>(), stores.second.tokens)
        }

    @Test
    fun `a removed server's token and device id are gone before the server is`() =
        runTest {
            val tokenStore = FakeTokenStore()
            val leftWhenSaved = mutableListOf<Pair<List<String>, Set<String>>>()
            val serverStore =
                object : FakeServerStore() {
                    override fun saveServers(servers: List<ServerConfig>) {
                        leftWhenSaved += servers.map { it.id } to tokenStore.tokens.keys.toSet()
                        super.saveServers(servers)
                    }
                }
            val (sm, _, _) = manager(serverStore = serverStore, tokenStore = tokenStore)
            sm.login("https://one.example.com", "alice", "pw")
            sm.login("https://two.example.com", "alice", "pw")
            leftWhenSaved.clear()

            sm.removeServer("id-0")
            sm.removeServer("id-1")

            assertEquals(
                listOf(
                    listOf("id-1") to setOf("accessToken.id-1", "deviceId.id-1"),
                    emptyList<String>() to emptySet(),
                ),
                leftWhenSaved,
            )
        }

    @Test
    fun `whose turn it is is told before anything shows the next account, or that nobody is signed in`() =
        runTest {
            val store = FakeServerStore()
            store.servers =
                mutableListOf(
                    ServerConfig("a", "A", "https://a.example.com", "Alice", "user-a"),
                    ServerConfig("b", "A", "https://a.example.com", "Bob", "user-b"),
                )
            store.activeId = "a"
            val tokens = FakeTokenStore()
            tokens.tokens["accessToken.a"] = "tok-a"
            tokens.tokens["accessToken.b"] = "tok-b"
            lateinit var sm: SessionManager
            val told = mutableListOf<String>()
            sm = manager(serverStore = store, tokenStore = tokens) { told += "${it?.userId}, showing ${sm.currentUser.value?.id}" }.first

            sm.restoreSession()
            sm.switchServer("b")
            sm.removeServer("b")
            assertEquals(listOf("user-a, showing null", "user-b, showing user-a", "user-a, showing user-b"), told)

            told.clear()
            sm.logout(LogoutReason.SESSION_EXPIRED)
            assertEquals(listOf("null, showing user-a"), told)
            sm.login("https://a.example.com", "alice", "pw")
            told.clear()
            sm.logout()
            assertTrue(told.first().startsWith("null, showing user"))
        }

    @Test
    fun `an account is gone once removed or signed out by hand, not when its session expires or it is saved twice`() =
        runTest {
            val store = FakeServerStore()
            store.servers =
                mutableListOf(
                    ServerConfig("a", "A", "https://a.example.com", "Alice", "user-a"),
                    ServerConfig("a2", "A", "https://A.example.com/", "Alice", "USER-A"),
                    ServerConfig("b", "A", "https://a.example.com", "Bob", "user-b"),
                    ServerConfig("c", "C", "https://c.example.com", "Cleo", "user-c"),
                )
            store.activeId = "b"
            val tokens = FakeTokenStore()
            for (id in listOf("a", "a2", "b", "c")) tokens.tokens["accessToken.$id"] = "tok-$id"
            lateinit var sm: SessionManager
            val gone = mutableListOf<String>()
            sm =
                manager(
                    serverStore = store,
                    tokenStore = tokens,
                    onAccountGone = { account, signedOut -> gone += "${account.userId} $signedOut, now ${sm.currentUser.value?.id}" },
                ).first
            sm.restoreSession()

            sm.removeServer("a2")
            assertEquals("still saved as the other entry", emptyList<String>(), gone)
            sm.removeServer("c")
            assertEquals(listOf("user-c false, now user-b"), gone)
            gone.clear()
            sm.logout()
            assertEquals(listOf("user-b true, now user-a"), gone)
            gone.clear()
            sm.logout(LogoutReason.SESSION_EXPIRED)
            assertEquals(emptyList<String>(), gone)
            sm.removeServer("a")
            assertEquals("after it expired", listOf("user-a false"), gone.map { it.substringBefore(",") })
        }

    @Test
    fun `switchServer raises reauth signal when token is missing`() =
        runTest {
            val serverStore = FakeServerStore()
            val a =
                ServerConfig("a", "A", "https://a.example.com", "Alice", "user-a")
            val b =
                ServerConfig("b", "B", "https://b.example.com", "Bob", "user-b")
            serverStore.servers = mutableListOf(a, b)
            serverStore.activeId = "a"
            val tokenStore = FakeTokenStore()
            tokenStore.tokens["accessToken.a"] = "tok-a" // b has no token

            val (sm, _, _) = manager(serverStore = serverStore, tokenStore = tokenStore)
            sm.restoreSession()
            assertEquals("a", sm.activeServerId.value)

            sm.switchServer("b")

            // No token for b → reauth prompt, active server unchanged.
            assertEquals("a", sm.activeServerId.value)
            assertNotNull(sm.reauthServer.value)
            assertEquals("b", sm.reauthServer.value?.id)
        }

    @Test
    fun `session expiry on the active server logs out but keeps the entry`() =
        runTest {
            val (sm, gateway, stores) = manager()
            sm.login("https://media.example.com", "alice", "pw")
            val id = sm.activeServerId.value!!
            assertTrue(sm.isAuthenticated.value)

            // The client fires the handler with the active server's URL on a 401.
            gateway.sessionExpiredHandler?.invoke("https://media.example.com", "token-abc")

            assertFalse(sm.isAuthenticated.value)
            // Entry kept so the user can re-authenticate; token dropped.
            assertEquals(1, sm.servers.value.size)
            assertNull(stores.second.get("accessToken.$id"))
            assertEquals(LogoutReason.SESSION_EXPIRED, sm.logoutReason.value)
        }

    @Test
    fun `an expired session ends on the main thread`() =
        runTest {
            val (sm, gateway, _) = manager(main = StandardTestDispatcher(testScheduler))
            sm.login("https://media.example.com", "alice", "pw")
            gateway.sessionExpiredHandler?.invoke("https://media.example.com", "token-abc")
            assertTrue("not on the thread of the request", sm.isAuthenticated.value)
            runCurrent()
            assertFalse(sm.isAuthenticated.value)
        }

    @Test
    fun `the old token refused while the same person signs in again signs nobody out, unless that fails`() =
        runTest {
            for (failure in listOf(null, IllegalStateException("no answer"))) {
                val (sm, gateway, _) = manager()
                sm.login("https://media.example.com", "alice", "pw")
                val answer = CompletableDeferred<Unit>()
                gateway.authGate = answer
                gateway.authToken = "token-new"
                gateway.authFailure = failure
                val again = launch { runCatching { sm.login("https://media.example.com", "alice", "pw") } }
                runCurrent()
                // The server has revoked it, and its answer with the new one is still on its way.
                gateway.sessionExpiredHandler?.invoke("https://media.example.com", "token-abc")
                runCurrent()
                answer.complete(Unit)
                again.join()
                runCurrent()
                assertEquals("$failure", failure == null, sm.isAuthenticated.value)
                assertEquals("$failure", if (failure == null) "token-new" else null, gateway.currentToken)
            }
        }

    @Test
    fun `a token refused for one account signs nobody else out on the same server`() =
        runTest {
            for (waitsForSignIn in listOf(false, true)) {
                val (sm, gateway, _) =
                    twoServers(mapOf("a" to "tok-a", "b" to "tok-b"), urls = List(2) { "https://media.example.com" })
                sm.restoreSession()
                val answer = CompletableDeferred<Unit>()
                gateway.authGate = answer
                gateway.authFailure = IllegalStateException("no answer")
                val signIn = launch { if (waitsForSignIn) runCatching { sm.login("https://other.example.com", "cy", "pw") } }
                runCurrent()
                if (waitsForSignIn) gateway.sessionExpiredHandler?.invoke("https://media.example.com", "tok-a")
                sm.switchServer("b")
                if (!waitsForSignIn) gateway.sessionExpiredHandler?.invoke("https://media.example.com", "tok-a")
                answer.complete(Unit)
                signIn.join()
                runCurrent()
                assertTrue("$waitsForSignIn", sm.isAuthenticated.value)
                assertEquals("$waitsForSignIn", "tok-b", gateway.currentToken)

                gateway.sessionExpiredHandler?.invoke("https://media.example.com", "tok-b")
                assertFalse("their own still counts", sm.isAuthenticated.value)
            }
        }

    @Test
    fun `the old token refused after the same person signed in again signs nobody out`() =
        runTest {
            val (sm, gateway, _) = manager()
            sm.login("https://media.example.com", "alice", "pw")
            gateway.authToken = "token-new"
            runCatching { sm.login("https://media.example.com", "alice", "pw") }
            gateway.sessionExpiredHandler?.invoke("https://media.example.com", "token-abc")
            assertTrue(sm.isAuthenticated.value)
            assertEquals("token-new", gateway.currentToken)
        }

    @Test
    fun `a refused session whose token can't be read any more ends too`() =
        runTest {
            val (sm, gateway, stores) = manager()
            sm.login("https://media.example.com", "alice", "pw")
            stores.second.tokens.clear()
            gateway.sessionExpiredHandler?.invoke("https://media.example.com", "token-abc")
            assertFalse(sm.isAuthenticated.value)
            assertEquals(LogoutReason.SESSION_EXPIRED, sm.logoutReason.value)
        }

    @Test
    fun `401 against a non-active server does not expire the live session`() =
        runTest {
            val (sm, gateway, _) = manager()
            sm.login("https://media.example.com", "alice", "pw")
            assertTrue(sm.isAuthenticated.value)

            // A 401 during an Add Server probe targets a DIFFERENT server URL.
            gateway.sessionExpiredHandler?.invoke("https://other.example.com", "token-abc")

            // Live session must survive.
            assertTrue(sm.isAuthenticated.value)
            assertEquals(1, sm.servers.value.size)
        }

    private fun twoServers(
        tokens: Map<String, String>,
        active: String? = "a",
        urls: List<String> = listOf("https://a.example.com", "https://b.example.com"),
    ): Triple<SessionManager, FakeGateway, Pair<FakeServerStore, FakeTokenStore>> {
        val serverStore = FakeServerStore()
        serverStore.servers =
            mutableListOf(
                ServerConfig("a", "A", urls[0], "Alice", "user-a"),
                ServerConfig("b", "B", urls[1], "Bob", "user-b"),
            )
        serverStore.activeId = active
        val tokenStore = FakeTokenStore()
        tokens.forEach { (id, token) -> tokenStore.tokens["accessToken.$id"] = token }
        return manager(serverStore = serverStore, tokenStore = tokenStore)
    }

    @Test
    fun `signing out of one of two servers keeps the other signed in`() =
        runTest {
            val (sm, gateway, stores) = twoServers(mapOf("a" to "tok-a", "b" to "tok-b"))
            sm.restoreSession()
            sm.logout()

            // "Sign out of this server?" promises only this server is affected.
            assertTrue(sm.isAuthenticated.value)
            assertEquals("b", sm.activeServerId.value)
            assertEquals("https://b.example.com", gateway.currentServerUrl)
            assertEquals("https://b.example.com", sm.serverUrl.value)
            assertEquals("user-b", sm.currentUser.value?.id)
            assertEquals(listOf("b"), sm.servers.value.map { it.id })
            assertNull(stores.second.get("accessToken.a"))
            assertEquals("b", stores.first.activeId)
        }

    @Test
    fun `signing out of the last signed-in server signs out fully`() =
        runTest {
            val (sm, _, stores) = twoServers(mapOf("a" to "tok-a"))
            sm.restoreSession()
            sm.logout()

            assertFalse(sm.isAuthenticated.value)
            assertNull("no active id left pointing at a server", sm.activeServerId.value)
            assertNull(stores.first.activeId)
            assertEquals(LogoutReason.USER_INITIATED, sm.logoutReason.value)
        }

    @Test
    fun `removing the active server switches to one that is still signed in`() =
        runTest {
            val serverStore = FakeServerStore()
            serverStore.servers =
                mutableListOf(
                    ServerConfig("a", "A", "https://a.example.com", "Alice", "user-a"),
                    ServerConfig("b", "B", "https://b.example.com", "Bob", "user-b"),
                    ServerConfig("c", "C", "https://c.example.com", "Cy", "user-c"),
                )
            serverStore.activeId = "a"
            val tokenStore = FakeTokenStore()
            tokenStore.tokens["accessToken.a"] = "tok-a"
            tokenStore.tokens["accessToken.c"] = "tok-c" // b expired earlier
            val (sm, _, _) = manager(serverStore = serverStore, tokenStore = tokenStore)
            sm.restoreSession()
            sm.removeServer("a")

            assertTrue(sm.isAuthenticated.value)
            assertEquals("c", sm.activeServerId.value)
        }

    @Test
    fun `restore falls back to another signed-in server when the active one expired`() =
        runTest {
            // A expired (token dropped, still active); B is still signed in.
            val (sm, gateway, stores) = twoServers(mapOf("b" to "tok-b"))
            sm.restoreSession()

            assertTrue(sm.isAuthenticated.value)
            assertEquals("b", sm.activeServerId.value)
            assertEquals("https://b.example.com", gateway.currentServerUrl)
            assertEquals("b", stores.first.activeId)
        }

    @Test
    fun `restore with a removed active id uses a signed-in server`() =
        runTest {
            val (sm, _, _) = twoServers(mapOf("b" to "tok-b"), active = "gone")
            sm.restoreSession()

            assertTrue(sm.isAuthenticated.value)
            assertEquals("b", sm.activeServerId.value)
        }

    @Test
    fun `a failed sign-in to another server hands the shared client back to the active session`() =
        runTest {
            val (sm, gateway, _) = twoServers(mapOf("a" to "tok-a"))
            sm.restoreSession()
            gateway.authFailure = IllegalStateException("401")

            val ex = runCatching { sm.login("https://candidate.example.com", "carol", "wrong") }.exceptionOrNull()

            assertTrue(ex is IllegalStateException)
            assertEquals("https://a.example.com", gateway.currentServerUrl)
            assertEquals("tok-a", gateway.currentToken)
            assertTrue(sm.isAuthenticated.value)
            assertEquals("a", sm.activeServerId.value)
        }

    @Test
    fun `a token store failure while adding a server keeps the active session working`() =
        runTest {
            val (sm, gateway, stores) = twoServers(mapOf("a" to "tok-a"))
            sm.restoreSession()
            stores.second.saveSucceeds = false

            val ex = runCatching { sm.login("https://candidate.example.com", "carol", "pw") }.exceptionOrNull()

            assertTrue(ex is SessionError.CredentialStorageFailed)
            assertEquals("https://a.example.com", gateway.currentServerUrl)
            assertEquals("tok-a", gateway.currentToken)
        }
}
