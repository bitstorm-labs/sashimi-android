package dev.bitstorm.sashimi.core.server

import android.app.Application
import android.net.ConnectivityManager
import android.net.LinkAddress
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkCapabilities.NET_CAPABILITY_NOT_VPN
import android.net.NetworkCapabilities.TRANSPORT_CELLULAR
import android.net.NetworkCapabilities.TRANSPORT_ETHERNET
import android.net.NetworkCapabilities.TRANSPORT_VPN
import android.net.NetworkCapabilities.TRANSPORT_WIFI
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetwork
import org.robolectric.shadows.ShadowNetworkCapabilities
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter.from
import java.net.Inet4Address
import java.net.InetAddress

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LocalNetworkTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val manager = shadowOf(app.getSystemService(ConnectivityManager::class.java))

    @Before
    fun offline() = manager.clearAllNetworks()

    private val added = mutableMapOf<Int, Network>()

    private fun network(
        id: Int,
        transports: List<Int>,
        addresses: List<String>,
        isVpn: Boolean = false,
    ) {
        val network: Network = ShadowNetwork.newInstance(id)
        val capabilities: NetworkCapabilities = ShadowNetworkCapabilities.newInstance()
        transports.forEach { shadowOf(capabilities).addTransportType(it) }
        if (isVpn) {
            shadowOf(capabilities).removeCapability(NET_CAPABILITY_NOT_VPN)
        } else {
            shadowOf(capabilities).addCapability(NET_CAPABILITY_NOT_VPN)
        }
        val links = LinkProperties()
        for (address in addresses) {
            val link = ReflectionHelpers.callConstructor(LinkAddress::class.java, from(String::class.java, address))
            ReflectionHelpers.callInstanceMethod<Boolean>(links, "addLinkAddress", from(LinkAddress::class.java, link))
        }
        manager.addNetwork(network, null)
        added[id] = network
        manager.setNetworkCapabilities(network, capabilities)
        manager.setLinkProperties(network, links)
    }

    private fun broadcasts() = localNetworks(app).map { it.broadcasts.last().hostAddress }

    @Test
    fun `Wi-Fi and wired networks are asked, each on its own`() {
        network(1, listOf(TRANSPORT_WIFI), listOf("fe80::1/64", "2001:db8::2/64", "192.0.2.5/24"))
        network(2, listOf(TRANSPORT_ETHERNET), listOf("10.1.2.3/8"))
        assertEquals(listOf("10.255.255.255", "192.0.2.255"), broadcasts().sortedBy { it })
    }

    @Test
    fun `mobile data and a VPN over Wi-Fi are never asked`() {
        network(1, listOf(TRANSPORT_CELLULAR), listOf("10.9.9.9/24"))
        network(2, listOf(TRANSPORT_VPN, TRANSPORT_WIFI), listOf("10.8.0.2/24"), isVpn = true)
        assertEquals(emptyList<String>(), broadcasts())
        network(3, listOf(TRANSPORT_WIFI), listOf("192.0.2.5/24"))
        assertEquals(listOf("192.0.2.255"), broadcasts())
    }

    @Test
    fun `a network without an IPv4 address of its own has nobody to ask`() {
        network(1, listOf(TRANSPORT_WIFI), listOf("2001:db8::2/64", "169.254.3.4/16", "192.0.2.1/32"))
        assertEquals(emptyList<String>(), broadcasts())
    }

    /** Else a VPN, or mobile data where the Wi-Fi has no internet, would carry the question. */
    @Test
    fun `the socket is on the network it asks`() {
        network(1, listOf(TRANSPORT_WIFI), listOf("192.0.2.5/24"))
        network(2, listOf(TRANSPORT_CELLULAR), listOf("10.9.9.9/24"))
        localNetworks(app).single().open().use {
            assertTrue(shadowOf(added.getValue(1)).isSocketBound(it))
            assertFalse(shadowOf(added.getValue(2)).isSocketBound(it))
            assertTrue(it.broadcast)
        }
    }

    @Test
    fun `who is on a network`() {
        fun inet(address: String) = InetAddress.getByName(address)
        val network = LocalNetwork(inet("192.168.5.77") as Inet4Address, 22, open = { error("not opened") })
        assertEquals(listOf("255.255.255.255", "192.168.7.255"), network.broadcasts.map { it.hostAddress })
        assertTrue(network.contains(inet("192.168.4.1")))
        assertTrue(network.contains(inet("192.168.7.254")))
        assertFalse(network.contains(inet("192.168.8.1")))
        assertFalse(network.contains(inet("198.51.100.1")))
        assertFalse(network.contains(inet("2001:db8::1")))
    }
}
