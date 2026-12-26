package dev.bitstorm.sashimi.core.network

import dev.bitstorm.sashimi.core.downloads.DownloadQuality
import dev.bitstorm.sashimi.core.downloads.DownloadUrlBuilder
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** A token stays with its own address, also while another entry is being switched to. */
class ConnectionSwitchTest {
    private val seen: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private val client =
        JellyfinClient(
            deviceId = "device",
            httpClient =
                OkHttpClient
                    .Builder()
                    .addInterceptor { chain ->
                        val request = chain.request()
                        see(
                            if (request.method ==
                                "DELETE"
                            ) {
                                "stop"
                            } else {
                                "request"
                            },
                            request.url.toString(),
                            said(request.header("Authorization")),
                        )
                        Response
                            .Builder()
                            .request(request)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body("{}".toResponseBody())
                            .build()
                    }.build(),
        )

    private fun said(authorization: String?): String {
        fun part(name: String) = Regex("\\b$name=\"([^\"]*)\"").find(authorization.orEmpty())?.groupValues?.get(1)
        return "${part("Token")} from ${part("DeviceId")}"
    }

    private fun see(
        what: String,
        url: String,
        said: String,
    ) {
        // An id in the address is the header's own.
        val inAddress = url.toHttpUrl().queryParameter("deviceId") ?: url.toHttpUrl().queryParameter("DeviceId")
        seen += "$what: ${url.toHttpUrl().host} got $said" + inAddress?.let { ", asked by $it" }.orEmpty()
    }

    private fun signInTo(name: String) = client.configure("http://$name.test", Credential("$name-token", "$name-id"), "$name-user")

    @Test
    fun `a player's client goes on with a newer sign-in of its own person, a stream's stays as it began`() =
        runBlocking {
            signInTo("home")
            val player = client.forThisAccount()
            val stream = player.pinned()
            client.clearCredentials()
            player.getStorage()
            client.configure("http://home.test", Credential("newer-token", "newer-id"), "home-user")
            // Neither another person on the same server nor another server changes whose it is.
            client.configure("http://home.test", Credential("ben-token", "ben-id"), "ben")
            signInTo("away")
            player.getStorage()
            stream.stopActiveEncoding("play")
            assertEquals(
                setOf(
                    "request: home.test got home-token from home-id",
                    "request: home.test got newer-token from newer-id",
                    "stop: home.test got home-token from home-id, asked by home-id",
                ),
                seen,
            )
        }

    @Test
    fun `whatever is asked for has the address, the token and the device id of one entry`() {
        signInTo("home")
        val isOver = AtomicBoolean()
        val asks: List<suspend () -> Unit> =
            listOf(
                { client.getStorage() },
                { client.stopActiveEncoding("play") },
                { client.remoteTarget()?.let { see("socket", it.socketUrl, said(it.authorization)) } },
                {
                    DownloadUrlBuilder
                        .requestFor(client, "film", DownloadQuality.HIGH)
                        ?.let { see("download", it.url, said(it.authorization)) }
                },
                { client.getPlaybackURL("film", "source")?.let { see("player", it, "${it.toHttpUrl().queryParameter("api_key")}") } },
                {
                    client.connection()?.let {
                        see("preview", it.trickplayTileURL("film", 320, 0, null), said(it.authorization))
                        see("picture", it.imageURL("film", "Primary", 400), said(it.authorization))
                    }
                },
            )
        val asking = asks.map { ask -> thread { while (!isOver.get()) runBlocking { runCatching { ask() } } } }
        repeat(300_000) {
            signInTo("away")
            signInTo("home")
        }
        isOver.set(true)
        asking.forEach { it.join() }

        val everything =
            listOf("home", "away").flatMap {
                listOf(
                    "request: $it.test got $it-token from $it-id",
                    "stop: $it.test got $it-token from $it-id, asked by $it-id",
                    "socket: $it.test got $it-token from $it-id, asked by $it-id",
                    "download: $it.test got $it-token from $it-id, asked by $it-id",
                    "player: $it.test got $it-token, asked by $it-id",
                    "preview: $it.test got $it-token from $it-id",
                    "picture: $it.test got $it-token from $it-id",
                )
            }
        assertEquals(everything.sorted(), seen.sorted())
    }
}
