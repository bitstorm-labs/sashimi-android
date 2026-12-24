package dev.bitstorm.sashimi

import android.app.Application
import android.graphics.Color
import androidx.core.view.WindowCompat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class MainActivitySystemBarsTest {
    private fun window() =
        Robolectric
            .buildActivity(MainActivity::class.java)
            .create()
            .get()
            .window

    private fun `the clock and icons are light`() {
        val window = window()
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

    /** Up to Android 9 the app draws the bar's background itself; a title's picture runs up under it. */
    @Test
    @Suppress("DEPRECATION")
    @Config(sdk = [28], application = Application::class, qualifiers = "notnight")
    fun `nothing is drawn behind them on Android 9`() {
        `the clock and icons are light`()
        assertEquals(Color.TRANSPARENT, window().statusBarColor)
    }
}
