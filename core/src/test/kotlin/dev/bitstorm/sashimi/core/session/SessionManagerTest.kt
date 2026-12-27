package dev.bitstorm.sashimi.core.session

import dev.bitstorm.sashimi.core.model.AuthenticationResult
import dev.bitstorm.sashimi.core.model.PublicSystemInfo
import dev.bitstorm.sashimi.core.model.UserDto
import dev.bitstorm.sashimi.core.network.Credential
import dev.bitstorm.sashimi.core.network.JellyfinAuthGateway
import dev.bitstorm.sashimi.core.network.JellyfinError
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
import java.io.IOException
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

/** In-memory [ServerStore]. */
private open class FakeServerStore : ServerStore {
    var servers: MutableList<ServerConfig> = mutableListOf()
    var activeId: String? = null
    var isUnreadableKept = false

    override fun loadServers(): List<ServerConfig> = servers.toList()

    override fun hasUnreadableServers() = isUnreadableKept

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

    /** Called after each pair that is saved. */
    var onSaved: () -> Unit = {}

    override fun saveAll(values: Map<String, String>) = super.saveAll(values).also { onSaved() }

    /** The store can't be opened now. */
    var isClosed = false

    /** As the real one: what a failed write put in memory is read back until the app is closed. */
    var remembersRefused = false

    override fun get(key: String): String? = tokens[key].takeUnless { isClosed }

    override fun getAll(keys: Set<String>) = if (isClosed) null else super.getAll(keys)

    override fun keys() = tokens.keys.toSet().takeUnless { isClosed }

    override fun save(
        value: String,
        key: String,
    ): Boolean {
        writeFailure?.let { throw it }
        if (saveSucceeds || remembersRefused) tokens[key] = value
        return saveSucceeds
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
    var authServerId: String? = null
    var clearCredentialsCalls = 0
    val currentToken: String? get() = currentCredential?.token
    var currentCredential: Credential? = null

    /** When set, the answer to a sign-in waits on it. */
    var authGate: CompletableDeferred<Unit>? = null

    /** When set, the server's name waits on it. */
    var nameGate: CompletableDeferred<Unit>? = null

    /** Called once the client points at a server. */
    var onConfigure: () -> Unit = {}

    /** The account needs the install's own device id. */
    var isLimited = false

    /** Thrown to a sign-in with that one. */
    var installFailure: Exception? = null

    /** When set, the answer to a sign-in as the install waits on it. */
    var installGate: CompletableDeferred<Unit>? = null

    /** Tokens the server says it doesn't know any more. */
    val refused = mutableSetOf<String>()

    var authCalls = 0

    /** Every server signed in to, or tried. */
    val signInUrls = mutableListOf<String>()

    /** The device ids they were given. */
    val signInIds = mutableListOf<String>()

    /** Every session ended, as "address token id". */
    val ended = mutableListOf<String>()

    /** When set, ending a session waits on it. */
    var endGate: CompletableDeferred<Unit>? = null

    /** Thrown by [authenticate] when set: a wrong password or an unreachable server. */
    var authFailure: Exception? = null

    override fun configure(
        serverUrl: String,
        credential: Credential?,
        userId: String?,
    ) {
        currentServerUrl = serverUrl
        currentCredential = credential
        onConfigure()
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
        signInIds += deviceId
        return this
    }

    override suspend fun endSession(
        serverUrl: String,
        credential: Credential,
    ) {
        ended += "$serverUrl ${credential.token} ${credential.deviceId}"
        endGate?.await()
    }

    override suspend fun isRefused(
        serverUrl: String,
        credential: Credential,
    ) = credential.token in refused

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
                user = UserDto(id = authUserId, name = authUserName, serverId = authServerId),
                accessToken = authToken,
                serverId = "srv-1",
            )
        val isRefused = isLimited && signInIds.last() != installId
        val isInstall = signInIds.last() == installId
        gate?.await()
        if (isInstall) installGate?.await()
        failure?.let { throw it }
        if (isRefused) throw JellyfinError.SignInRefused
        if (isInstall) installFailure?.let { throw it }
        return answer
    }

    override suspend fun authenticateWithQuickConnect(secret: String): AuthenticationResult = authenticate("", "")

    override suspend fun getPublicSystemInfo(): PublicSystemInfo {
        nameGate?.await()
        return PublicSystemInfo(serverName = "Test Server")
    }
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
        var devices = 0
        val sm =
            SessionManager(
                gateway = gateway,
                serverStore = serverStore,
                tokenStore = tokenStore,
                scope = scope,
                main = main,
                idGenerator = { "id-${counter++}" },
                newDeviceId = { "device-${devices++}" },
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
    fun `adding the server you are signed in to changes nothing, and ends the session it was given`() =
        runTest {
            val signIns: List<suspend (SessionManager) -> Unit> =
                listOf(
                    { it.login("https://media.example.com", "alice", "pw") },
                    { it.loginWithQuickConnect("https://media.example.com", "secret", "device-1") },
                )
            for (again in signIns) {
                val (sm, gateway, stores) = manager()
                sm.login("https://media.example.com", "alice", "pw")
                val saved = stores.second.tokens.toMap()

                gateway.authToken = "token-new"
                val ex = runCatching { again(sm) }.exceptionOrNull()

                assertTrue(ex is SessionError.DuplicateServer)
                assertEquals(saved, stores.second.tokens)
                assertEquals(Credential("token-abc", "device-0"), gateway.currentCredential)
                assertEquals(listOf("https://media.example.com token-new device-1"), gateway.ended)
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

            val meanwhile = listOf(gateway.currentServerUrl, gateway.currentToken)
            // Answered before anything is asserted: a sign-in can't be cancelled, so a failure here would wait for it.
            answer.complete(Unit)
            attempt.join()

            assertEquals(listOf("https://candidate.example.com"), gateway.signInUrls)
            assertEquals(listOf("https://a.example.com", "tok-a"), meanwhile)
            assertEquals("https://candidate.example.com", gateway.currentServerUrl)
        }

    @Test
    fun `backing out as the server issues a new token keeps the old one, and ends the new`() =
        runTest {
            val (sm, gateway, stores) = twoServers(mapOf("a" to "tok-a", "b" to "tok-b"))
            sm.restoreSession()
            val answer = CompletableDeferred<Unit>()
            gateway.authGate = answer
            gateway.authUserId = "user-b"
            val attempt = launch { sm.login("https://b.example.com", "bob", "pw") }
            runCurrent()

            attempt.cancel()
            answer.complete(Unit)
            attempt.join()

            assertTrue(attempt.isCancelled)
            assertEquals(mapOf("accessToken.a" to "tok-a", "accessToken.b" to "tok-b"), stores.second.tokens)
            assertEquals("tok-a", gateway.currentToken)
            assertEquals(listOf("https://b.example.com token-abc device-0"), gateway.ended)
        }

    @Test
    fun `backing out while the server's name is asked for ends the session too`() =
        runTest {
            val (sm, gateway, stores) = manager()
            gateway.nameGate = CompletableDeferred()
            val attempt = launch { sm.login("https://media.example.com", "alice", "pw") }
            runCurrent()
            attempt.cancel()
            attempt.join()

            assertEquals(emptyList<ServerConfig>(), sm.servers.value)
            assertEquals(emptyMap<String, String>(), stores.second.tokens)
            assertEquals(listOf("https://media.example.com token-abc device-0"), gateway.ended)
        }

    @Test
    fun `signing in again to a saved server keeps what it calls itself`() =
        runTest {
            val (sm, gateway, stores) = manager()
            sm.login("https://s.example.com", "alice", "pw")
            assertNull(
                sm.servers.value
                    .single()
                    .jellyfinId,
            )
            val saved = sm.servers.value.single()

            stores.second.tokens.clear()
            gateway.authServerId = "srv-1"
            sm.login("https://s.example.com", "alice", "pw")
            assertEquals(listOf(saved.copy(jellyfinId = "srv-1")), sm.servers.value)
            assertEquals(sm.servers.value, stores.first.loadServers())

            // One that doesn't say takes nothing away.
            stores.second.tokens.clear()
            gateway.authServerId = null
            sm.login("https://s.example.com", "alice", "pw")
            assertEquals(
                "srv-1",
                sm.servers.value
                    .single()
                    .jellyfinId,
            )
        }

    @Test
    fun `signing in again to a saved server replaces its token and id, and ends the old session last, at its own address`() =
        runTest {
            val (sm, gateway, stores) = twoServers(mapOf("a" to "tok-a", "b" to "tok-b"))
            stores.second.tokens["deviceId.b"] = "id-b"
            sm.restoreSession()
            val held = CompletableDeferred<Unit>()
            gateway.endGate = held
            gateway.authUserId = "user-b"
            sm.login("https://b.example.com", "bob", "pw")

            // Nobody waits for the end of the old one, the next sign-in neither.
            assertEquals(listOf("https://b.example.com tok-b id-b"), gateway.ended)
            assertEquals(Credential("token-abc", "device-0"), gateway.currentCredential)
            assertEquals(Credential("token-abc", "device-0"), sm.credentialFor("b"))
            gateway.authUserId = "user-a"
            gateway.authToken = "token-a2"
            sm.login("https://a.example.com", "alice", "pw")
            assertEquals("https://a.example.com tok-a install", gateway.ended.last())
            assertEquals("a", sm.activeServerId.value)
            held.complete(Unit)
            assertEquals(Credential("token-a2", "device-1"), sm.credentialFor("a"))
            assertEquals(listOf("device-0", "device-1"), gateway.signInIds)
        }

    @Test
    fun `a session another entry still has is not ended, nor any when the store can't say`() =
        runTest {
            for (isClosed in listOf(false, true)) {
                // Servers before 10.9 gave one token to both.
                val (sm, gateway, stores) = twoServers(mapOf("a" to "tok-a", "b" to if (isClosed) "tok-b" else "tok-a"))
                sm.restoreSession()
                gateway.authUserId = "user-b"
                gateway.onConfigure = { stores.second.isClosed = isClosed }
                sm.login("https://b.example.com", "bob", "pw")
                assertEquals("b", sm.activeServerId.value)
                assertEquals(emptyList<String>(), gateway.ended)
            }
        }

    @Test
    fun `a session shared with another entry survives a removal and a sign-out`() =
        runTest {
            val leave: List<(SessionManager) -> Unit> = listOf({ it.removeServer("b") }, { it.logout() })
            for (leaving in leave) {
                val (sm, gateway, _) = twoServers(mapOf("a" to "tok", "b" to "tok"))
                sm.restoreSession()
                leaving(sm)
                assertEquals(emptyList<String>(), gateway.ended)
                sm.logout()
                assertEquals("the last one ends it", 1, gateway.ended.size)
            }
        }

    @Test
    fun `a second sign-in doesn't wait for the first one's old session to end`() =
        runTest {
            val (sm, gateway, _) = twoServers(mapOf("a" to "tok-a", "b" to "tok-b"))
            sm.restoreSession()
            val held = CompletableDeferred<Unit>()
            gateway.endGate = held
            gateway.authUserId = "user-b"
            sm.login("https://b.example.com", "bob", "pw")
            gateway.authUserId = "user-c"
            gateway.authToken = "token-c"
            val second = launch { sm.login("https://c.example.com", "cy", "pw") }
            runCurrent()
            val isDone = second.isCompleted
            held.complete(Unit)
            assertTrue(isDone)
            assertEquals("https://c.example.com", gateway.currentServerUrl)
            assertEquals(Credential("token-abc", "device-0"), sm.credentialFor("b"))
        }

    @Test
    fun `an account that needs the install's id signs in with it, a wrong password is tried once`() =
        runTest {
            val (sm, gateway, _) = manager()
            gateway.isLimited = true
            sm.login("https://media.example.com", "alice", "pw")
            assertEquals(listOf("device-0", "install"), gateway.signInIds)
            assertEquals(Credential("token-abc", "install"), sm.credentialFor("id-0"))

            gateway.authFailure = JellyfinError.InvalidCredentials
            gateway.authCalls = 0
            assertEquals(JellyfinError.InvalidCredentials, runCatching { sm.login("https://b.example.com", "bob", "no") }.exceptionOrNull())
            assertEquals(1, gateway.authCalls)

            gateway.authFailure = JellyfinError.SignInRefused
            gateway.authCalls = 0
            runCatching { sm.login("https://b.example.com", "bob", "pw") }
            assertEquals("refused for another reason", 2, gateway.authCalls)
        }

    @Test
    fun `when the second try is lost, the first answer is what the person is told`() =
        runTest {
            val (sm, gateway, _) = manager()
            gateway.isLimited = true
            gateway.installFailure = JellyfinError.NetworkError(IOException())
            assertEquals(
                JellyfinError.SignInRefused,
                runCatching { sm.login("https://media.example.com", "alice", "pw") }.exceptionOrNull(),
            )
            assertEquals(2, gateway.authCalls)
        }

    /** The refusal waits for the main thread, and the new session is saved in the meantime. */
    @Test
    fun `a refusal of the old token just before the new one is saved leaves the new one alone`() =
        runTest {
            val (sm, gateway, stores) = manager(main = StandardTestDispatcher(testScheduler))
            gateway.isLimited = true
            sm.login("https://media.example.com", "alice", "pw")
            val old = sm.credentialFor("id-0")!!
            gateway.refused += old.token
            gateway.sessionExpiredHandler!!.invoke("https://media.example.com", old.token)
            gateway.authToken = "newer"
            sm.login("https://media.example.com", "alice", "pw")
            runCurrent()

            assertTrue(sm.isAuthenticated.value)
            assertEquals("newer", stores.second.tokens["accessToken.id-0"])
            assertEquals("newer", gateway.currentToken)
        }

    @Test
    fun `backing out before the second try leaves it at the first`() =
        runTest {
            val (sm, gateway, _) = manager()
            gateway.isLimited = true
            val answer = CompletableDeferred<Unit>()
            gateway.authGate = answer
            val attempt = launch { sm.login("https://media.example.com", "alice", "pw") }
            runCurrent()
            attempt.cancel()
            answer.complete(Unit)
            attempt.join()
            assertEquals(1, gateway.authCalls)
        }

    /** With the install's id for both, the server ends the first session as it makes the second. */
    @Test
    fun `an entry goes on with the session that took its own's place, also when nobody wanted it`() =
        runTest {
            for (isCancelled in listOf(false, true)) {
                val (sm, gateway, _) = manager()
                gateway.isLimited = true
                sm.login("https://media.example.com", "alice", "pw")
                gateway.authToken = "token-new"
                val secondTry = CompletableDeferred<Unit>()
                gateway.installGate = secondTry
                val again = launch { runCatching { sm.login("https://media.example.com", "alice", "pw") } }
                runCurrent()
                if (isCancelled) again.cancel()
                secondTry.complete(Unit)
                again.join()
                assertEquals("$isCancelled", Credential("token-new", "install"), sm.credentialFor("id-0"))
                assertEquals("$isCancelled", Credential("token-new", "install"), gateway.currentCredential)
                assertEquals("$isCancelled", emptyList<String>(), gateway.ended)
                assertTrue(sm.isAuthenticated.value)
            }
        }

    @Test
    fun `adding the server you are signed in to lets you back in when its session is over`() =
        runTest {
            val (sm, gateway, _) = manager()
            sm.login("https://media.example.com", "alice", "pw")
            gateway.refused += "token-abc"
            gateway.authToken = "token-new"
            sm.login("https://media.example.com", "alice", "pw")
            assertEquals(Credential("token-new", "device-1"), sm.credentialFor("id-0"))
            assertEquals(Credential("token-new", "device-1"), gateway.currentCredential)
            assertEquals(1, sm.servers.value.size)
        }

    @Test
    fun `a list that can't be saved leaves the new entry its session`() =
        runTest {
            val store =
                object : FakeServerStore() {
                    override fun saveServers(servers: List<ServerConfig>) = throw IllegalStateException("disk full")
                }
            val (sm, gateway, _) = manager(serverStore = store)
            sm.login("https://media.example.com", "alice", "pw")
            assertTrue(sm.isAuthenticated.value)
            assertEquals("token-abc", gateway.currentToken)
            assertEquals(emptyList<String>(), gateway.ended)
            sm.login("https://b.example.com", "bob", "pw")
            assertEquals("also after the next one", listOf("id-0", "id-1"), sm.servers.value.map { it.id })
        }

    @Test
    fun `a sign-in and the start don't get in each other's way`() =
        runTest {
            // The start comes while the sign-in has saved its token, and its server not yet.
            val (sm, _, stores) = twoServers(mapOf("a" to "tok-a", "b" to "tok-b"))
            stores.second.onSaved = {
                stores.second.onSaved = {}
                scope.launch { sm.restoreSession() }
            }
            sm.login("https://new.example.com", "carol", "pw")
            runCurrent()
            assertEquals("nothing read later is lost", listOf("a", "b", "id-0"), stores.first.servers.map { it.id })
            assertEquals(Credential("token-abc", "device-0"), sm.credentialFor("id-0"))
            assertEquals("tok-a", sm.credentialFor("a")?.token)
            assertEquals("id-0", sm.activeServerId.value)
        }

    @Test
    fun `nothing is asked when the token has no place to go`() =
        runTest {
            val (sm, gateway, stores) = manager()
            stores.second.isClosed = true
            val ex = runCatching { sm.login("https://media.example.com", "alice", "pw") }.exceptionOrNull()
            assertTrue("$ex", ex is SessionError.CredentialStorageFailed)
            assertEquals(0, gateway.authCalls)
        }

    @Test
    fun `a write the disk refuses leaves the entry with what it had`() =
        runTest {
            val (sm, gateway, stores) = twoServers(mapOf("a" to "tok-a", "b" to "tok-b"))
            stores.second.tokens["deviceId.b"] = "id-b"
            sm.restoreSession()
            stores.second.saveSucceeds = false
            stores.second.remembersRefused = true
            gateway.authUserId = "user-b"

            val ex = runCatching { sm.login("https://b.example.com", "bob", "pw") }.exceptionOrNull()
            assertTrue("$ex", ex is SessionError.CredentialStorageFailed)
            assertEquals(Credential("tok-b", "id-b"), sm.credentialFor("b"))

            runCatching { sm.login("https://new.example.com", "carol", "pw") }
            assertEquals(setOf("accessToken.a", "accessToken.b", "deviceId.b"), stores.second.tokens.keys)
            assertEquals(
                listOf("https://b.example.com token-abc device-0", "https://new.example.com token-abc device-1"),
                gateway.ended,
            )
            assertEquals("tok-a", gateway.currentToken)
        }

    @Test
    fun `a sign-in made by an older version, beside a newer id, goes on and is put right by the next`() =
        runTest {
            val (sm, gateway, stores) = twoServers(mapOf("a" to "tok-old-app"))
            stores.second.tokens["deviceId.a"] = "id-before"
            sm.restoreSession()
            assertEquals(Credential("tok-old-app", "id-before"), gateway.currentCredential)
            sm.logout(LogoutReason.SESSION_EXPIRED)
            gateway.authUserId = "user-a"
            sm.login("https://a.example.com", "alice", "pw")
            assertEquals(Credential("token-abc", "device-0"), sm.credentialFor("a"))
        }

    @Test
    fun `the start clears what a kill left behind, and nothing else`() =
        runTest {
            val left = mapOf("accessToken.gone" to "t", "deviceId.gone" to "i")
            val kept =
                mapOf("accessToken.a" to "tok-a", "deviceId.a" to "id-a", "accessToken.b" to "tok-b", "seerr.session.gone" to "cookie")

            fun started(change: (FakeServerStore) -> Unit): suspend () -> Map<String, String> =
                {
                    val (sm, _, stores) = twoServers(emptyMap())
                    stores.second.tokens += left + kept
                    change(stores.first)
                    sm.restoreSession()
                    stores.second.tokens
                }
            assertEquals(kept, started {}())
            assertEquals("a list that is kept may want them", left + kept, started { it.isUnreadableKept = true }())
            assertEquals("no list says nothing", left + kept, started { it.servers.clear() }())
        }

    @Test
    fun `a retry doesn't wait for the attempt that was cancelled, and it doesn't matter which is answered first`() =
        runTest {
            val (sm, gateway, _) = manager()
            val late = CompletableDeferred<Unit>()
            gateway.authGate = late
            gateway.authToken = "token-first"
            val first = launch { sm.login("https://media.example.com", "alice", "pw") }
            runCurrent()
            first.cancel()
            gateway.authGate = null
            gateway.authToken = "token-retry"
            val retry = launch { sm.login("https://media.example.com", "alice", "pw") }
            runCurrent()
            val isDone = retry.isCompleted
            // Answered before anything is asserted: the first can't be cancelled, so a failure here would wait for it.
            late.complete(Unit)
            first.join()
            assertTrue(isDone)
            assertEquals(Credential("token-retry", "device-1"), gateway.currentCredential)
            assertEquals(listOf("https://media.example.com token-first device-0"), gateway.ended)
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
            assertEquals("the server's session goes too", listOf("https://candidate.example.com token-abc device-0"), gateway.ended)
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
            assertEquals(listOf("https://media.example.com token-abc device-0"), gateway.ended)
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
            assertEquals(mapOf("accessToken.id-0" to "token-abc", "deviceId.id-0" to "device-0"), stores.second.tokens)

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
    fun `a live token refused while its person signs in again ends that session, and the new one takes its place`() =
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
                gateway.sessionExpiredHandler?.invoke("https://media.example.com", "token-abc")
                runCurrent()
                answer.complete(Unit)
                again.join()
                runCurrent()
                assertEquals("$failure", failure == null, sm.isAuthenticated.value)
                assertEquals("$failure", if (failure == null) "token-new" else null, gateway.currentToken)
                assertEquals("$failure", 1, sm.servers.value.size)
            }
        }

    @Test
    fun `a token refused for one account signs nobody else out on the same server`() =
        runTest {
            val (sm, gateway, _) =
                twoServers(mapOf("a" to "tok-a", "b" to "tok-b"), urls = List(2) { "https://media.example.com" })
            sm.restoreSession()
            sm.switchServer("b")
            gateway.sessionExpiredHandler?.invoke("https://media.example.com", "tok-a")
            assertTrue(sm.isAuthenticated.value)
            assertEquals("tok-b", gateway.currentToken)

            gateway.sessionExpiredHandler?.invoke("https://media.example.com", "tok-b")
            assertFalse("their own still counts", sm.isAuthenticated.value)
        }

    @Test
    fun `the replaced token refused after its session was ended signs nobody out`() =
        runTest {
            val (sm, gateway, _) = twoServers(mapOf("a" to "tok-a", "b" to "tok-b"))
            sm.restoreSession()
            gateway.authUserId = "user-b"
            sm.login("https://b.example.com", "bob", "pw")
            assertEquals(listOf("https://b.example.com tok-b install"), gateway.ended)
            gateway.sessionExpiredHandler?.invoke("https://b.example.com", "tok-b")
            assertTrue(sm.isAuthenticated.value)
            assertEquals("token-abc", gateway.currentToken)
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
