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
import dev.bitstorm.sashimi.core.server.LocalNetwork
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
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
import java.net.Inet4Address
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
    fun `with a VPN it is the usual way`() {
        wifi()
        network(0, "100.64.0.3", NetworkCapabilities.TRANSPORT_VPN, NetworkCapabilities.TRANSPORT_WIFI, isUsual = true)
        assertEquals(true, route.client(here).isUsual())
    }

    @Test
    fun `with a VPN that isn't the usual way yet it isn't the Wi-Fi either`() {
        network(0, "192.168.5.7", NetworkCapabilities.TRANSPORT_WIFI, isUsual = true)
        assertEquals(false, route.client(here).isUsual())
        network(5, "100.64.0.3", NetworkCapabilities.TRANSPORT_VPN, NetworkCapabilities.TRANSPORT_WIFI)
        assertEquals(true, route.client(here).isUsual())
        network(6, "100.64.0.4", NetworkCapabilities.TRANSPORT_VPN, NetworkCapabilities.TRANSPORT_CELLULAR)
        assertThrows(IOException::class.java) { route.client(here) }
    }

    private fun ask(
        client: OkHttpClient,
        server: MockWebServer,
    ) = client.newCall(Request.Builder().url(server.url("/")).build()).execute().use { it.code }

    @Test
    fun `a VPN over mobile data is used only by who allows mobile data, and the server isn't asked otherwise`() {
        val refused = mutableListOf<Unit>()
        val scope = CoroutineScope(Dispatchers.Unconfined)
        scope.launch { route.refusals.collect(refused::add) }
        val local = InetAddress.getByName("127.0.0.1") as Inet4Address
        wifi()
        network(0, "100.64.0.3", NetworkCapabilities.TRANSPORT_VPN, NetworkCapabilities.TRANSPORT_CELLULAR, isUsual = true)
        MockWebServer().use { server ->
            server.dispatcher =
                object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest) = MockResponse().setBody("#EXTM3U\n#EXT-X-ENDLIST\n")
                }
            server.start(local, 0)
            CastRelay.start(local, listOf(LocalNetwork(local, 8, open = { error("Not for this") })), route::client)!!.use { relay ->
                val url = relay.serve(CastSource(server.url("/x.m3u8").toString()))!!

                fun status() = OkHttpClient().newCall(Request.Builder().url(url).build()).execute().use { it.code }
                assertEquals(502, status())
                assertEquals(0, server.requestCount)
                assertEquals(1, refused.size)

                allowsMobileData = true
                assertEquals(200, status())
                assertEquals(1, server.requestCount)
                assertEquals(1, refused.size)
            }
        }
        scope.cancel()
    }

    @Test
    fun `nothing is asked on the way there was, once it is another`() {
        network(0, "100.64.0.3", NetworkCapabilities.TRANSPORT_VPN, NetworkCapabilities.TRANSPORT_WIFI, isUsual = true)
        MockWebServer().use { server ->
            server.enqueue(MockResponse())
            val client = route.client(here)
            assertEquals(200, ask(client, server))
            shadowOf(manager).clearAllNetworks()
            wifi()
            assertThrows(IOException::class.java) { ask(client, server) }
            assertEquals(1, server.requestCount)
        }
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
