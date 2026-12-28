package dev.bitstorm.sashimi.core.plugins

import dev.bitstorm.sashimi.core.badgeEn
import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.summary
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch

class ServerPluginsTest {
    /** The server is up, and doesn't say its name. */
    private val statuses = ConcurrentHashMap(mapOf("/System/Info/Public" to 200))
    private val bodies = ConcurrentHashMap<String, String>()
    private val asked = Collections.synchronizedList(mutableListOf<String>())

    /** While set, no answer leaves the server. */
    @Volatile private var gate: CountDownLatch? = null
    private var onNotAdmin = {}

    private val stub =
        Interceptor { chain ->
            val url = chain.request().url
            asked += url.encodedPath + (url.encodedQuery?.let { "?$it" } ?: "")
            gate?.await()
            val status = statuses[url.encodedPath] ?: 404
            if (status == NO_ANSWER) throw IOException("gone")
            Response
                .Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(status)
                .message("stub")
                .body((bodies[url.encodedPath] ?: "{}").toResponseBody("application/json".toMediaType()))
                .build()
        }

    private val client =
        JellyfinClient(deviceId = "test", httpClient = OkHttpClient.Builder().addInterceptor(stub).build()).also {
            it.configure(serverUrl = "http://stub.local", accessToken = "token", userId = "alice")
        }

    private val alice = PluginsAsker("attic", "alice", isAdmin = false, serverName = "Attic")
    private val admin = alice.copy(isAdmin = true)

    private fun TestScope.plugins() = ServerPlugins(client, backgroundScope) { onNotAdmin() }

    private suspend fun ServerPlugins.settled(asker: PluginsAsker) =
        answer.first { it.stateFor(asker) !is ServerPluginsState.Checking }.stateFor(asker)

    private suspend fun ServerPlugins.report(asker: PluginsAsker) = (settled(asker) as ServerPluginsState.Ready).report

    private fun hasRoutes(
        lists: Int = 200,
        continueWatching: Int = 200,
    ) {
        statuses["/SashimiLists/Owners"] = lists
        statuses["/ContinueWatching"] = continueWatching
        statuses["/VirtualChannels"] = continueWatching
    }

    private fun says(name: String) {
        statuses["/System/Info/Public"] = 200
        bodies["/System/Info/Public"] = """{"ServerName":"$name","Version":"12.4.0"}"""
    }

    private fun lists(status: String) {
        statuses["/Plugins"] = 200
        bodies["/Plugins"] =
            """[{"Name":"Sashimi Lists","Version":"0.4.0.0","Status":"$status","Id":"d95b4484-62cb-4873-92c5-66a65b86b420"}]"""
    }

    @Test
    fun `an administrator is told what is installed, from the server's list alone`() =
        runTest {
            says("Fable House")
            lists("Malfunctioned")
            val report = plugins().apply { show(admin) }.report(admin)
            assertEquals(listOf("Failed to load") + List(4) { "Not installed" }, report.rows.map { it.badgeEn })
            assertEquals("1 of 5 found on Fable House · 1 needs attention", report.summary)
            assertEquals("Fable House · Jellyfin 12.4.0", report.serverLine)
            assertEquals(listOf("/Plugins", "/System/Info/Public"), asked.sorted())
        }

    @Test
    fun `everybody else is told what answers, and a refusal is an answer`() =
        runTest {
            hasRoutes(lists = 403, continueWatching = 404)
            val report = plugins().apply { show(alice) }.report(alice)
            assertEquals(
                listOf(PluginMark.WORKS, PluginMark.MISSING, PluginMark.MISSING, PluginMark.UNCHECKED, PluginMark.UNCHECKED),
                report.rows.map { it.mark },
            )
            assertEquals("the server's name as it was saved", "1 of 3 detected on Attic", report.summary)
            assertEquals(
                listOf("/ContinueWatching?limit=1", "/SashimiLists/Owners", "/System/Info/Public", "/VirtualChannels"),
                asked.sorted(),
            )
        }

    @Test
    fun `no answer is never told as not installed`() =
        runTest {
            says("Fable House")
            val plugins = plugins()
            listOf(NO_ANSWER, 500).forEach { status ->
                hasRoutes(lists = status)
                statuses["/Plugins"] = status
                plugins.refresh(alice)
                assertEquals("$status", ServerPluginsState.Failed, plugins.settled(alice))
                plugins.refresh(admin)
                assertEquals("$status", ServerPluginsState.Failed, plugins.settled(admin))
            }
            hasRoutes()
            plugins.show(alice)
            assertEquals("a failure is asked about again", "3 of 3 detected on Fable House", plugins.report(alice).summary)
        }

    @Test
    fun `a proxy that says 404 for a server that is down says nothing about the plugins`() =
        runTest {
            hasRoutes(lists = 404, continueWatching = 404)
            statuses["/System/Info/Public"] = 404
            val plugins = plugins()
            plugins.show(alice)
            assertEquals(ServerPluginsState.Failed, plugins.settled(alice))
            // Nor does a page of its own.
            hasRoutes()
            statuses["/System/Info/Public"] = 200
            bodies["/System/Info/Public"] = "<html>Back soon</html>"
            plugins.refresh(alice)
            assertEquals(ServerPluginsState.Failed, plugins.settled(alice))
        }

    @Test
    fun `an administrator's list needs nothing else to be answered`() =
        runTest {
            lists("Active")
            statuses["/System/Info/Public"] = 404
            assertEquals("1 of 5 found on Attic", plugins().apply { show(admin) }.report(admin).summary)
        }

    @Test
    fun `an administrator who no longer is one is asked for as anybody else, once`() =
        runTest {
            hasRoutes()
            statuses["/Plugins"] = 403
            val plugins = plugins()
            // Settings hears it at once, and asks for who that leaves.
            onNotAdmin = { plugins.show(alice) }
            plugins.show(admin)
            assertEquals("3 of 3 detected on Attic", plugins.report(alice).summary)
            assertEquals(1, asked.count { it == "/SashimiLists/Owners" })
        }

    @Test
    fun `opened again it does not ask again, but Refresh does and keeps what was there`() =
        runTest {
            hasRoutes(continueWatching = 404)
            val plugins = plugins()
            plugins.show(alice)
            val first = plugins.report(alice)
            plugins.show(alice)
            assertEquals(first, plugins.report(alice))
            assertEquals(1, asked.count { it == "/SashimiLists/Owners" })

            hasRoutes()
            val held = CountDownLatch(1).also { gate = it }
            plugins.refresh(alice)
            assertEquals(ServerPluginsState.Checking(last = first), plugins.answer.value.stateFor(alice))
            held.countDown()
            assertEquals("3 of 3 detected on Attic", plugins.report(alice).summary)
        }

    @Test
    fun `an answer is only for who asked`() =
        runTest {
            hasRoutes()
            val plugins = plugins()
            plugins.show(alice)
            plugins.report(alice)
            val bob = PluginsAsker("barn", "bob", isAdmin = false, serverName = "Barn")
            assertEquals(ServerPluginsState.Checking(), plugins.answer.value.stateFor(bob))
        }

    @Test
    fun `a question cut off by a switch is asked again on the way back`() =
        runTest {
            hasRoutes()
            val plugins = plugins()
            plugins.show(alice)
            client.configure(serverUrl = "http://barn.local", accessToken = "other", userId = "bob")
            backgroundScope.coroutineContext.job.children
                .toList()
                .joinAll()
            assertEquals(ServerPluginsState.Checking(), plugins.answer.value.stateFor(alice))
            client.configure(serverUrl = "http://stub.local", accessToken = "token", userId = "alice")
            plugins.show(alice)
            assertEquals("3 of 3 detected on Attic", plugins.report(alice).summary)
        }

    private companion object {
        const val NO_ANSWER = -1
    }
}
