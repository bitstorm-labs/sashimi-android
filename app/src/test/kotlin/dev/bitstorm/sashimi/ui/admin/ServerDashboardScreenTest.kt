package dev.bitstorm.sashimi.ui.admin

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.bitstorm.sashimi.HeldServer
import dev.bitstorm.sashimi.core.admin.AdminGate
import dev.bitstorm.sashimi.ui.util.ImageUrlBuilder
import dev.bitstorm.sashimi.ui.util.LocalImageUrls
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/** The phone's dashboard. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ServerDashboardScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val server = HeldServer()

    private fun playing(title: String) =
        server.json(
            "/Sessions",
            """[{"Id":"nell","UserName":"Nell","SupportsRemoteControl":true,""" +
                """"NowPlayingItem":{"Id":"$title","Name":"$title","Type":"Movie"}}]""",
        )

    private fun pass(seconds: Long) {
        ShadowLooper.idleMainLooper(seconds, TimeUnit.SECONDS)
        compose.waitForIdle()
    }

    private fun askToStop() {
        compose.onNodeWithContentDescription("Stream actions").performClick()
        compose.onNodeWithText("Stop").performClick()
        compose.waitForIdle()
    }

    private fun assertAsks(asks: Boolean) =
        compose.onNodeWithText("Stop this stream?").run { if (asks) assertExists() else assertDoesNotExist() }

    @Test
    fun `the question about stopping goes when the next title starts`() {
        playing("Low Water")
        server.json("/Sessions/nell/Playing/Stop", "")
        val vm = AdminViewModel(server.client, AdminGate(), CoroutineScope(Dispatchers.Main), elsewhere = {})
        val images = ImageUrlBuilder { server.client }
        compose.setContent {
            CompositionLocalProvider(LocalImageUrls provides images) { ServerDashboardScreen({}, {}, {}, vm) }
        }
        pass(seconds = 0)
        askToStop()
        assertAsks(true)
        pass(seconds = 6)
        assertAsks(true)
        playing("High Water")
        pass(seconds = 6)
        assertAsks(false)
        assertEquals(0, server.asked("POST /Sessions/nell/Playing/Stop"))
        askToStop()
        compose.onNodeWithText("Stop").performClick()
        pass(seconds = 0)
        assertEquals(1, server.asked("POST /Sessions/nell/Playing/Stop"))
    }
}
