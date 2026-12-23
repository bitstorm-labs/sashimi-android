package dev.bitstorm.sashimi

import android.app.Application
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MainActivityPipTest {
    @Test
    fun `an activity built again in picture-in-picture knows that it is`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java)
        activity.get().enterPictureInPictureMode()
        assertTrue(
            activity
                .create()
                .get()
                .isInPip.value,
        )
    }

    @Test
    fun `an ordinary start is not in picture-in-picture`() =
        assertFalse(
            Robolectric
                .buildActivity(MainActivity::class.java)
                .create()
                .get()
                .isInPip.value,
        )
}
