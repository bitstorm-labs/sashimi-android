package dev.bitstorm.sashimi.core.themesong

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.bitstorm.sashimi.core.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** "Play theme songs" is off on a phone and on on a tablet until the user picks (B9, #349). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ThemeSongDefaultTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun prefs() = context.getSharedPreferences(AppSettings.PREFS, Context.MODE_PRIVATE)

    @Before
    fun clear() {
        prefs().edit().clear().commit()
    }

    @Test
    fun `unset, a phone defaults off`() {
        assertFalse(ThemeSongPolicy.settingOn(stored = null, isCompactWidth = true))
    }

    @Test
    fun `unset, a tablet or TV defaults on`() {
        assertTrue(ThemeSongPolicy.settingOn(stored = null, isCompactWidth = false))
    }

    @Test
    fun `an explicit choice wins on every window`() {
        for (compact in listOf(true, false)) {
            assertTrue(ThemeSongPolicy.settingOn(stored = true, isCompactWidth = compact))
            assertFalse(ThemeSongPolicy.settingOn(stored = false, isCompactWidth = compact))
        }
    }

    @Test
    fun `a fresh install has no stored choice`() {
        val settings = AppSettings(context)
        assertNull(settings.themeSongsEnabled.value)
        assertFalse(settings.isStored("themeSongsEnabled"))
    }

    @Test
    fun `a choice already stored by the old code survives, on or off`() {
        // The old setter wrote exactly this; the old unset default (on) was never written.
        prefs().edit().putBoolean("themeSongsEnabled", true).commit()
        assertEquals(true, AppSettings(context).themeSongsEnabled.value)
        prefs().edit().putBoolean("themeSongsEnabled", false).commit()
        assertEquals(false, AppSettings(context).themeSongsEnabled.value)
    }

    @Test
    fun `flipping the toggle stores an explicit choice that outlives a restart`() {
        val settings = AppSettings(context)
        // The toggle shows the effective value (off on a phone); flipping it stores ON.
        settings.setThemeSongsEnabled(!ThemeSongPolicy.settingOn(settings.themeSongsEnabled.value, isCompactWidth = true))

        assertEquals(true, settings.themeSongsEnabled.value)
        assertEquals(true, AppSettings(context).themeSongsEnabled.value)
        assertTrue(settings.isStored("themeSongsEnabled"))
    }
}
