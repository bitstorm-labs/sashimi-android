package dev.bitstorm.sashimi.ui.plugins

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import dev.bitstorm.sashimi.core.plugins.ServerPluginsState.Checking
import dev.bitstorm.sashimi.core.plugins.ServerPluginsState.Failed
import dev.bitstorm.sashimi.core.plugins.ServerPluginsState.Ready
import dev.bitstorm.sashimi.english
import dev.bitstorm.sashimi.ui.theme.SashimiTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Settings › Server Plugins on the phone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ServerPluginsScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private var refreshes = 0
    private var ui by mutableStateOf(uiFor(Checking()))

    private fun uiFor(state: dev.bitstorm.sashimi.core.plugins.ServerPluginsState) = PluginsOfFableHouse.ui(state) { refreshes++ }

    private fun show() = compose.setContent { SashimiTheme { ServerPluginsScreen(ui, onBack = {}) } }

    private fun become(state: dev.bitstorm.sashimi.core.plugins.ServerPluginsState) {
        ui = uiFor(state)
        compose.waitForIdle()
    }

    private fun screenshot(name: String) =
        File("build/tv-screenshots/$name.png").apply { parentFile?.mkdirs() }.outputStream().use {
            compose
                .onRoot()
                .captureToImage()
                .asAndroidBitmap()
                .compress(Bitmap.CompressFormat.PNG, 100, it)
        }

    /** What TalkBack reads for the plugin called [title], in one go. */
    private fun spoken(title: String) =
        compose
            .onNodeWithText(title)
            .fetchSemanticsNode()
            .config
            .getOrNull(SemanticsProperties.Text)
            ?.map { it.text }

    @Test
    fun `each plugin is read out with its version, its state and what that means`() {
        show()
        become(Ready(PluginsOfFableHouse.forAdmin))
        compose.onNodeWithText("Fable House · Jellyfin 12.4.0").assertExists()
        assertEquals(
            listOf(
                "Continue Watching",
                "0.2.0",
                "Restart needed",
                "Continue Watching falls back to the app's own order until Jellyfin restarts",
            ),
            spoken("0.2.0"),
        )
        assertEquals(
            listOf("Skip segments", "2 providers", "Skip Intro / Skip Credits buttons", "Intro Skipper 12.0.6 · TheIntroDB 1.3.0"),
            spoken("Skip segments"),
        )
        compose.onNodeWithText("Versions are visible to server admins.").assertDoesNotExist()
        become(Ready(PluginsOfFableHouse.forUser))
        assertEquals(listOf("Theme Songs", "Only an admin can check this", "Theme music on show pages"), spoken("Theme Songs"))
        compose.onNodeWithText("Versions are visible to server admins.").assertExists()
    }

    @Test
    fun `Refresh asks once at a time, and what was there stays meanwhile`() {
        show()
        val refresh = compose.onNodeWithContentDescription("Refresh")
        refresh.assertIsNotEnabled()
        become(Ready(PluginsOfFableHouse.forAdmin))
        refresh.assertIsEnabled().performClick()
        assertEquals(1, refreshes)
        become(Checking(last = PluginsOfFableHouse.forAdmin))
        compose.onNodeWithText("Checking Attic…").assertExists()
        compose.onNodeWithText("Restart needed").assertExists()
        refresh.assertIsNotEnabled()
    }

    @Test
    fun `without an answer there is no plugin to see, only Try Again`() {
        show()
        become(Failed)
        compose.onNodeWithText("Couldn't check Attic. What it has is unknown until it answers.").assertExists()
        compose.onNodeWithText("Sashimi Lists").assertDoesNotExist()
        compose.onNodeWithText("Try Again").performClick()
        assertEquals(1, refreshes)
    }

    @Test
    fun `the row in Settings says how it is`() {
        val summaries =
            listOf(Checking(), Checking(last = PluginsOfFableHouse.forAdmin), Failed, Ready(PluginsOfFableHouse.forAdmin))
                .map { uiFor(it).summary.english() }
        assertEquals(
            listOf("Checking Attic…", "Checking Attic…", "Couldn't check Attic", "3 of 5 found on Fable House · 1 needs attention"),
            summaries,
        )
    }

    @Test
    fun screenshots() {
        show()
        become(Ready(PluginsOfFableHouse.forAdmin))
        screenshot("phone-plugins-admin")
        become(Ready(PluginsOfFableHouse.forUser))
        screenshot("phone-plugins-user")
        become(Failed)
        screenshot("phone-plugins-failed")
    }

    @Test
    @Config(fontScale = 2f)
    fun `large text`() {
        show()
        become(Ready(PluginsOfFableHouse.forUser))
        screenshot("phone-plugins-large")
    }
}
