package dev.bitstorm.sashimi.core.server

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import dev.bitstorm.sashimi.core.net.capabilitiesOrNull
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.nio.ByteBuffer

/** A Wi-Fi or wired network this device is on, by its own [address] there. */
class LocalNetwork(
    val address: Inet4Address,
    private val prefixLength: Int,
    /** A socket on this very network, whatever carries the device's other traffic. */
    val open: () -> DatagramSocket,
    val port: Int = JELLYFIN_PORT,
) {
    /**
     * The network's own and the general one: a network without a way to the internet has no route for
     * the general one, and some servers listen on only one of them. The network's own comes last: the
     * emulator answers from the address asked last, and Android drops an answer from 255.255.255.255.
     */
    val broadcasts: List<InetAddress> =
        listOf(inet(-1), inet(address.toInt() or mask().inv()))

    /** Whether [sender] is on this network. Answers from anywhere else are nobody's here. */
    fun contains(sender: InetAddress): Boolean = sender is Inet4Address && (sender.toInt() xor address.toInt()) and mask() == 0

    private fun mask(): Int = if (prefixLength == 0) 0 else -1 shl (32 - prefixLength)

    private companion object {
        const val JELLYFIN_PORT = 7359

        fun Inet4Address.toInt(): Int = ByteBuffer.wrap(getAddress()).int

        fun inet(address: Int): InetAddress = InetAddress.getByAddress(ByteBuffer.allocate(4).putInt(address).array())
    }
}

/**
 * The networks a search asks on. Mobile data has no servers to find, and a VPN is left out and gone
 * round, so the question never leaves the house.
 *
 * The person is asked for nothing up to a target SDK of 36: INTERNET covers the local network. From
 * 37 on, Android asks for ACCESS_LOCAL_NETWORK, for this and for every other request to a server at
 * home. A multicast lock isn't needed either: the answers come to this device alone.
 */
fun localNetworks(context: Context): List<LocalNetwork> {
    val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    // A list of them all is what is wanted, once: the callbacks that replace it are for following changes.
    @Suppress("DEPRECATION")
    val all = manager.allNetworks
    return all.filter { manager.capabilitiesOrNull(it)?.isLocal() == true }.flatMap { network ->
        manager
            .getLinkProperties(network)
            ?.linkAddresses
            .orEmpty()
            .mapNotNull { link ->
                // 169.254: no network gave this device an address. 31 and 32 have no room for a server.
                val address = (link.address as? Inet4Address)?.takeUnless { it.isLinkLocalAddress || link.prefixLength > 30 }
                address?.let { LocalNetwork(it, link.prefixLength, open = { socketOn(network) }) }
            }
    }
}

private fun NetworkCapabilities.isLocal(): Boolean =
    hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) &&
        (hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))

private fun socketOn(network: Network): DatagramSocket {
    val socket = DatagramSocket()
    try {
        network.bindSocket(socket)
        socket.broadcast = true
        return socket
    } catch (e: Exception) {
        socket.close()
        throw e
    }
}
