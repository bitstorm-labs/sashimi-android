package dev.bitstorm.sashimi.ui.home

import android.app.Application
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import dev.bitstorm.sashimi.HeldServer
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.core.session.ServerStore
import dev.bitstorm.sashimi.core.session.SessionManager
import dev.bitstorm.sashimi.core.session.TokenStore
import dev.bitstorm.sashimi.ui.theme.SashimiTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.coroutines.EmptyCoroutineContext

/** The server menu behind the logo on the phone's Home. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ServerMenuTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private object SignedIn : TokenStore {
        override fun get(key: String) = "token"

        override fun save(
            value: String,
            key: String,
        ) = true

        override fun delete(key: String) = Unit
    }

    /** Opens the menu with one saved entry per username, all on a server called [name]. */
    private fun open(
        name: String,
        vararg usernames: String,
    ) = open(usernames.map { ServerConfig("id-$it", name, "http://saved.local", it, "user-$it") })

    private fun open(entries: List<ServerConfig>): SessionManager {
        val saved =
            object : ServerStore {
                override fun loadServers() = entries

                override fun saveServers(servers: List<ServerConfig>) = Unit

                override fun getActiveServerId() = entries.first().id

                override fun setActiveServerId(id: String?) = Unit
            }
        val session = SessionManager(HeldServer().client, saved, SignedIn, CoroutineScope(Dispatchers.Unconfined), EmptyCoroutineContext)
        runBlocking { session.restoreSession() }
        compose.setContent {
            SashimiTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { HomeTopBar(session, onAddServer = {}) }
            }
        }
        compose.onNodeWithContentDescription("Switch server").performClick()
        compose.waitForIdle()
        return session
    }

    private fun screenshot(name: String) {
        val menu = compose.onNode(isPopup() and hasAnyDescendant(hasText("Add Server…")))
        val image = menu.captureToImage().asAndroidBitmap()
        val file = File("build/tv-screenshots/$name.png").apply { parentFile?.mkdirs() }
        file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun layoutOf(text: String): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        val node = compose.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
        node.config[SemanticsActions.GetTextLayoutResult].action!!(results)
        return results.single()
    }

    @Test
    fun `two users on one server are told apart`() {
        val session = open("Fable House", "maple", "birch")
        screenshot("phone-server-menu")

        // One row, which TalkBack reads whole.
        compose.onNode(hasText("Fable House") and hasText("maple", substring = true)).assertExists()
        compose.onNode(hasText("Fable House") and hasText("birch", substring = true)).performClick()

        assertEquals("id-birch", session.activeServerId.value)
    }

    @Test
    fun `a long server name is cut short before the username`() {
        val name = "The Fable House Library of Very Long Winter Evenings"
        open(name, "maple")
        screenshot("phone-server-menu-long")

        val server = layoutOf(name)
        assertEquals("one line", 1, server.lineCount)
        assertTrue("the name is cut", server.isLineEllipsized(0))
        assertFalse("the username is whole", layoutOf(" · maple").isLineEllipsized(0))
    }

    @Test
    fun `an email address leaves room for the server name`() {
        val name = "The Fable House Library"
        val email = "maple.of.the.long.winter.evenings@example.com"
        open(name, email)
        screenshot("phone-server-menu-email")

        val server = layoutOf(name).size.width
        val username = layoutOf(" · $email")
        assertTrue("the username is cut", username.isLineEllipsized(0))
        val share = server.toFloat() / (server + username.size.width)
        assertTrue("the server name keeps its part: $share", share in 0.3f..0.5f)
    }

    @Test
    fun `an email address is whole when the server name is short`() {
        open("Den", "maple@example.com")
        assertFalse(layoutOf("Den").isLineEllipsized(0))
        assertFalse(layoutOf(" · maple@example.com").isLineEllipsized(0))
    }

    private fun entry(
        id: String,
        name: String,
        username: String,
        url: String,
    ) = ServerConfig(id, name, url, username, "user-$username")

    @Test
    fun `entries that look the same show their address, and only those`() {
        val long = "media.library-of-long-winter-evenings.example/jellyfin"
        val session =
            open(
                listOf(
                    entry("1", "Fable House", "maple", "http://fablehouse.local:8096"),
                    entry("2", "Fable House", "maple", "https://$long"),
                    entry("3", "Fable House", "birch", "https://$long"),
                    entry("4", "Den", "maple", "http://den.local"),
                ),
            )
        screenshot("phone-server-menu-addresses")

        assertFalse(layoutOf("fablehouse.local:8096").isLineEllipsized(0))
        compose.onAllNodes(hasText("den.local", substring = true), useUnmergedTree = true).assertCountEquals(0)
        val cut = compose.onNodeWithContentDescription(long, useUnmergedTree = true).fetchSemanticsNode()
        val shown = cut.config[SemanticsProperties.Text].single().text
        assertTrue(shown, shown.startsWith("media.library") && "…" in shown && shown.endsWith("example/jellyfin"))
        val layout = layoutOf(shown)
        assertFalse("shortened here and not once more by the menu", layout.isLineEllipsized(0))
        assertEquals(1, layout.lineCount)

        // One row, so a screen reader reads the whole address with the name.
        compose.onNode(hasText("Fable House") and hasContentDescription(long)).performClick()
        assertEquals("2", session.activeServerId.value)
    }

    @Test
    fun `two addresses that would be shortened to the same are whole`() {
        val east = "media.library-of-long-winter-evenings-east-of-town.example/jellyfin"
        val west = east.replace("east", "west")
        open(listOf(entry("1", "Fable House", "maple", "http://$east"), entry("2", "Fable House", "maple", "http://$west")))
        screenshot("phone-server-menu-addresses-whole")
        for (address in listOf(east, west)) {
            val layout = layoutOf(address)
            assertTrue("over lines enough", layout.lineCount > 1 && !layout.hasVisualOverflow)
        }
    }
}
