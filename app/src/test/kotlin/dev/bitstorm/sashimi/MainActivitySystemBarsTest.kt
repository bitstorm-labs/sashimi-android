package dev.bitstorm.sashimi

import android.app.Application
import androidx.core.view.WindowCompat
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class MainActivitySystemBarsTest {
    private fun `the clock and icons are light`() {
        val window =
            Robolectric
                .buildActivity(MainActivity::class.java)
                .create()
                .get()
                .window
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        assertFalse("status bar", bars.isAppearanceLightStatusBars)
        assertFalse("navigation bar", bars.isAppearanceLightNavigationBars)
    }

    @Test
    @Config(sdk = [34], application = Application::class, qualifiers = "notnight")
    fun `they can be seen on a phone with a light theme`() = `the clock and icons are light`()

    @Test
    @Config(sdk = [34], application = Application::class, qualifiers = "night")
    fun `and on one with a dark theme`() = `the clock and icons are light`()
}
