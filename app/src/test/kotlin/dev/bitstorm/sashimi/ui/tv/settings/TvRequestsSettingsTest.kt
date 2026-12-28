package dev.bitstorm.sashimi.ui.tv.settings

import android.app.Application
import android.os.Looper
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performTextReplacement
import dev.bitstorm.sashimi.core.seerr.PlexPinClient
import dev.bitstorm.sashimi.core.seerr.SeerrAuthState
import dev.bitstorm.sashimi.core.seerr.SeerrClient
import dev.bitstorm.sashimi.core.seerr.SeerrSession
import dev.bitstorm.sashimi.core.seerr.SeerrSettingsStore
import dev.bitstorm.sashimi.core.session.JellyfinAccount
import dev.bitstorm.sashimi.core.session.TokenStore
import dev.bitstorm.sashimi.english
import dev.bitstorm.sashimi.ui.requests.words
import dev.bitstorm.sashimi.ui.tv.TvComposeRule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import java.util.Collections

/** Settings › Requests with a remote, over the real session and a server made up here. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w960dp-h540dp-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvRequestsSettingsTest {
    @get:Rule
    val tv = TvComposeRule()

    private val asked = Collections.synchronizedList(mutableListOf<String>())

    @Volatile private var plexToken: String? = null

    @Volatile private var passwordWorks = true

    private val http =
        OkHttpClient
            .Builder()
            .addInterceptor { chain ->
                val request = chain.request()
                asked += "${request.method} ${request.url.host}${request.url.encodedPath}"
                val account = """{"id":7,"displayName":"Alice","permissions":2}"""
                val body =
                    when (request.url.encodedPath) {
                        "/pins" -> """{"id":5,"code":"QK7M"}"""
                        "/pins/5" -> """{"id":5,"code":"QK7M","authToken":${plexToken?.let { "\"$it\"" }}}"""
                        "/api/v1/auth/plex" -> account
                        "/api/v1/auth/local" -> account.takeIf { passwordWorks }
                        else -> null
                    }
                Response
                    .Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(if (body == null) 403 else 200)
                    .message("made up")
                    .addHeader("Set-Cookie", "connect.sid=s%3Atest.sig; Path=/; HttpOnly")
                    .body((body ?: "{}").toResponseBody("application/json".toMediaType()))
                    .build()
            }.build()

    private val session =
        SeerrSession(
            Settings(),
            Cookies(),
            pollIntervalMillis = 1_000,
            clientFactory = { url, cookie -> SeerrClient(url, cookie, http) },
            plexFactory = { PlexPinClient(it, "1.0", http, "https://plex.example/pins") },
        ).also { it.useAccount(JellyfinAccount("https://jellyfin.test", "alice")) }

    private val scope = CoroutineScope(Dispatchers.Main)

    private fun show() =
        tv.show {
            val rows = requestsRows(session, scope, plexAccount = null)
            val state by session.state.collectAsState()
            TvSettings(
                rows = { if (it == TvSettingsSection.REQUESTS) rows else emptyList() },
                onSignOut = {},
                start = TvSettingsSection.REQUESTS,
                intro = { requestsIntro(state, "Seerr", serverSetRefused = false) },
            ) {}
        }

    /** Replies come on threads of their own, and Plex is asked once a second. */
    private fun until(condition: () -> Boolean) =
        tv.compose.waitUntil(timeoutMillis = 10_000) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            condition()
        }

    private fun untilShown(text: String) =
        until {
            tv.compose
                .onAllNodesWithText(text)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

    /** As the Jellyfin server would set it. */
    private fun serverSets(address: String) {
        scope.launch { session.syncServerSetAddress { address } }
        until { session.serverSetUrl.value == address }
    }

    private fun type(text: String) {
        tv.press(KEYCODE_DPAD_CENTER)
        tv.compose.onNode(isFocused()).performTextReplacement(text)
    }

    private fun assertFocused(name: String) = assertTrue("$name should have focus, not ${tv.focusedWords()}", name in tv.focusedWords())

    @Test
    fun `without a server there is only its address to enter, and then the two ways to sign in`() {
        show()
        assertFocused("Requests server")
        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("Requests server")
        tv.press(KEYCODE_DPAD_CENTER)
        type("not an address")
        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("Save")
        tv.press(KEYCODE_DPAD_CENTER)
        tv.text("That doesn't look like a server address.").assertExists()
        tv.press(KEYCODE_BACK)
        assertFocused("Requests server")

        tv.press(KEYCODE_DPAD_CENTER)
        type("http://requests.example.com")
        tv.text("This server uses http://, so your password, Plex sign-in and requests are sent unencrypted.").assertExists()
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_CENTER)
        assertFocused("Requests server")
        assertEquals("http://requests.example.com", session.serverUrl.value)
        tv.screenshot("requests-settings")
        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("Sign in with Plex")
        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("Sign in with a Seerr account")
    }

    @Test
    fun `Plex shows a code to enter elsewhere, and the page goes on by itself`() {
        session.setServerAddress("https://requests.example.com")
        show()
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_CENTER)
        untilShown("Q K 7 M")
        assertFocused("Cancel")
        plexToken = "made-up"
        untilShown("Signed in as")
        tv.text("Q K 7 M").assertDoesNotExist()
        assertTrue("focus is lost", tv.hasFocus())
        tv.screenshot("requests-settings-signed-in")
    }

    @Test
    fun `cancelling the code stops the sign-in`() {
        session.setServerAddress("https://requests.example.com")
        show()
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_CENTER)
        untilShown("Q K 7 M")
        val waiting =
            scope.coroutineContext.job.children
                .first()
        tv.press(KEYCODE_DPAD_CENTER)
        assertFocused("Sign in with Plex")
        // Approved only now: before Cancel, the app could rightly have seen it first.
        until { waiting.isCompleted }
        plexToken = "made-up"
        assertEquals(SeerrAuthState.NotConfigured, session.state.value)
        assertEquals(emptyList<String>(), asked.filter { "requests.example.com" in it })
    }

    @Test
    fun `an address the server chose is asked about first, and nothing goes there before the yes`() {
        serverSets("https://chosen.example.com")
        show()
        tv.text("Set by your server").assertExists()
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_CENTER)
        tv.text("Sign in to this server?").assertExists()
        assertFocused("Cancel")
        tv.press(KEYCODE_DPAD_CENTER)
        assertFocused("Sign in with Plex")
        assertEquals(emptyList<String>(), asked.filter { "POST" in it })

        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_RIGHT)
        assertFocused("Continue")
        tv.press(KEYCODE_DPAD_CENTER)
        untilShown("Q K 7 M")
        assertFocused("Cancel")
    }

    @Test
    fun `an address the server sets while one is being entered closes the panel, and Back still leaves`() {
        show()
        tv.press(KEYCODE_DPAD_CENTER)
        tv.text("Save").assertExists()
        serverSets("https://chosen.example.com")
        untilShown("Set by your server")
        tv.text("Save").assertDoesNotExist()
        assertTrue("focus is lost", tv.hasFocus())
        tv.press(KEYCODE_BACK)
        assertEquals(listOf("Requests"), tv.focusedWords())
    }

    @Test
    fun `an account signs in with its name and password, and a wrong one says so`() {
        session.setServerAddress("https://requests.example.com")
        passwordWorks = false
        show()
        tv.press(KEYCODE_DPAD_DOWN, times = 2)
        tv.press(KEYCODE_DPAD_CENTER)
        type("alice")
        tv.press(KEYCODE_DPAD_DOWN)
        type("wrong")
        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("Sign In")
        tv.press(KEYCODE_DPAD_CENTER)
        until { session.errorMessage.value != null }
        assertEquals(SeerrAuthState.NotConfigured, session.state.value)
        assertFocused("Sign In")
        tv
            .text(
                session.errorMessage.value!!
                    .words()
                    .english(),
            ).assertExists()
        passwordWorks = true
        tv.press(KEYCODE_DPAD_CENTER)
        untilShown("Alice")
        assertTrue("focus is lost", tv.hasFocus())

        tv.press(KEYCODE_DPAD_DOWN, times = 3)
        assertFocused("Sign Out")
        tv.press(KEYCODE_DPAD_CENTER)
        untilShown("Sign in with Plex")
        assertTrue("focus is lost", tv.hasFocus())
    }

    private class Settings : SeerrSettingsStore {
        private val strings = mutableMapOf<String, String?>()
        private val ints = mutableMapOf<String, Int?>()

        override fun getString(key: String): String? = strings[key]

        override fun getInt(key: String): Int? = ints[key]

        override fun putString(
            key: String,
            value: String?,
        ) {
            strings[key] = value
        }

        override fun putInt(
            key: String,
            value: Int?,
        ) {
            ints[key] = value
        }
    }

    private class Cookies : TokenStore {
        private val values = mutableMapOf<String, String>()

        override fun get(key: String): String? = values[key]

        override fun save(
            value: String,
            key: String,
        ): Boolean {
            values[key] = value
            return true
        }

        override fun delete(key: String) {
            values.remove(key)
        }
    }
}
