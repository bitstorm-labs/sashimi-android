package dev.bitstorm.sashimi.core.server

import dev.bitstorm.sashimi.core.server.LocalServerSearch.Status
import dev.bitstorm.sashimi.core.session.ServerConfig
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URISyntaxException

/** A Jellyfin server that answered on this network. Anyone there can answer, with any [name]: only a suggestion. */
data class FoundServer(
    val name: String,
    val url: String,
    /** What it says its Jellyfin id is. */
    val id: String,
) {
    /** For the screen: where it is, whatever it calls itself. */
    val address: String get() = url.substringAfter("://")

    /**
     * What to say beside it when its name alone doesn't tell it from others: those [found] with it, and those
     * [saved]. A saved server found at another address is most often the same one, reached from outside
     * till now, so this only says where that is. An id that differs is said, one that is the same proves nothing.
     */
    fun notes(
        found: List<FoundServer>,
        saved: List<ServerConfig>,
    ): List<String> {
        val alike = saved.filter { it.name.sameNameAs(name) }
        val here = alike.filter { it.url.trimEnd('/').equals(url, ignoreCase = true) }
        val other = (here.ifEmpty { alike }).firstOrNull()
        val hasOtherId = other?.jellyfinId.let { it != null && it != id }
        return listOfNotNull(
            when {
                other == null -> null
                here.isEmpty() ->
                    "Same name as your saved server at ${other.url.trimEnd('/').substringAfter("://")}" +
                        if (hasOtherId) ", but a different server" else ""
                hasOtherId -> "Same name and address as your saved server, but a different server"
                else -> null
            },
            "Another server here has the same name".takeIf { found.count { it.name.sameNameAs(name) } > 1 },
        )
    }
}

private fun String.sameNameAs(other: String) = plainName(this).equals(plainName(other), ignoreCase = true)

data class LocalServerSearch(
    val status: Status = Status.IDLE,
    val servers: List<FoundServer> = emptyList(),
) {
    enum class Status {
        /** Nobody asked for a search yet, or it was stopped. */
        IDLE,
        SEARCHING,
        FINISHED,

        /** On neither Wi-Fi nor a wired network. */
        NO_NETWORK,

        /** The question could not be sent, as with a VPN that keeps apps off the local network. */
        BLOCKED,
    }
}

/**
 * Finds Jellyfin servers the way Jellyfin offers it, like the Apple TV app: a broadcast on UDP 7359,
 * answered with a line of JSON. Broadcasts are IPv4 only and stay on the local network.
 *
 * The question holds nothing about this app or its person, and an answer is only listed: nothing
 * connects to a server until somebody picks it.
 */
class LocalServerFinder(
    private val scope: CoroutineScope,
    private val networks: () -> List<LocalNetwork>,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val listensMs: Long = 3_000,
) {
    private val _search = MutableStateFlow(LocalServerSearch())
    val search: StateFlow<LocalServerSearch> = _search.asStateFlow()

    private var job: Job? = null

    /** Looks once, for three seconds. Servers are listed as they answer. */
    fun start() {
        if (_search.value.status == Status.SEARCHING) return
        _search.value = LocalServerSearch(Status.SEARCHING)
        job =
            scope.launch {
                val status = withContext(io) { ask() }
                _search.update { it.copy(status = status) }
            }
    }

    /** What was found stays listed. */
    fun stop() {
        job?.cancel()
        _search.update { if (it.status == Status.SEARCHING) it.copy(status = Status.IDLE) else it }
    }

    fun clear() {
        stop()
        _search.value = LocalServerSearch()
    }

    private suspend fun ask(): Status =
        coroutineScope {
            val networks = networks()
            val asked = networks.map { async { ask(it) } }.awaitAll()
            when {
                networks.isEmpty() -> Status.NO_NETWORK
                asked.any { it } -> Status.FINISHED
                else -> Status.BLOCKED
            }
        }

    /** False when the question never got out. */
    private fun CoroutineScope.ask(network: LocalNetwork): Boolean {
        var isAsked = false
        try {
            network.open().use { socket ->
                val start = System.nanoTime()
                val answer = DatagramPacket(ByteArray(MAX_ANSWER), MAX_ANSWER)
                var questions = 0
                while (isActive) {
                    val elapsed = (System.nanoTime() - start) / 1_000_000
                    if (elapsed >= listensMs) break
                    // More than once: Wi-Fi loses broadcasts.
                    if (questions < QUESTIONS && elapsed >= questions * listensMs / QUESTIONS) {
                        questions++
                        if (socket.ask(network)) isAsked = true
                    }
                    socket.soTimeout = TICK_MS
                    answer.length = MAX_ANSWER
                    try {
                        socket.receive(answer)
                    } catch (_: SocketTimeoutException) {
                        continue
                    }
                    if (!network.contains(answer.address)) continue
                    foundServer(String(answer.data, 0, answer.length), answer.address.hostAddress.orEmpty())?.let(::add)
                }
            }
        } catch (_: IOException) {
            // The network went away, or was closed to this app: [isAsked] says whether anything was heard at all.
        }
        return isAsked
    }

    private fun DatagramSocket.ask(network: LocalNetwork): Boolean =
        network.broadcasts.count { to ->
            try {
                send(DatagramPacket(QUESTION, QUESTION.size, InetSocketAddress(to, network.port)))
                true
            } catch (_: IOException) {
                false // One of the two can have no route.
            }
        } > 0

    /**
     * Told apart by address and not by Jellyfin's id: servers copied from one another share an id, and an
     * answer with somebody else's would hide theirs.
     */
    private fun add(server: FoundServer) =
        _search.update { now ->
            val isNew = now.status == Status.SEARCHING && now.servers.none { it.url == server.url } && now.servers.size < MAX_SERVERS
            if (isNew) now.copy(servers = now.servers + server) else now
        }

    private companion object {
        val QUESTION = "Who is JellyfinServer?".toByteArray()
        const val QUESTIONS = 3
        const val TICK_MS = 100
        const val MAX_ANSWER = 2_048

        /** Nobody has more, and an endless list would be somebody's doing. */
        const val MAX_SERVERS = 20
    }
}

@Serializable
private class DiscoveryAnswer(
    @SerialName("Id") val id: String,
    @SerialName("Name") val name: String,
    @SerialName("Address") val address: String? = null,
)

private val answers = Json { ignoreUnknownKeys = true }

/**
 * The server behind an answer from [sender], or null when it isn't Jellyfin's.
 *
 * The answer's own address is whatever its owner set, often a name for the internet: only its port is
 * used, so an answer never leads to another machine. http, because that is what Jellyfin serves on a
 * local network. A port given for https doesn't speak it, so then Jellyfin's usual one.
 */
internal fun foundServer(
    answer: String,
    sender: String,
): FoundServer? {
    val server =
        try {
            answers.decodeFromString<DiscoveryAnswer>(answer)
        } catch (_: IllegalArgumentException) {
            return null
        }
    if (server.id.isBlank()) return null
    val url = "http://$sender:${httpPort(server.address) ?: DEFAULT_PORT}"
    if (url.toHttpUrlOrNull() == null) return null
    return FoundServer(plainName(server.name).ifEmpty { "Jellyfin" }, url, server.id)
}

/** On one line and in the order it is read: a name can't pass for something else on the screen. */
private fun plainName(name: String): String =
    name
        .map { if (it.isISOControl() || it.category in INVISIBLE) ' ' else it }
        .joinToString("")
        .trim()
        .replace(Regex("\\s+"), " ")
        .take(MAX_NAME)

private fun httpPort(address: String?): Int? {
    if (address == null) return null
    val uri =
        try {
            URI(if ("://" in address) address else "http://$address")
        } catch (_: URISyntaxException) {
            return null
        }
    return uri.port.takeIf { uri.scheme.equals("http", ignoreCase = true) && it in 1..65_535 }
}

private val INVISIBLE = setOf(CharCategory.FORMAT, CharCategory.LINE_SEPARATOR, CharCategory.PARAGRAPH_SEPARATOR)
private const val DEFAULT_PORT = 8096
private const val MAX_NAME = 60
