package dev.bitstorm.sashimi.core.downloads

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.test.core.app.ApplicationProvider
import dev.bitstorm.sashimi.core.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities

/** A network as Android describes it. */
internal enum class TestNetwork(
    val transport: Int,
    vararg val capabilities: Int,
) {
    WIFI(
        NetworkCapabilities.TRANSPORT_WIFI,
        NetworkCapabilities.NET_CAPABILITY_NOT_METERED,
        NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING,
    ),
    CABLE(
        NetworkCapabilities.TRANSPORT_ETHERNET,
        NetworkCapabilities.NET_CAPABILITY_NOT_METERED,
        NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING,
    ),
    HOTSPOT(NetworkCapabilities.TRANSPORT_WIFI, NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING),
    ROAMING_WIFI(NetworkCapabilities.TRANSPORT_WIFI, NetworkCapabilities.NET_CAPABILITY_NOT_METERED),
    MOBILE(NetworkCapabilities.TRANSPORT_CELLULAR, NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING),
    UNLIMITED_MOBILE(
        NetworkCapabilities.TRANSPORT_CELLULAR,
        NetworkCapabilities.NET_CAPABILITY_NOT_METERED,
        NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING,
    ),
    ROAMING(NetworkCapabilities.TRANSPORT_CELLULAR),
    ;

    companion object {
        /** Puts the device on [network], or on none. */
        fun use(
            context: Context,
            network: TestNetwork?,
        ) {
            val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val described = ShadowNetworkCapabilities.newInstance()
            if (network != null) {
                shadowOf(described).addTransportType(network.transport)
                shadowOf(described).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                network.capabilities.forEach { shadowOf(described).addCapability(it) }
            }
            for (it in listOf(NetworkCapabilities.NET_CAPABILITY_NOT_METERED, NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING)) {
                if (network == null || it !in network.capabilities) shadowOf(described).removeCapability(it)
            }
            shadowOf(connectivity).setNetworkCapabilities(connectivity.activeNetwork, described)
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DownloadNetworkRuleTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun waits(allowsMobileData: Boolean): Map<TestNetwork?, DownloadWait?> {
        val monitor = NetworkMonitor(context)
        return (TestNetwork.entries + null).associateWith {
            TestNetwork.use(context, it)
            monitor.refresh()
            DownloadNetworkRule.wait(allowsMobileData, monitor.isOnline.value, monitor.isFree.value)
        }
    }

    @Test
    fun `with mobile data allowed only having no network holds a download up`() =
        assertEquals(mapOf(null to DownloadWait.NETWORK), waits(allowsMobileData = true).filterValues { it != null })

    @Test
    fun `without it only Wi-Fi or a cable will do that costs nothing`() {
        val waits = waits(allowsMobileData = false)
        assertEquals(setOf(TestNetwork.WIFI, TestNetwork.CABLE), waits.filterValues { it == null }.keys)
        assertEquals(DownloadWait.NETWORK, waits[null])
        assertEquals(5, waits.values.count { it == DownloadWait.WIFI })
    }

    @Test
    fun `an app that is updated goes on as before until somebody changes it`() {
        val prefs = context.getSharedPreferences(AppSettings.PREFS, Context.MODE_PRIVATE)
        prefs
            .edit()
            .clear()
            .putBoolean("showQualityBadges", false)
            .commit()
        val settings = AppSettings(context)
        assertTrue(settings.downloadOverMobileData.value)
        assertFalse(settings.deleteDownloadsAfterWatching.value)

        var synced = 0
        settings.onSyncedSettingChanged = { synced++ }
        settings.setDownloadOverMobileData(false)
        settings.setDeleteDownloadsAfterWatching(true)
        assertEquals("for this device only", 0, synced)
        val again = AppSettings(context)
        assertFalse(again.downloadOverMobileData.value)
        assertTrue(again.deleteDownloadsAfterWatching.value)
        prefs.edit().clear().commit()
    }
}
