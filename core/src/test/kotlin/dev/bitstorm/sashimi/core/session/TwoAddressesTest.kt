package dev.bitstorm.sashimi.core.session

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.quickconnect.JellyfinQuickConnectSignInService
import dev.bitstorm.sashimi.core.quickconnect.QuickConnectSignIn
import dev.bitstorm.sashimi.core.quickconnect.QuickConnectSignInPhase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.EmptyCoroutineContext

private const val HOME = "http://home.local"
private const val AWAY = "http://away.example.com"

/**
 * One Jellyfin, whatever address it is asked at. As the real one, signing in ends the
 * session the same user had with the same device id.
 */
private class PretendJellyfin : Interceptor {
    private class Session(
        val user: String,
        val deviceId: String,
    )

    private val sessions = ConcurrentHashMap<String, Session>()
    private val count = AtomicInteger()

    /** "host token" of every session ended by hand. */
    val ended: MutableList<String> = Collections.synchronizedList(mutableListOf())

    /** When set, the only device the account may be used from. */
    @Volatile var allowedDevice: String? = null

    /** As servers before 10.9: no session is ended, and the same user and device get the same token. */
    @Volatile var isOld = false

    @Volatile private var codeFrom: String? = null

    /** Sign-ins with a wrong password. */
    val wrongPasswords = AtomicInteger()

    /** Hosts that can't be reached. */
    @Volatile var unreachable = emptySet<String>()

    fun forgetEverybody() = sessions.clear()

    val live: Set<String> get() = sessions.keys.toSet()

    private fun Request.said(name: String) = Regex("\\b$name=\"([^\"]*)\"").find(header("Authorization").orEmpty())?.groupValues?.get(1)

    private fun signIn(request: Request): Pair<Int, String> {
        val deviceId = request.said("DeviceId")!!
        val body = Buffer().also { request.body?.writeTo(it) }.readUtf8()
        if ("wrong" in body) {
            wrongPasswords.incrementAndGet()
            return 401 to "Error processing request."
        }
        if (allowedDevice.let { it != null && it != deviceId }) return 403 to "Error processing request."
        if (isOld) sessions.entries.firstOrNull { it.value.deviceId == deviceId }?.let { return answer(it.key) }
        sessions.entries.removeIf { it.value.user == USER && it.value.deviceId == deviceId }
        val token = "token-${count.incrementAndGet()}"
        sessions[token] = Session(USER, deviceId)
        return answer(token)
    }

    private fun answer(token: String): Pair<Int, String> = 200 to """{"User":{"Id":"$USER","Name":"Alice"},"AccessToken":"$token"}"""

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.url.host in unreachable) throw IOException("no connection")
        val token = request.said("Token")
        val (status, body) =
            when (request.url.encodedPath) {
                "/Users/AuthenticateByName", "/Users/AuthenticateWithQuickConnect" -> signIn(request)
                "/QuickConnect/Initiate" -> {
                    codeFrom = request.said("DeviceId")
                    200 to """{"Secret":"secret","Code":"482917"}"""
                }
                "/QuickConnect/Connect" -> {
                    // An account that may not use the device can't approve its code. Nobody tells the device.
                    val isApproved = allowedDevice.let { it == null || it == codeFrom }
                    200 to """{"Secret":"secret","Code":"482917","Authenticated":$isApproved}"""
                }
                "/System/Info/Public" -> 200 to """{"ServerName":"Maple"}"""
                "/Sessions/Logout" -> {
                    ended += "${request.url.host} $token"
                    if (sessions.remove(token.orEmpty()) != null) 204 to "" else 401 to ""
                }
                else -> if (token in sessions.keys) 200 to """{"Id":"film","Name":"Film","Type":"Movie"}""" else 401 to ""
            }
        return Response
            .Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(status)
            .message("stub")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()
    }

    companion object {
        const val USER = "user-alice"
    }
}

/** The same account at the same server, saved once for each address: each entry has a session of its own (#384). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TwoAddressesTest {
    private val jellyfin = PretendJellyfin()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val client = client()
    private val tokens = mutableMapOf<String, String>()

    /** Called after each write that is on disk. */
    private var onWrite: () -> Unit = {}

    private val tokenStore = storeOf(tokens)

    private fun client() = JellyfinClient(deviceId = "install", httpClient = OkHttpClient.Builder().addInterceptor(jellyfin).build())

    private fun storeOf(held: MutableMap<String, String>) =
        object : TokenStore {
            override fun get(key: String) = held[key]

            override fun keys() = held.keys.toSet()

            override fun save(
                value: String,
                key: String,
            ) = saveAll(mapOf(key to value))

            override fun saveAll(values: Map<String, String>): Boolean {
                held += values
                onWrite()
                return true
            }

            override fun delete(key: String) {
                deleteAll(setOf(key))
            }

            override fun deleteAll(keys: Set<String>): Boolean {
                held.keys -= keys
                onWrite()
                return true
            }
        }

    /** The app's own list of servers, in its file. */
    private val servers =
        object : ServerStore {
            private val saved = PrefsServerStore(context)

            override fun loadServers() = saved.loadServers()

            override fun getActiveServerId() = saved.getActiveServerId()

            override fun saveServers(servers: List<ServerConfig>) {
                saved.saveServers(servers)
                onWrite()
            }

            override fun setActiveServerId(id: String?) {
                saved.setActiveServerId(id)
                onWrite()
            }
        }

    private var now = 0L
    private val session = SessionManager(client, servers, tokenStore, scope, EmptyCoroutineContext, nowMillis = { now })

    @After
    fun tearDown() = scope.cancel()

    private suspend fun withPassword(url: String) = session.login(url, "alice", "pw")

    private suspend fun withQuickConnect(url: String) {
        val signIn = QuickConnectSignIn(JellyfinQuickConnectSignInService(client, session), scope, pollIntervalMillis = 1)
        signIn.start(url)
        // A code that is never approved is asked about for ever.
        val over =
            withTimeout(10_000) {
                signIn.phase.first { it is QuickConnectSignInPhase.SignedIn || it is QuickConnectSignInPhase.Failed }
            }
        assertEquals(QuickConnectSignInPhase.SignedIn, over)
    }

    private val signIns = listOf(::withPassword, ::withQuickConnect)

    /** Everything the sign-ins started has ended. */
    private suspend fun settle() =
        withTimeout(10_000) {
            while (true) {
                (
                    scope.coroutineContext.job.children
                        .firstOrNull() ?: break
                ).join()
            }
        }

    private suspend fun assertSignedIn(url: String) {
        val entry = session.servers.value.single { it.url == url }
        val credential = session.credentialFor(entry.id)
        assertNotNull(url, credential)
        assertEquals("Film", client.forServer(url, credential!!, entry.userId).getItem("film").name)
    }

    @Test
    fun `signing in at one address leaves the other signed in`() =
        runBlocking {
            for (first in signIns) {
                for (second in signIns) {
                    session.servers.value.forEach { session.removeServer(it.id) }
                    first(HOME)
                    second(AWAY)
                    settle()
                    assertSignedIn(HOME)
                    assertSignedIn(AWAY)

                    session.logout(LogoutReason.SESSION_EXPIRED)
                    second(AWAY)
                    settle()
                    assertSignedIn(HOME)
                    assertSignedIn(AWAY)
                }
            }
        }

    @Test
    fun `signing in again ends that entry's old session only, at its own address`() =
        runBlocking {
            withPassword(HOME)
            withPassword(AWAY)
            withPassword(HOME)
            settle()
            assertEquals(listOf("home.local token-1"), jellyfin.ended)
            assertEquals(setOf("token-2", "token-3"), jellyfin.live)
            assertSignedIn(HOME)
            assertSignedIn(AWAY)
        }

    @Test
    fun `an account that needs the install's id signs in again and again, on any server version`() =
        runBlocking {
            jellyfin.allowedDevice = "install"
            for (isOld in listOf(false, true)) {
                jellyfin.isOld = isOld
                session.servers.value.forEach { session.removeServer(it.id) }
                settle()
                withPassword(HOME)
                assertSignedIn(HOME)
                // Already signed in, and once more after the session was lost.
                runCatching { withPassword(HOME) }
                settle()
                assertSignedIn(HOME)
                session.logout(LogoutReason.SESSION_EXPIRED)
                withPassword(HOME)
                settle()
                assertSignedIn(HOME)
            }
            jellyfin.wrongPasswords.set(0)
            assertTrue(runCatching { session.login(AWAY, "alice", "wrong") }.isFailure)
            assertEquals("never sent twice", 1, jellyfin.wrongPasswords.get())
        }

    @Test
    fun `an account that needs the install's id signs in with its second code`() =
        runBlocking {
            jellyfin.allowedDevice = "install"
            val service = JellyfinQuickConnectSignInService(client, session)
            assertFalse(service.isApproved(HOME, service.initiate(HOME)))
            service.onCodeShown(true)
            now += 30_000
            service.onCodeShown(false)
            withQuickConnect(HOME)
            assertSignedIn(HOME)
        }

    @Test
    fun `adding the server you are signed in to asks it whether you still are`() =
        runBlocking {
            withPassword(HOME)
            assertTrue(runCatching { withPassword(HOME) }.exceptionOrNull() is SessionError.DuplicateServer)
            settle()
            assertSignedIn(HOME)
            jellyfin.forgetEverybody()
            withPassword(HOME)
            settle()
            assertSignedIn(HOME)
        }

    @Test
    fun `an old session that can't be ended doesn't stop a sign-in`() =
        runBlocking {
            val old = ServerConfig("old", "Maple", HOME, "Alice", PretendJellyfin.USER)
            tokens["accessToken.old"] = "gone"
            servers.saveServers(listOf(old))
            session.restoreSession()
            withPassword(AWAY)
            settle()
            jellyfin.unreachable = setOf("home.local")
            session.removeServer("old")
            settle()
            assertSignedIn(AWAY)
        }

    @Test
    fun `the device ids are only where the tokens are`() =
        runBlocking {
            withPassword(HOME)
            withQuickConnect(AWAY)
            settle()
            val ids = tokens.filterKeys { it.startsWith("deviceId.") }.values
            assertEquals("one for each", 2, ids.toSet().size)
            assertFalse("install" in ids)
            val list = context.getSharedPreferences("sashimi_servers", Context.MODE_PRIVATE).all.toString()
            assertTrue(ids.none { it in list })
        }

    private class Kill(
        val tokens: Map<String, String>,
        val servers: List<ServerConfig>,
        val active: String?,
        val live: Set<String>,
    )

    @Test
    fun `killed after any write, every saved entry is signed in at the next start, and nothing else is kept`() =
        runBlocking {
            val kills = mutableListOf<Kill>()
            onWrite = { kills += Kill(tokens.toMap(), servers.loadServers(), servers.getActiveServerId(), jellyfin.live) }
            withPassword(HOME)
            withQuickConnect(AWAY)
            withPassword(HOME)
            settle()
            assertTrue("${kills.size}", kills.size >= 8)
            onWrite = {}

            for ((n, kill) in kills.withIndex()) {
                val left = kill.tokens.toMutableMap()
                val store =
                    object : ServerStore {
                        override fun loadServers() = kill.servers

                        override fun saveServers(servers: List<ServerConfig>) = Unit

                        override fun getActiveServerId() = kill.active

                        override fun setActiveServerId(id: String?) = Unit
                    }
                val next = SessionManager(client(), store, storeOf(left), scope, EmptyCoroutineContext)
                next.restoreSession()
                assertEquals("$n", kill.servers.isNotEmpty(), next.isAuthenticated.value)
                for (entry in kill.servers) assertTrue("$n", next.credentialFor(entry.id)?.token in kill.live)
                if (kill.servers.isNotEmpty()) {
                    assertEquals("$n", kill.servers.map { it.id }.toSet(), left.keys.map { it.substringAfter(".") }.toSet())
                }
            }
        }
}
