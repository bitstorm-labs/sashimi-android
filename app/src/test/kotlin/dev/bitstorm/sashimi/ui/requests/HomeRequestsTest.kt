package dev.bitstorm.sashimi.ui.requests

import androidx.lifecycle.viewModelScope
import dev.bitstorm.sashimi.NoSeerrSettings
import dev.bitstorm.sashimi.NoTokens
import dev.bitstorm.sashimi.ViewModelRule
import dev.bitstorm.sashimi.core.seerr.SeerrClient
import dev.bitstorm.sashimi.core.seerr.SeerrRequestState
import dev.bitstorm.sashimi.core.seerr.SeerrSession
import dev.bitstorm.sashimi.core.session.JellyfinAccount
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.job
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CountDownLatch

/** Home's requests row. Seerr's calls run on real IO threads, so each step waits for what it should show. */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeRequestsTest {
    @get:Rule val rule = ViewModelRule()

    private val asked = MutableStateFlow(0)

    /** The first list, on which the request still waits, isn't answered until this opens. */
    private val firstAnswered = CountDownLatch(1)

    private fun answer(path: String): String? =
        when (path) {
            "/api/v1/auth/local" -> """{"id":7,"displayName":"mom","permissions":2}"""
            "/api/v1/request" -> {
                val isFirst = asked.updateAndGet { it + 1 } == 1
                if (isFirst) firstAnswered.await()
                """{"pageInfo":{"page":1,"pages":1,"results":1},"results":[{"id":4,"status":${if (isFirst) 1 else 2},"type":"movie",""" +
                    """"media":{"tmdbId":1,"mediaType":"movie","status":${if (isFirst) 2 else 3}},"requestedBy":{"id":7}}]}"""
            }
            "/api/v1/movie/1" -> """{"id":1,"title":"First"}"""
            else -> null
        }

    private val http =
        OkHttpClient
            .Builder()
            .addInterceptor { chain ->
                val body = answer(chain.request().url.encodedPath)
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

    @Test
    fun `an older answer that comes late doesn't replace a newer one`() =
        rule.test {
            val session = SeerrSession(NoSeerrSettings, NoTokens, clientFactory = { url, cookie -> SeerrClient(url, cookie, http) })
            session.useAccount(JellyfinAccount("https://jellyfin.test", "alice"))
            session.setServerAddress("https://seerr.test")
            session.signInLocal("mom@example.com", "pw")
            assertTrue(session.isActive)
            val vm = HomeRequestsViewModel(session)
            val work = vm.viewModelScope.coroutineContext.job
            try {
                asked.first { it == 1 }
                // The two that watch the session, and the first load.
                val firstLoad = work.children.toList().last()

                session.requestsChanged()
                val approved = listOf(SeerrRequestState.Coming(null))
                vm.model.rows.first { rows -> rows.map { it.state } == approved }

                firstAnswered.countDown()
                firstLoad.join()
                assertEquals(
                    approved,
                    vm.model.rows.value
                        .map { it.state },
                )
            } finally {
                firstAnswered.countDown()
                work.cancelAndJoin()
            }
        }
}
