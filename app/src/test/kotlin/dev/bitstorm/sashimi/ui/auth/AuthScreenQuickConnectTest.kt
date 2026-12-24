package dev.bitstorm.sashimi.ui.auth

import android.app.Application
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import dev.bitstorm.sashimi.HeldServer
import dev.bitstorm.sashimi.NoTokens
import dev.bitstorm.sashimi.core.quickconnect.JellyfinQuickConnectSignInService
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.core.session.ServerStore
import dev.bitstorm.sashimi.core.session.SessionManager
import dev.bitstorm.sashimi.ui.theme.SashimiTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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

/** Quick Connect on the phone's sign-in screen, over the real view model. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AuthScreenQuickConnectTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val server = HeldServer()

    private object NoServers : ServerStore {
        override fun loadServers(): List<ServerConfig> = emptyList()

        override fun saveServers(servers: List<ServerConfig>) = Unit

        override fun getActiveServerId(): String? = null

        override fun setActiveServerId(id: String?) = Unit
    }

    private fun show(quickConnect: Boolean) {
        server.json("/System/Info/Public", """{"ServerName":"Attic"}""")
        server.json("/QuickConnect/Enabled", "$quickConnect")
        server.json("/QuickConnect/Initiate", """{"Secret":"s","Code":"482915"}""")
        server.json("/QuickConnect/Connect", """{"Secret":"s","Code":"482915"}""")
        val session = SessionManager(server.client, NoServers, NoTokens, CoroutineScope(Dispatchers.Unconfined), EmptyCoroutineContext)
        val vm = AuthViewModel(server.client, session, quickConnectService = JellyfinQuickConnectSignInService(server.client, session))
        compose.setContent {
            SashimiTheme { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { AuthScreen(vm) } }
        }
        compose.runOnIdle {
            vm.onServerUrlChange("https://jellyfin.example.com")
            vm.connect()
        }
        compose.waitForIdle()
    }

    private fun screenshot(name: String) {
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        val file = File("build/tv-screenshots/$name.png").apply { parentFile?.mkdirs() }
        file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun `the button shows a code, and Cancel returns to the password`() {
        show(quickConnect = true)
        screenshot("phone-signin")
        compose.onNodeWithText("Use Quick Connect").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("482 915").assertIsDisplayed()
        screenshot("phone-quick-connect")

        val status = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
        compose.onNode(status).assertTextEquals("Waiting for approval…")

        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Username").assertIsDisplayed()
    }

    @Test
    fun `Back on the code returns to the password instead of leaving the app`() {
        show(quickConnect = true)
        compose.onNodeWithText("Use Quick Connect").performClick()
        compose.waitForIdle()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        assertFalse(compose.activity.isFinishing)
        compose.onNodeWithText("Username").assertIsDisplayed()
    }

    @Test
    fun `a server with it off doesn't offer it`() {
        show(quickConnect = false)
        compose.onNodeWithText("Username").assertIsDisplayed()
        assertTrue(compose.onAllNodesWithText("Use Quick Connect").fetchSemanticsNodes().isEmpty())
    }
}
