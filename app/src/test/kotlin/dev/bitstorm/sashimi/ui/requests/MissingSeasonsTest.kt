package dev.bitstorm.sashimi.ui.requests

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import dev.bitstorm.sashimi.NoSeerrSettings
import dev.bitstorm.sashimi.NoTokens
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.seerr.SeerrClient
import dev.bitstorm.sashimi.core.seerr.SeerrSession
import dev.bitstorm.sashimi.core.session.JellyfinAccount
import dev.bitstorm.sashimi.ui.detail.isOnActiveServer
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch

/** Whether a show's page offers to request its missing seasons. Seerr's calls run on real IO threads. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MissingSeasonsTest {
    @get:Rule
    val compose = createComposeRule()

    private val asked = CopyOnWriteArrayList<String>()

    /** Show 2 isn't answered until this opens. */
    private val answered = CountDownLatch(1)

    @After fun tearDown() = answered.countDown()

    private val http =
        OkHttpClient
            .Builder()
            .addInterceptor { chain ->
                val path = chain.request().url.encodedPath
                if (path.startsWith("/api/v1/tv/")) asked += path.substringAfterLast('/')
                if (path == "/api/v1/tv/2") answered.await()
                val body =
                    when {
                        path == "/api/v1/auth/local" -> """{"id":7,"displayName":"mom","permissions":2}"""
                        path.startsWith("/api/v1/tv/") ->
                            """{"id":${path.substringAfterLast('/')},"name":"Show","seasons":[""" +
                                """{"seasonNumber":1,"episodeCount":10,"airDate":"2020-02-13"},""" +
                                """{"seasonNumber":2,"episodeCount":10,"airDate":"2022-02-13"}],""" +
                                """"mediaInfo":{"status":4,"seasons":[{"seasonNumber":1,"status":5}]}}"""
                        else -> null
                    }
                Response
                    .Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(if (body == null) 404 else 200)
                    .message("stub")
                    .addHeader("Set-Cookie", "connect.sid=s%3Atest.sig; Path=/; HttpOnly")
                    .body((body ?: "{}").toResponseBody("application/json".toMediaType()))
                    .build()
            }.build()

    private val session =
        SeerrSession(NoSeerrSettings, NoTokens, clientFactory = { url, cookie -> SeerrClient(url, cookie, http) }).also {
            it.useAccount(JellyfinAccount("https://jellyfin.test", "alice"))
            it.setServerAddress("https://seerr.test")
        }

    private var show by mutableStateOf(show(1))
    private var serverId by mutableStateOf<String?>(null)
    private val activeServerId = "active"
    private var offered: Int? = null

    private fun show(tmdbId: Int) =
        BaseItemDto(id = "show$tmdbId", name = "Show", type = ItemType.SERIES, providerIds = mapOf("Tmdb" to "$tmdbId"))

    private fun open() =
        compose.setContent {
            offered =
                rememberMissingSeasons(show, isOnActiveServer(serverId, activeServerId), session)?.tmdbId
        }

    @Test
    fun `it is offered once it is known, and not for the show before`() {
        runBlocking { session.signInLocal("mom@example.com", "pw") }
        open()
        compose.waitUntil(5_000) { offered == 1 }

        show = show(2)
        compose.waitForIdle()
        compose.waitUntil(5_000) { "2" in asked }
        compose.waitForIdle()
        assertNull("still being looked up", offered)
        answered.countDown()
        compose.waitUntil(5_000) { offered == 2 }

        // Opened from an actor's page, which names the server.
        serverId = activeServerId
        compose.waitForIdle()
        assertEquals(2, offered)

        // Another server's show: Seerr doesn't fill that one.
        serverId = "other"
        compose.waitForIdle()
        assertNull(offered)
        assertEquals(listOf("1", "2"), asked.toList())
    }

    @Test
    fun `nothing is asked without a Requests sign-in`() {
        open()
        compose.waitForIdle()
        assertNull(offered)
        assertEquals(emptyList<String>(), asked.toList())
    }
}
