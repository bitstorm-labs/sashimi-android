package dev.bitstorm.sashimi.core.plex

import dev.bitstorm.sashimi.core.playback.ServerLocality
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.io.IOException

/**
 * Chooses which of a Plex server's addresses to use. All are tried at once: tried one after
 * another, a dead one at the front held up the sign-in for its whole timeout. The best that
 * answers within [budgetMillis] wins, and sooner once nothing better is still to answer. After
 * that the first to answer wins, for [graceMillis] more.
 *
 * Real servers publish every address, the one at home too, as `https://….plex.direct`, so how
 * good one is comes from plex.tv's flags rather than from its name.
 */
class PlexConnectionPicker(
    private val budgetMillis: Long = 3_000,
    private val graceMillis: Long = 7_000,
    /** Whether the wanted server answers at this address. */
    private val probe: suspend (uri: String) -> Boolean,
) {
    suspend fun pick(offered: List<PlexConnectionInfo>): PlexConnectionInfo? {
        val connections = eligible(offered)
        if (connections.isEmpty()) return null
        return coroutineScope {
            val events = Channel<Event>(Channel.UNLIMITED)
            connections.forEach { connection ->
                launch { events.send(Event.Answered(connection, probe(connection.uri))) }
            }
            val clock =
                launch {
                    delay(budgetMillis)
                    events.send(Event.BudgetOver)
                    delay(graceMillis)
                    events.send(Event.GraceOver)
                }
            var best: PlexConnectionInfo? = null
            val pending = connections.toMutableList()
            var isBudgetOver = false
            for (event in events) {
                when (event) {
                    is Event.Answered -> {
                        pending.remove(event.connection)
                        val current = best
                        if (event.isAlive && (current == null || rank(event.connection) < rank(current))) best = event.connection
                    }
                    Event.BudgetOver -> isBudgetOver = true
                    Event.GraceOver -> break
                }
                val found = best
                if (pending.isEmpty() || (found != null && (isBudgetOver || pending.none { rank(it) < rank(found) }))) break
            }
            clock.cancel()
            coroutineContext.cancelChildren()
            best
        }
    }

    private sealed interface Event {
        data class Answered(
            val connection: PlexConnectionInfo,
            val isAlive: Boolean,
        ) : Event

        data object BudgetOver : Event

        data object GraceOver : Event
    }

    companion object {
        /**
         * Lower is better: at home, then across the internet, then Plex's own relay, which is
         * slow. A server's address at home that its owner typed in comes back from plex.tv as
         * not local, and after the public one; it goes before that, or somebody at home would
         * stream through their router's public address.
         */
        fun rank(connection: PlexConnectionInfo): Int =
            when {
                connection.isRelay -> 3
                connection.isLocal -> 0
                PlexAddress.isPrivatePlexDirect(connection.uri) -> 1
                else -> 2
            }

        /**
         * The addresses that may be given the server's token. `/identity` answers anybody, so
         * over plain http whoever sits on the way could say they are this server and be handed
         * the token. A server with any https address is only reached over https; one with none,
         * over http and only at home.
         */
        fun eligible(connections: List<PlexConnectionInfo>): List<PlexConnectionInfo> {
            val secure = connections.filter { it.uri.startsWith("https://", ignoreCase = true) }
            return secure.ifEmpty {
                connections.filter { it.isLocal && !it.isRelay && it.uri.startsWith("http://", ignoreCase = true) }
            }
        }

        /**
         * Asks `/identity` and takes only this server for an answer. No token goes along: an
         * old address at home may be some other machine's by now.
         */
        fun forServer(
            machineIdentifier: String,
            identity: PlexIdentity,
            http: OkHttpClient? = null,
        ): PlexConnectionPicker {
            val plex = PlexHttp(identity, http ?: PlexHttp.defaultClient)
            return PlexConnectionPicker { uri ->
                try {
                    plex.isAt(uri, machineIdentifier)
                } catch (_: IOException) {
                    false
                }
            }
        }
    }
}

/** What an address says about where the server is. */
object PlexAddress {
    /**
     * Whether [url] reaches the server at home. `192-168-1-4.<hash>.plex.direct` says so in its
     * first label, which [ServerLocality] takes for a name
     * on the internet.
     */
    fun isLocal(url: String?): Boolean {
        val host = url?.toHttpUrlOrNull()?.host ?: return false
        if (!host.endsWith(PLEX_DIRECT)) return ServerLocality.isLocal(url)
        return plexDirectAddress(host)?.let { ServerLocality.isLocal("http://$it") } == true
    }

    /**
     * Whether [host], as in a parsed address and without a dot at its end, can only be somewhere on the internet: no
     * address or name of a network at home or of this device, no Plex server, nor a number written another way.
     */
    internal fun isPublic(host: String): Boolean {
        if (':' in host) return host.substringBefore(':').toIntOrNull(16) in PUBLIC_IPV6
        if (ServerLocality.isLocal("https://$host") || AT_HOME.any(host::endsWith)) return false
        val last = host.substringAfterLast('.')
        if (!last.first().isDigit()) return true
        val octets = host.split('.').map { part -> part.toIntOrNull()?.takeIf { "$it" == part && it in 0..255 } ?: return false }
        return octets.size == 4 && octets[0] in 1..223 && !(octets[0] == 100 && octets[1] in 64..127)
    }

    internal fun isPrivatePlexDirect(url: String): Boolean {
        val host = url.toHttpUrlOrNull()?.host ?: return false
        val octets = plexDirectAddress(host)?.split('.')?.map { it.toInt() } ?: return false
        return when (octets[0]) {
            10 -> true
            172 -> octets[1] in 16..31
            192 -> octets[1] == 168
            else -> false
        }
    }

    /** `192-168-1-4.<hash>.plex.direct` to `192.168.1.4`. */
    private fun plexDirectAddress(host: String): String? {
        if (!host.endsWith(PLEX_DIRECT)) return null
        val octets = host.substringBefore('.').split('-')
        if (octets.size != 4 || octets.any { o -> o.toIntOrNull()?.takeIf { it in 0..255 && o.length <= 3 } == null }) return null
        return octets.joinToString(".")
    }

    private const val PLEX_DIRECT = ".plex.direct"
    private val AT_HOME = listOf(PLEX_DIRECT, ".localhost", ".lan", ".internal", ".home.arpa")

    /** 2000::/3, all of the internet there is. */
    private val PUBLIC_IPV6 = 0x2000..0x3fff
}
