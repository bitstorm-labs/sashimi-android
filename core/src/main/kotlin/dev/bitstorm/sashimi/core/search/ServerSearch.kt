package dev.bitstorm.sashimi.core.search

import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.network.Credential
import dev.bitstorm.sashimi.core.network.JellyfinError
import dev.bitstorm.sashimi.core.person.NameKey
import dev.bitstorm.sashimi.core.person.ServerMediaGroup
import dev.bitstorm.sashimi.core.person.ServerMediaGrouping
import dev.bitstorm.sashimi.core.person.ServerMediaResult
import dev.bitstorm.sashimi.core.server.MediaServerClient
import dev.bitstorm.sashimi.core.server.ServerCapabilities
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

/** What a search has found so far. */
data class SearchProgress(
    /** What each server has, the first to answer first, so titles never move once they show. */
    val found: Map<String, List<ServerMediaResult>> = emptyMap(),
    /** Each title once, however many servers have it, the active server's copy leading. */
    val titles: List<ServerMediaGroup> = emptyList(),
    /** Servers still to answer that haven't in an earlier try either. */
    val waiting: Int = 0,
    val failures: Map<String, Throwable> = emptyMap(),
    /** How many servers were asked. */
    val asked: Int = 1,
    /** The active server, whose failure says the most. */
    val activeServerId: String = "",
    /** What the active server has is known. Without it, a title may only seem to be missing. */
    val hasActiveAnswer: Boolean = false,
    val isComplete: Boolean = false,
) {
    /** Every copy, on whichever server. */
    val items: List<BaseItemDto> get() = found.values.flatten().map { it.item }
}

/**
 * Searches every saved server at once, each as its own saved user. Like the person page,
 * it never moves the shared client, and a server without a saved sign-in isn't asked.
 * Only the active one is, where its kind or theirs isn't for that ([ServerCapabilities.crossServerDiscovery]).
 */
class ServerSearch(
    private val shared: MediaServerClient,
    private val servers: () -> List<ServerConfig> = { emptyList() },
    private val activeServerId: () -> String? = { null },
    private val credentialFor: (ServerConfig) -> Credential? = { null },
    private val clientFor: (ServerConfig, Credential) -> MediaServerClient? = { _, _ -> shared },
    /** For the other servers: one that never answers would keep the search open for minutes. */
    private val timeoutMillis: Long = TimeUnit.SECONDS.toMillis(20),
) {
    private class Asked(
        val id: String,
        val name: String,
        val client: MediaServerClient,
        val timeoutMillis: Long,
    )

    /**
     * Emits after every answer. [earlier] is the last answer to the same [query]: what it has
     * stays until the server it came from has answered again.
     */
    fun search(
        query: String,
        earlier: SearchProgress = SearchProgress(),
    ): Flow<SearchProgress> =
        flow {
            val active = activeServerId().orEmpty()
            val saved = servers()
            val asked = asked(active, saved)
            val found = earlier.found.filterKeys { id -> asked.any { it.id == id } }.toMutableMap()
            val failures = mutableMapOf<String, Throwable>()
            if (asked.isEmpty()) {
                // The active server's sign-in can't be read.
                emit(SearchProgress(failures = mapOf(active to JellyfinError.NotConfigured), activeServerId = active, isComplete = true))
            }
            val open = asked.map { it.id }.toMutableSet()
            asked
                .map { server ->
                    flow { emit(server to server.answer(query)) }
                }.merge()
                .collect { (server, answer) ->
                    open -= server.id
                    answer
                        .onSuccess { items -> found[server.id] = items.map { ServerMediaResult(it, server.id, server.name) } }
                        .onFailure {
                            failures[server.id] = it
                            found -= server.id
                        }
                    emit(
                        SearchProgress(
                            found = found.toMap(),
                            titles = titles(found, active, saved.map { it.id }, isAlone = asked.size == 1),
                            waiting = open.count { it !in found },
                            failures = failures.toMap(),
                            asked = asked.size,
                            activeServerId = active,
                            hasActiveAnswer = asked.any { it.id == active } && active !in open && active !in failures,
                            isComplete = open.isEmpty(),
                        ),
                    )
                }
        }

    private suspend fun Asked.answer(query: String): Result<List<BaseItemDto>> =
        withTimeoutOrNull(timeoutMillis) { runCatchingCancellable { client.search(query, LIMIT) } }
            ?: Result.failure(JellyfinError.NetworkError(SocketTimeoutException()))

    private fun asked(
        active: String,
        saved: List<ServerConfig>,
    ): List<Asked> {
        val current = saved.firstOrNull { it.id == active }
        // A copy, which stays on this server if the viewer switches meanwhile. The shared client
        // may be on its way to another one already.
        val own = if (current == null || shared.isOn(current)) shared.pinned() else null
        val first = own?.let { Asked(active, current?.name.orEmpty(), it, Long.MAX_VALUE) }
        return listOfNotNull(first) +
            saved.filter { it.id != first?.id && (it.id == active || (current.asksOthers() && it.asksOthers())) }.mapNotNull { server ->
                val client = credentialFor(server)?.let { clientFor(server, it) } ?: return@mapNotNull null
                Asked(server.id, server.name, client, timeoutMillis)
            }
    }

    private fun ServerConfig?.asksOthers() = this == null || ServerCapabilities.of(kind).crossServerDiscovery

    /** Two Plex servers can have the same account, and each has several addresses. */
    private fun MediaServerClient.isOn(server: ServerConfig) =
        kind == server.kind &&
            currentUserId == server.userId &&
            currentServerUrl?.toHttpUrlOrNull().let { at ->
                (
                    listOf(server.url) +
                        server.plex
                            ?.addresses
                            .orEmpty()
                            .map { it.uri }
                ).any { it.trimEnd('/').toHttpUrlOrNull() == at }
            }

    companion object {
        private const val LIMIT = 50

        /**
         * One server's titles are all listed. Between servers, copies share a line; a second copy
         * on one server (another version, say) goes with the second one elsewhere.
         */
        private fun titles(
            found: Map<String, List<ServerMediaResult>>,
            activeServerId: String,
            serverOrder: List<String>,
            isAlone: Boolean,
        ): List<ServerMediaGroup> {
            if (isAlone) return found.values.flatten().map { ServerMediaGroup(it.item.id, listOf(it)) }
            val lines = LinkedHashMap<String, MutableList<ServerMediaResult>>()
            for (results in found.values) {
                val seen = mutableMapOf<String, Int>()
                for (result in results) {
                    val title = titleKey(result.item)
                    val copy = seen.merge(title, 1, Int::plus)
                    lines.getOrPut("$title|$copy") { mutableListOf() } += result
                }
            }
            return lines.map { (key, sources) ->
                ServerMediaGroup(key, ServerMediaGrouping.orderSources(sources, activeServerId, serverOrder))
            }
        }

        /** Two shows can each have a "Pilot" in one year. */
        private fun titleKey(item: BaseItemDto) =
            listOfNotNull(ServerMediaGrouping.titleKey(item), item.seriesName?.let(NameKey::of), item.parentIndexNumber, item.indexNumber)
                .joinToString("|")
    }
}
