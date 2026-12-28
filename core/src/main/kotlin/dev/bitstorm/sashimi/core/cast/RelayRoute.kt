package dev.bitstorm.sashimi.core.cast

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import okhttp3.Dns
import okhttp3.OkHttpClient
import java.io.IOException
import java.net.InetAddress

/**
 * The [CastRelay]'s way to the server: the Wi-Fi or the cable the TV is on, where names are looked up too. When the Wi-Fi
 * is weak Android gives the app mobile data instead, and a film is a lot of that.
 *
 * While there is a VPN it is the app's usual way and no other. When that runs over mobile data, only if the viewer allows
 * [allowsMobileData]: otherwise nothing is asked, and [refusals] tells.
 */
class RelayRoute(
    context: Context,
    private val allowsMobileData: () -> Boolean,
) {
    private val manager = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val _refusals = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** The server wasn't asked, as that would have taken mobile data. */
    val refusals: SharedFlow<Unit> = _refusals.asSharedFlow()

    private data class Way(
        val network: Network?,
        /** Or it is left to Android, and [network] is what that takes now. */
        val isBound: Boolean,
    )

    /** Guarded by this. */
    private var last: Pair<Way, OkHttpClient>? = null

    /** Another one after each change: a connection that is kept open would still go the old way. */
    @Synchronized
    fun client(here: InetAddress): OkHttpClient {
        val way = way(here)
        last?.takeIf { it.first == way }?.let { return it.second }
        val client =
            OkHttpClient.Builder().addNetworkInterceptor { chain ->
                // Connected, and nothing said yet.
                if (way(here) != way) throw IOException("The network has changed")
                chain.proceed(chain.request())
            }
        if (way.isBound && way.network != null) {
            client.socketFactory(way.network.socketFactory).dns(
                object : Dns {
                    override fun lookup(hostname: String): List<InetAddress> = way.network.getAllByName(hostname).toList()
                },
            )
        }
        return client.build().also { last = way to it }
    }

    /**
     * Some Android 11 devices refuse to say what a network is (b/175055271). Whether there is a VPN is then
     * unknown, so nothing is asked.
     */
    private fun way(here: InetAddress): Way =
        try {
            knownWay(here)
        } catch (e: SecurityException) {
            throw IOException("Android would not say what the network is", e)
        }

    private fun knownWay(here: InetAddress): Way {
        val usual = manager.activeNetwork

        @Suppress("DEPRECATION")
        val vpns = (manager.allNetworks.toList() + listOfNotNull(usual)).filter { it.has(NetworkCapabilities.TRANSPORT_VPN) }
        // Also one that isn't the usual way yet: Android sends the app through it from the moment it is.
        if (vpns.isEmpty()) return Way(networkOf(here), isBound = true)
        val isMobile = (vpns + listOfNotNull(usual)).any { it.has(NetworkCapabilities.TRANSPORT_CELLULAR) }
        if (isMobile && !allowsMobileData()) {
            _refusals.tryEmit(Unit)
            throw IOException("Only over mobile data")
        }
        return Way(usual, isBound = false)
    }

    private fun Network.has(transport: Int) = manager.getNetworkCapabilities(this)?.hasTransport(transport) == true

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
