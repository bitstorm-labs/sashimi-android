package dev.bitstorm.sashimi

import dev.bitstorm.sashimi.core.server.LocalNetwork
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import kotlin.concurrent.thread

/** A made-up Jellyfin that answers a search for servers, on this machine alone. */
class JellyfinOnLan(
    name: String,
    port: Int = 8096,
    path: String = "",
) : AutoCloseable {
    private val socket = DatagramSocket(0, HERE)

    @Volatile
    var questions = 0
        private set

    /** A network with nothing on it but this. */
    val network = LocalNetwork(HERE, prefixLength = 32, open = { DatagramSocket() }, port = socket.localPort)

    init {
        val answer = """{"Address":"http://192.0.2.1:$port$path","Id":"$name","Name":"$name"}""".toByteArray()
        thread(isDaemon = true) {
            val packet = DatagramPacket(ByteArray(100), 100)
            while (!socket.isClosed) {
                runCatching {
                    socket.receive(packet)
                    questions++
                    socket.send(DatagramPacket(answer, answer.size, packet.socketAddress))
                }
            }
        }
    }

    override fun close() = socket.close()

    private companion object {
        val HERE = InetAddress.getByName("127.0.0.1") as Inet4Address
    }
}
