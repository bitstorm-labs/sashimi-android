package dev.bitstorm.sashimi.ui.player

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PlayerLifecycleTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `stopping leaves and starting returns, whatever the activity says about picture-in-picture`() {
        val events = mutableListOf<String>()
        val owner =
            object : LifecycleOwner {
                override val lifecycle = LifecycleRegistry(this)
            }
        compose.runOnUiThread { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        compose.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                WhileOutOfSight(onLeft = { events += "left" }, onBack = { events += "back" })
            }
        }
        compose.waitForIdle()
        events.clear()
        // A picture-in-picture window: paused, and still on screen.
        compose.runOnUiThread { owner.lifecycle.currentState = Lifecycle.State.STARTED }
        assertEquals(emptyList<String>(), events)
        compose.runOnUiThread { owner.lifecycle.currentState = Lifecycle.State.CREATED }
        compose.runOnUiThread { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        assertEquals(listOf("left", "back"), events)
    }

    @Test
    fun `dark mode switching on during picture-in-picture isn't leaving, and locking the screen is`() {
        assertEquals(false, hasLeft(inPictureInPicture = true, isChangingConfigurations = true))
        assertEquals(true, hasLeft(inPictureInPicture = true, isChangingConfigurations = false))
        assertEquals(true, hasLeft(inPictureInPicture = false, isChangingConfigurations = false))
    }

    @Test
    fun `starting over happens once, also when Android restores the route`() {
        val seen = mutableListOf<Boolean>()
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            val startOver = rememberStartOver(requested = true)
            LaunchedEffect(Unit) {
                seen += startOver.value
                startOver.value = false
            }
        }
        compose.waitForIdle()
        restoration.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        assertEquals(listOf(true, false), seen)
    }
}
