package dev.bitstorm.sashimi.ui.home

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import dev.bitstorm.sashimi.PlexStandIn
import dev.bitstorm.sashimi.ui.theme.SashimiTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Home's top line under the clock and the battery, which the side rail's layout leaves to the screens. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class HomeTopBarTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    /** Where the button at the end starts, with a status bar of 24 dp and without. */
    private fun tops(isRoomMade: Boolean = false): Pair<Dp, Dp> {
        compose.runOnUiThread { compose.activity.enableEdgeToEdge() }
        val session = PlexStandIn().session
        compose.setContent {
            SashimiTheme {
                // As the shell does above the tabs.
                Box(if (isRoomMade) Modifier.statusBarsPadding() else Modifier) {
                    HomeTopBar(session, onAddServer = {}) { Text("Shuffle") }
                }
            }
        }

        fun top(statusBar: Int): Dp {
            val density = compose.activity.resources.displayMetrics.density
            val bars = Insets.of(0, (statusBar * density).toInt(), 0, 0)
            compose.runOnUiThread {
                val insets = WindowInsetsCompat.Builder().setInsets(WindowInsetsCompat.Type.statusBars(), bars).build()
                ViewCompat.dispatchApplyWindowInsets(compose.activity.window.decorView, insets)
            }
            compose.waitForIdle()
            return compose.onNodeWithText("Shuffle").getUnclippedBoundsInRoot().top
        }
        return top(24) to top(0)
    }

    private fun startsBelow() {
        val (under, alone) = tops()
        assertTrue("$under", under >= 24.dp)
        assertEquals(24f, (under - alone).value, 0.5f)
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-xhdpi")
    fun `on a tablet it starts below the status bar`() = startsBelow()

    @Test
    @Config(qualifiers = "w891dp-h411dp-land-xhdpi")
    fun `and on a phone on its side`() = startsBelow()

    @Test
    @Config(qualifiers = "w800dp-h560dp-land-xhdpi")
    fun `and in half of a split screen`() = startsBelow()

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun `above the tabs of an upright phone, room is made once`() {
        val (under, alone) = tops(isRoomMade = true)
        assertEquals(24f, (under - alone).value, 0.5f)
    }
}
