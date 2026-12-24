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
                        see("request", request.url.toString(), tokenIn(request.header("Authorization")))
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

    private fun tokenIn(authorization: String?) = Regex("Token=\"([^\"]*)\"").find(authorization.orEmpty())?.groupValues?.get(1)

    private fun see(
        what: String,
        url: String,
        token: String?,
    ) {
        seen += "$what: ${url.toHttpUrl().host} got $token"
    }

    private fun signInTo(name: String) = client.configure("http://$name.test", "$name-token", "$name-user")

    @Test
    fun `whatever is asked for has the address and the token of one entry`() {
        signInTo("home")
        val isOver = AtomicBoolean()
        val asks: List<suspend () -> Unit> =
            listOf(
                { client.getStorage() },
                { client.remoteTarget()?.let { see("socket", it.socketUrl, tokenIn(it.authorization)) } },
                {
                    DownloadUrlBuilder
                        .requestFor(client, "film", DownloadQuality.HIGH)
                        ?.let { see("download", it.url, tokenIn(it.authorization)) }
                },
                { client.getPlaybackURL("film", "source")?.let { see("player", it, it.toHttpUrl().queryParameter("api_key")) } },
            )
        val asking = asks.map { ask -> thread { while (!isOver.get()) runBlocking { runCatching { ask() } } } }
        repeat(300_000) {
            signInTo("away")
            signInTo("home")
        }
        isOver.set(true)
        asking.forEach { it.join() }

        val everything =
            listOf("request", "socket", "download", "player").flatMap { what ->
                listOf("home", "away").map { "$what: $it.test got $it-token" }
            }
        assertEquals(everything.sorted(), seen.sorted())
    }
}
