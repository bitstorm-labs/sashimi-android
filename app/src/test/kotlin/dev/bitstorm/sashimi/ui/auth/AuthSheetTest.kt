package dev.bitstorm.sashimi.ui.auth

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.bitstorm.sashimi.HeldServer
import dev.bitstorm.sashimi.NoTokens
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.core.session.ServerStore
import dev.bitstorm.sashimi.core.session.SessionManager
import kotlinx.coroutines.MainScope
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** Closing the sign-in form that opens over the app. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AuthSheetTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val viewModel by lazy {
        val client = HeldServer().client
        val noServers =
            object : ServerStore {
                override fun loadServers(): List<ServerConfig> = emptyList()

                override fun saveServers(servers: List<ServerConfig>) = Unit

                override fun getActiveServerId(): String? = null

                override fun setActiveServerId(id: String?) = Unit
            }
        AuthViewModel(client, SessionManager(client, noServers, NoTokens, MainScope()))
    }

    private var isOpen by mutableStateOf(true)

    private fun show() {
        viewModel.prefill(serverUrl = "http://saved.local", username = "alice")
        viewModel.onPasswordChange("pw")
        compose.setContent {
            if (isOpen) AuthSheet(viewModel, onCancel = { isOpen = false }, onComplete = {})
        }
        compose.waitForIdle()
    }

    private fun assertClosedAndForgotten() {
        compose.waitForIdle()
        assertEquals(false, isOpen)
        assertEquals(AuthUiState(), viewModel.state.value)
    }

    @Test
    fun `Cancel forgets the password`() {
        show()
        compose.onNodeWithText("Cancel").performClick()
        assertClosedAndForgotten()
    }

    @Test
    fun `Back forgets the password`() {
        show()
        compose.runOnUiThread { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }
        assertClosedAndForgotten()
    }
}
