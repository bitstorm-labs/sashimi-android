package dev.bitstorm.sashimi.core.server

import dev.bitstorm.sashimi.core.server.LocalServerSearch.Status
import dev.bitstorm.sashimi.core.server.ServerKind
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

    /** The machine that answered. */
    internal val host: String get() = address.substringBefore(':')

    /**
     * What to say beside it when its name alone doesn't tell it from others: those [found] with it, and those
     * [saved]. A saved server found at another address is most often the same one, reached from outside
     * till now, so this only says where that is. An id that differs is said, one that is the same proves nothing.
     */
    fun notes(
        found: List<FoundServer>,
        saved: List<ServerConfig>,
    ): List<ServerNote> {
        val alike = saved.filter { it.kind == ServerKind.JELLYFIN && it.name.sameNameAs(name) }
        val here = alike.filter { it.url.trimEnd('/').equals(url, ignoreCase = true) }
        val other = (here.ifEmpty { alike }).firstOrNull()
        val hasOtherId = other?.jellyfinId.let { it != null && it != id }
        return listOfNotNull(
            when {
                other == null -> null
                here.isEmpty() -> ServerNote.SavedAt(other.url.trimEnd('/').substringAfter("://"), hasOtherId)
                hasOtherId -> ServerNote.SavedHereButDifferent
                else -> null
            },
            ServerNote.SameNameHere.takeIf { found.count { it.name.sameNameAs(name) } > 1 },
        )
    }
}

/** Something to say beside a found server. */
sealed interface ServerNote {
    /** A saved server has its name, at [address]. [isDifferentServer]: and it isn't that one. */
    data class SavedAt(
        val address: String,
        val isDifferentServer: Boolean,
    ) : ServerNote

    /** A saved server has its name and address, and it isn't that one. */
    data object SavedHereButDifferent : ServerNote

    /** Another one that was found has the same name. */
    data object SameNameHere : ServerNote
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
 * Finds Jellyfin servers the way Jellyfin offers it: a broadcast on UDP 7359,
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

    /** What was found stays listed, and nothing is added. */
    @Synchronized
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
                    foundServer(String(answer.data, 0, answer.length), answer.address.hostAddress.orEmpty())?.let { add(it) }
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

    /** Told apart by address and not by Jellyfin's id, which servers copied from one another share. */
    @Synchronized
    private fun CoroutineScope.add(server: FoundServer) {
        // Stopped while this answer came in: the list may be the next search's by now.
        if (!isActive) return
        _search.update { now ->
            val isNew =
                now.servers.none { it.url == server.url } &&
                    now.servers.count { it.host == server.host } < MAX_PER_SENDER &&
                    now.servers.size < MAX_SERVERS
            if (isNew) now.copy(servers = now.servers + server) else now
        }
    }

    private companion object {
        val QUESTION = "Who is JellyfinServer?".toByteArray()
        const val QUESTIONS = 3
        const val TICK_MS = 100
        const val MAX_ANSWER = 2_048

        /** Nobody has more, and an endless list would be somebody's doing. */
        const val MAX_SERVERS = 20

        /** So that one machine can't fill the list and keep the others out. */
        const val MAX_PER_SENDER = 4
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
 * The answer's own address is whatever its owner set, often a name for the internet: only its port and
 * its path are used, so an answer never leads to another machine. http, because that is what Jellyfin
 * serves on a local network. A port given for https doesn't speak it, so then Jellyfin's usual one.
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
    val address = server.address?.let(::uriOf)
    val url = "http://$sender:${address?.httpPort() ?: DEFAULT_PORT}${address?.plainPath().orEmpty()}"
    if (url.toHttpUrlOrNull() == null) return null
    return FoundServer(plainName(server.name).ifEmpty { "Jellyfin" }, url, server.id)
}

private fun uriOf(address: String): URI? =
    try {
        URI(if ("://" in address) address else "http://$address")
    } catch (_: URISyntaxException) {
        null
    }

private fun URI.httpPort(): Int? = port.takeIf { scheme.equals("http", ignoreCase = true) && it in 1..65_535 }

/** The base path a server can have, as in "/jellyfin". One with anything unusual in it is left out. */
private fun URI.plainPath(): String? =
    rawPath
        ?.trimEnd('/')
        ?.takeIf { it.length <= MAX_PATH && PLAIN_PATH.matches(it) && it.split('/').none { part -> part == "." || part == ".." } }

/** On one line and in the order it is read: a name can't pass for something else on the screen. */
private fun plainName(name: String): String {
    val points = name.codePoints().toArray()
    val plain = StringBuilder()
    var marks = 0
    points.forEachIndexed { i, point ->
        val isMark = point.isMark
        marks = if (isMark) marks + 1 else 0
        when {
            point == JOINER && points.joinsEmojiAt(i) -> plain.appendCodePoint(point)
            point.isHidden -> plain.append(' ')
            // On nothing, or piled up over the lines above.
            isMark && (marks > MAX_MARKS || plain.isEmpty() || plain.last() == ' ') -> Unit
            else -> plain.appendCodePoint(point)
        }
    }
    return plain
        .trim()
        .replace(Regex("\\s+"), " ")
        .takeWhole(MAX_NAME)
        .trimEnd()
}

/** At most [max] long, without half an emoji or a letter that lost its accent at the end. */
private fun String.takeWhole(max: Int): String {
    if (length <= max) return this
    var end = 0
    var next = 0
    var previous = 0
    var isHalfFlag = false
    while (next <= max) {
        val point = codePointAt(next)
        val isFlag = point in FLAG_LETTERS
        val goesOn = point.isMark || point == JOINER || point in SKIN_TONES || previous == JOINER || (isFlag && isHalfFlag)
        if (!goesOn) end = next
        isHalfFlag = isFlag && !isHalfFlag
        previous = point
        next += Character.charCount(point)
    }
    return take(end)
}

private val Int.isMark: Boolean
    get() = Character.getType(this).toByte().let { it == Character.NON_SPACING_MARK || it == Character.ENCLOSING_MARK }

private val Int.isHidden: Boolean
    get() = Character.isISOControl(this) || Character.getType(this).toByte() in INVISIBLE || this in BLANK_LETTERS

private fun IntArray.joinsEmojiAt(index: Int): Boolean {
    val before = getOrNull(index - 1) ?: return false
    val after = getOrNull(index + 1) ?: return false
    return (before.isSymbol || before in SKIN_TONES || before == EMOJI_STYLE) && after.isSymbol
}

private val Int.isSymbol: Boolean get() = Character.getType(this).toByte() == Character.OTHER_SYMBOL

private val INVISIBLE =
    setOf(Character.FORMAT, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR, Character.SURROGATE, Character.UNASSIGNED)

/** Letters and marks by their category, but there is nothing to see. */
private val BLANK_LETTERS = setOf(0x034F, 0x115F, 0x1160, 0x17B4, 0x17B5, 0x2800, 0x3164, 0xFFA0)
private val SKIN_TONES = 0x1F3FB..0x1F3FF
private val FLAG_LETTERS = 0x1F1E6..0x1F1FF
private const val JOINER = 0x200D
private const val EMOJI_STYLE = 0xFE0F
private const val DEFAULT_PORT = 8096
private const val MAX_NAME = 60

/** No writing puts more on one letter. */
private const val MAX_MARKS = 3
private const val MAX_PATH = 100
private val PLAIN_PATH = Regex("(/[A-Za-z0-9._~-]+)+")
