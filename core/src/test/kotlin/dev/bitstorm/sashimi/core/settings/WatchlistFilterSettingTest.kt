package dev.bitstorm.sashimi.core.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WatchlistFilterSettingTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun `All or Available is remembered for the device, whoever is signed in, and isn't synced`() {
        var account = "one/alice"
        val settings = AppSettings(context, account = { account })
        settings.accountChanged()
        val synced = mutableListOf<String>()
        settings.onSyncedSettingChanged = synced::add
        assertFalse(settings.watchlistAvailableOnly.value)

        settings.setWatchlistAvailableOnly(true)
        account = "two/bob"
        settings.accountChanged()
        assertTrue(settings.watchlistAvailableOnly.value)
        assertTrue(AppSettings(context).watchlistAvailableOnly.value)
        assertEquals(emptyList<String>(), synced)
    }
}
