package dev.bitstorm.sashimi.core.cast

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkAddress
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkInfo
import androidx.test.core.app.ApplicationProvider
import okhttp3.Dns
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetwork
import org.robolectric.shadows.ShadowNetworkCapabilities
import org.robolectric.shadows.ShadowNetworkInfo
import java.io.IOException
import java.net.InetAddress

/** Which network a film for the TV is fetched over. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class RelayRouteTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val manager = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val here = InetAddress.getByName("192.168.5.7")
    private var allowsMobileData = false
    private val route = RelayRoute(app) { allowsMobileData }

    @Before
    fun setUp() = shadowOf(manager).clearAllNetworks()

    /** The stand-in finds the usual one by its type, which is 0 for mobile. */
    @Suppress("DEPRECATION")
    private fun network(
        id: Int,
        address: String,
        vararg transports: Int,
        isUsual: Boolean = false,
    ): Network {
        val network = ShadowNetwork.newInstance(id)
        val type = if (isUsual) ConnectivityManager.TYPE_MOBILE else ConnectivityManager.TYPE_WIFI
        val info = ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.CONNECTED, type, 0, true, NetworkInfo.State.CONNECTED)
        shadowOf(manager).addNetwork(network, info)
        val can = ShadowNetworkCapabilities.newInstance()
        transports.forEach { shadowOf(can).addTransportType(it) }
        shadowOf(manager).setNetworkCapabilities(network, can)
        val link = LinkProperties()
        LinkProperties::class.java
            .getMethod("addLinkAddress", LinkAddress::class.java)
            .invoke(
                link,
                LinkAddress::class.java
                    .getConstructor(InetAddress::class.java, Int::class.javaPrimitiveType)
                    .newInstance(InetAddress.getByName(address), 24),
            )
        shadowOf(manager).setLinkProperties(network, link)
        if (isUsual) shadowOf(manager).setActiveNetworkInfo(info)
        return network
    }

    private fun wifi(id: Int = 1) = network(id, "192.168.5.7", NetworkCapabilities.TRANSPORT_WIFI)

    private fun OkHttpClient.isOver(network: Network) = network.socketFactory == socketFactory && dns !== Dns.SYSTEM

    private fun OkHttpClient.isUsual() = dns === Dns.SYSTEM

    @Test
    fun `with a weak Wi-Fi it is still the Wi-Fi, for the names too`() {
        val wifi = wifi()
        network(0, "10.9.9.9", NetworkCapabilities.TRANSPORT_CELLULAR, isUsual = true)
        listOf(false, true).forEach {
            allowsMobileData = it
            assertEquals(true, route.client(here).isOver(wifi))
        }
        assertSame("its connections are kept", route.client(here), route.client(here))
    }

    @Test
    fun `a server behind a VPN is reached through the VPN`() {
        wifi()
        network(0, "100.64.0.3", NetworkCapabilities.TRANSPORT_VPN, NetworkCapabilities.TRANSPORT_WIFI, isUsual = true)
        assertEquals(true, route.client(here).isUsual())
    }

    @Test
    fun `a VPN over mobile data is used only by who allows mobile data`() {
        val wifi = wifi()
        network(0, "100.64.0.3", NetworkCapabilities.TRANSPORT_VPN, NetworkCapabilities.TRANSPORT_CELLULAR, isUsual = true)
        assertEquals(true, route.client(here).isOver(wifi))
        allowsMobileData = true
        assertEquals(true, route.client(here).isUsual())
    }

    @Test
    fun `back on the Wi-Fi it is another network, and without one there is no way`() {
        wifi(1)
        val first = route.client(here)
        shadowOf(manager).clearAllNetworks()
        assertThrows(IOException::class.java) { route.client(here) }
        val again = wifi(4)
        assertNotSame(first, route.client(here))
        assertEquals(true, route.client(here).isOver(again))
    }
}
