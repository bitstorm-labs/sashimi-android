package dev.bitstorm.sashimi.core.cast

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import okhttp3.Dns
import okhttp3.OkHttpClient
import java.io.IOException
import java.net.InetAddress

/**
 * The [CastRelay]'s way to the server: the Wi-Fi or the cable the TV is on, where names are looked up too. When the Wi-Fi
 * is weak Android gives the app mobile data instead, and a film is a lot of that.
 *
 * A server on the other side of a VPN is only found through it, so with a VPN the app's usual way is used. When that runs
 * over mobile data itself, only if the viewer allows [allowsMobileData]: otherwise it is the TV's network again, where a
 * server at home still answers.
 */
class RelayRoute(
    context: Context,
    private val allowsMobileData: () -> Boolean,
) {
    private val manager = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    /** Null is the app's usual way. Guarded by this. */
    private var last: Pair<Network?, OkHttpClient>? = null

    /** Another one after each change: a connection that is kept open would still go the old way. */
    @Synchronized
    fun client(here: InetAddress): OkHttpClient {
        val network = if (usesVpn()) null else networkOf(here)
        last?.takeIf { it.first == network }?.let { return it.second }
        val client = OkHttpClient.Builder()
        if (network != null) {
            client.socketFactory(network.socketFactory).dns(
                object : Dns {
                    override fun lookup(hostname: String): List<InetAddress> = network.getAllByName(hostname).toList()
                },
            )
        }
        return client.build().also { last = network to it }
    }

    private fun usesVpn(): Boolean {
        val usual = manager.activeNetwork?.let(manager::getNetworkCapabilities) ?: return false
        if (!usual.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return false
        return !usual.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) || allowsMobileData()
    }

    /** Looked for each time: after a moment out of reach the same Wi-Fi is another network with the same address. */
    private fun networkOf(here: InetAddress): Network {
        @Suppress("DEPRECATION")
        val all = manager.allNetworks
        return all.firstOrNull { network ->
            manager.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == false &&
                manager
                    .getLinkProperties(network)
                    ?.linkAddresses
                    .orEmpty()
                    .any { it.address == here }
        } ?: throw IOException("Not on that network any more")
    }
}
