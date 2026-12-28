package dev.bitstorm.sashimi.core.net

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import dev.bitstorm.sashimi.core.cast.RelayRoute
import dev.bitstorm.sashimi.core.downloads.NetworkMonitor
import dev.bitstorm.sashimi.core.playback.LinkKind
import dev.bitstorm.sashimi.core.server.localNetworks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowConnectivityManager
import java.io.IOException
import java.net.InetAddress

/** Android 11 as shipped on some devices: asking what a network can do throws (b/163342798). */
@Implements(ConnectivityManager::class)
class RefusingConnectivityManager : ShadowConnectivityManager() {
    @Implementation
    override fun getNetworkCapabilities(network: Network?): NetworkCapabilities = throw SecurityException("refused")
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [RefusingConnectivityManager::class])
class RefusedCapabilitiesTest {
    private val context = RuntimeEnvironment.getApplication()

    @Test
    fun `there is a network, so the app is online, and nothing optional is assumed of it`() {
        val monitor = NetworkMonitor(context)
        monitor.refresh()

        assertTrue(monitor.isOnline.value)
        assertTrue(monitor.isMetered.value)
        assertFalse(monitor.isFree.value)
        assertEquals(LinkKind.METERED, monitor.linkKind())
    }

    @Test
    fun `no network is searched for servers`() {
        assertTrue(localNetworks(context).isEmpty())
    }

    @Test
    fun `the relay asks nothing rather than guess whether there is a VPN`() {
        val route = RelayRoute(context) { false }

        assertThrows(IOException::class.java) { route.client(InetAddress.getByName("192.0.2.1")) }
    }
}
