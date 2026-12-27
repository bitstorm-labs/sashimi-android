package dev.bitstorm.sashimi.ui.auth

import android.app.Application
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import dev.bitstorm.sashimi.HeldServer
import dev.bitstorm.sashimi.JellyfinOnLan
import dev.bitstorm.sashimi.NoTokens
import dev.bitstorm.sashimi.core.server.LocalNetwork
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.core.session.ServerStore
import dev.bitstorm.sashimi.core.session.SessionManager
import dev.bitstorm.sashimi.ui.theme.SashimiTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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

/** None of the text is cut off. */
internal fun SemanticsNodeInteraction.assertIsWhole() {
    val layouts = mutableListOf<TextLayoutResult>()
    fetchSemanticsNode()
        .config[SemanticsActions.GetTextLayoutResult]
        .action!!
        .invoke(layouts)
    val layout = layouts.single()
    assertFalse("lines left out", layout.multiParagraph.didExceedMaxLines)
    for (line in 0 until layout.lineCount) {
        assertTrue("line $line", layout.getLineRight(line) <= layout.size.width && layout.getLineBottom(line) <= layout.size.height)
    }
}

/** Finding servers on the phone's sign-in screen, over the real view model and a made-up network. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FindServersTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private object NoServers : ServerStore {
        override fun loadServers(): List<ServerConfig> = emptyList()

        override fun saveServers(servers: List<ServerConfig>) = Unit

        override fun getActiveServerId(): String? = null

        override fun setActiveServerId(id: String?) = Unit
    }

    private val contacted = mutableListOf<String>()

    private fun show(networks: List<LocalNetwork>) {
        val client = HeldServer().client
        val session = SessionManager(client, NoServers, NoTokens, CoroutineScope(Dispatchers.Main), EmptyCoroutineContext)
        val viewModel = AuthViewModel(client, session, probe = { contacted += it }, localNetworks = { networks })
        compose.setContent {
            SashimiTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { AuthScreen(viewModel, onCancel = {}) }
            }
        }
    }

    private fun waitFor(text: String) =
        compose.waitUntil(10_000) { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }

    private fun picture(name: String) {
        compose.waitForIdle()
        val file = File("build/tv-screenshots/$name.png").apply { parentFile?.mkdirs() }
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun findAndPick(name: String) =
        JellyfinOnLan("Lantern House").use { house ->
            JellyfinOnLan("Attic", port = 8097).use { attic ->
                show(listOf(house.network, attic.network))
                compose.onNodeWithText("Find Servers on Network").performScrollTo().performClick()
                compose.onNodeWithText("Looking for Servers…").assertIsNotEnabled()
                waitFor("Lantern House")
                waitFor("Attic")
                compose.onNodeWithText("127.0.0.1:8096", substring = true).assertExists()

                compose.onNodeWithText("Attic").performScrollTo().performClick()
                compose.onNode(hasText("Attic") and hasClickAction()).assertIsSelected()
                compose.onNodeWithText("http://127.0.0.1:8097").assertExists()
                assertEquals("nothing sent yet", emptyList<String>(), contacted)
                waitFor("Find Servers on Network")
                picture(name)

                compose.onNodeWithText("Connect").performScrollTo().performClick()
                waitFor("Enter your credentials")
                compose.onNodeWithText("This server uses http://, so your password is sent unencrypted.").assertExists()
                assertEquals(listOf("http://127.0.0.1:8097"), contacted)
            }
        }

    @Test
    fun `a server found is picked and then connected to like a typed one`() = findAndPick("phone-servers-found")

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-hdpi")
    fun `the same on a tablet, where the form stays narrow`() {
        findAndPick("tablet-servers-found")
        val width =
            with(compose.density) {
                compose
                    .onNodeWithText("Username")
                    .fetchSemanticsNode()
                    .size.width
                    .toDp()
            }
        assertTrue("$width", width <= 480.dp)
    }

    @Test
    @Config(qualifiers = "w360dp-h780dp-xhdpi", fontScale = 1.5f)
    fun `with large text on a small phone the address of a picked one is whole`() = pickedIsWhole("phone-servers-large-text")

    @Test
    @Config(qualifiers = "w360dp-h780dp-xhdpi", fontScale = 2f)
    fun `with the largest too`() = pickedIsWhole("phone-servers-largest-text")

    private fun pickedIsWhole(name: String) =
        JellyfinOnLan("Lantern House", port = 18_096, path = "/media/jellyfin-for-everybody").use { house ->
            show(listOf(house.network))
            compose.onNodeWithText("Find Servers on Network").performScrollTo().performClick()
            waitFor("Lantern House")
            val address = compose.onNodeWithText("127.0.0.1:18096/media/jellyfin-for-everybody", useUnmergedTree = true)
            address.assertIsWhole()
            compose.onNodeWithText("Lantern House").performScrollTo().performClick()
            address.assertIsWhole()
            picture(name)
        }

    @Test
    fun `without Wi-Fi it says so, and typing goes on`() {
        show(emptyList())
        compose.onNodeWithText("Find Servers on Network").performScrollTo().performClick()
        waitFor("Sashimi can only look for servers on Wi-Fi or a wired network.")
        picture("phone-servers-no-wifi")
        compose.onNodeWithText("Find Servers on Network").assertIsEnabled()
        compose.onNodeWithText("Server URL").performTextInput("typed.example.com")
        compose.onNodeWithText("Connect").performScrollTo().performClick()
        waitFor("Enter your credentials")
        compose.onAllNodesWithText("Find Servers on Network").assertCountEquals(0)
        assertEquals(listOf("https://typed.example.com"), contacted)
    }
}
