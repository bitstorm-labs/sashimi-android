package dev.bitstorm.sashimi.ui.tv.settings

import android.app.Application
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.test.core.app.ApplicationProvider
import dev.bitstorm.sashimi.core.plugins.ServerPluginsState
import dev.bitstorm.sashimi.core.plugins.ServerPluginsState.Checking
import dev.bitstorm.sashimi.core.plugins.ServerPluginsState.Failed
import dev.bitstorm.sashimi.core.plugins.ServerPluginsState.Ready
import dev.bitstorm.sashimi.english
import dev.bitstorm.sashimi.ui.plugins.PluginsOfFableHouse
import dev.bitstorm.sashimi.ui.plugins.detailWords
import dev.bitstorm.sashimi.ui.plugins.titleWords
import dev.bitstorm.sashimi.ui.tv.TvComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Settings › Server Plugins on the TV, with a remote. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w960dp-h540dp-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvPluginsSettingsTest {
    @get:Rule
    val tv = TvComposeRule()

    private var refreshes = 0
    private var state by mutableStateOf<ServerPluginsState>(Checking())

    private val resources get() = ApplicationProvider.getApplicationContext<Application>().resources

    private fun show() =
        tv.show {
            val ui = PluginsOfFableHouse.ui(state) { refreshes++ }
            TvSettings(
                rows = { pluginRows(ui, resources) },
                onSignOut = {},
                start = TvSettingsSection.PLUGINS,
                intro = { pluginsIntro(ui) },
            ) {}
        }

    private fun become(state: ServerPluginsState) {
        this.state = state
        tv.compose.waitForIdle()
    }

    private fun assertFocused(name: String) = assertTrue("$name should have focus, not ${tv.focusedWords()}", name in tv.focusedWords())

    @Test
    fun `every plugin can be reached, and is read out with its state`() {
        state = Ready(PluginsOfFableHouse.forAdmin)
        show()
        val badges = listOf("Active", "Restart needed", "Not installed", "Not installed", "2 providers")
        PluginsOfFableHouse.forAdmin.rows.zip(badges).forEach { (row, badge) ->
            assertEquals(
                listOfNotNull(row.plugin.titleWords.english(), row.version, badge, row.detailWords.english(), row.providers),
                tv.focusedSpeech(),
            )
            assertTrue(tv.focusIsOnScreen())
            tv.press(KEYCODE_DPAD_CENTER)
            assertEquals("a plugin is only to read", 0, refreshes)
            tv.press(KEYCODE_DPAD_DOWN)
        }
        assertFocused("Refresh")
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(1, refreshes)
        tv.press(KEYCODE_BACK)
        assertFocused("Server Plugins")
    }

    @Test
    fun `focus stays through a refresh and a failure, and what came of it is read out`() {
        state = Ready(PluginsOfFableHouse.forAdmin)
        show()
        tv.press(KEYCODE_DPAD_DOWN, times = 5)
        become(Checking(last = PluginsOfFableHouse.forAdmin))
        assertFocused("Refresh")
        tv.text("Restart needed").assertExists()
        assertEquals(listOf("Checking Attic…"), tv.announced())
        become(Failed)
        assertFocused("Try Again")
        assertEquals(listOf("Couldn't check Attic. What it has is unknown until it answers."), tv.announced())
        tv.text("Sashimi Lists").assertDoesNotExist()
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(1, refreshes)
        become(Checking())
        assertFocused("Refresh")
        become(Ready(PluginsOfFableHouse.forUser))
        assertFocused("Refresh")
        assertEquals(listOf("Fable House · Jellyfin 12.4.0\nVersions are visible to server admins."), tv.announced())
    }

    @Test
    fun screenshots() {
        state = Ready(PluginsOfFableHouse.forAdmin)
        show()
        tv.press(KEYCODE_DPAD_DOWN)
        tv.screenshot("settings-plugins-admin")
        become(Ready(PluginsOfFableHouse.forUser))
        tv.screenshot("settings-plugins-user")
        become(Failed)
        tv.screenshot("settings-plugins-failed")
    }
}
