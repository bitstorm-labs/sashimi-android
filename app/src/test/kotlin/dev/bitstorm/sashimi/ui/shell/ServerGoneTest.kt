package dev.bitstorm.sashimi.ui.shell

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import dev.bitstorm.sashimi.PlexStandIn
import dev.bitstorm.sashimi.core.session.LogoutReason
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.theme.SashimiTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * The signed-in app when it goes on to another server by itself: two Plex servers number their titles alike.
 * A sandbox of its own: the app's own objects stay for as long as the process does.
 */
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = Application::class,
    qualifiers = "w1024dp-h768dp-xhdpi",
    instrumentedPackages = ["dev.bitstorm.sashimi.servergone"],
)
class ServerGoneTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val plex = PlexStandIn()
    private val session = plex.session

    @Before
    fun setUp() {
        val app: Application = ApplicationProvider.getApplicationContext()
        if (!WorkManager.isInitialized()) WorkManager.initialize(app, Configuration.Builder().build())
        ServiceLocator.init(app)
        plex.saved("Attic", token = "one", sharedBy = "Sam")
        plex.saved("Living Room", token = "two")
        runBlocking { session.restoreSession() }
    }

    private fun shows(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    /** A title's page, and nothing else, has a way back here. */
    private fun isOnTitle() = compose.onAllNodesWithContentDescription("Back").fetchSemanticsNodes().isNotEmpty()

    private fun until(condition: () -> Boolean) =
        compose.waitUntil(5_000) {
            ShadowLooper.idleMainLooper(20, TimeUnit.MILLISECONDS)
            compose.waitForIdle()
            condition()
        }

    private fun openTitle(width: WindowWidthSizeClass) {
        compose.setContent { SashimiTheme { MainScreen(session, width) } }
        ServiceLocator.setPendingDeepLink("sashimi://item/47673")
        until { isOnTitle() }
    }

    private fun goesHome(width: WindowWidthSizeClass) {
        openTitle(width)
        compose.runOnUiThread { session.reportUnshared(session.servers.value.first { it.name == "Attic" }) }
        until { shows("Not now") }
        compose.onNodeWithText("Not now").performClick()
        // Kept, and it refuses again a little later.
        compose.runOnUiThread { session.logout(LogoutReason.SESSION_EXPIRED) }
        until { !isOnTitle() }
        until { shows("Switched to “Living Room”") }
        assertEquals("Living Room", session.activeServer?.name)
    }

    @Test
    fun `on a phone a title's page goes when the app moves to another server, and the server is named`() =
        goesHome(WindowWidthSizeClass.Compact)

    @Test
    fun `on a tablet too`() = goesHome(WindowWidthSizeClass.Expanded)

    @Test
    fun `whoever switches servers in Settings stays there, and isn't told what they just did`() {
        compose.setContent { SashimiTheme { MainScreen(session, WindowWidthSizeClass.Compact) } }
        until { shows("Settings") }
        compose.onNodeWithText("Settings").performClick()
        until { shows("SERVERS") }
        compose.runOnUiThread { session.switchServer("Living Room") }
        until { session.activeServer?.name == "Living Room" }
        repeat(10) { until { true } }
        assertEquals("still there", true, shows("SERVERS"))
        assertFalse(shows("Switched to “Living Room”"))
    }
}
