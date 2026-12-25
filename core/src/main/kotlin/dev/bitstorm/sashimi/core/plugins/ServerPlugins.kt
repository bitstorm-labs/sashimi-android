package dev.bitstorm.sashimi.core.plugins

import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.network.JellyfinError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Who asks, and which server: another one gets another answer. */
data class PluginsAsker(
    val serverId: String?,
    val userId: String?,
    val isAdmin: Boolean,
    /** For before the server has said its own. */
    val serverName: String,
)

sealed interface ServerPluginsState {
    /** [last] is what a refresh is about to replace. */
    data class Checking(
        val last: ServerPluginsReport? = null,
    ) : ServerPluginsState

    data class Ready(
        val report: ServerPluginsReport,
    ) : ServerPluginsState

    /** No answer, which says nothing about the plugins: never shown as "not installed". */
    data object Failed : ServerPluginsState
}

data class PluginsAnswer(
    private val asker: PluginsAsker? = null,
    private val state: ServerPluginsState = ServerPluginsState.Checking(),
) {
    /** Never what somebody else was told. */
    fun stateFor(asker: PluginsAsker): ServerPluginsState = if (asker == this.asker) state else ServerPluginsState.Checking()

    internal fun isFor(asker: PluginsAsker) = asker == this.asker
}

/**
 * Settings › Server Plugins, on the phone and the TV: asked once for each server
 * and user when it is needed, and again only for Refresh or after a failure.
 */
class ServerPlugins(
    private val client: JellyfinClient,
    /** On the thread that calls [show] and [refresh]. */
    private val scope: CoroutineScope,
    /** The server refused an administrator's question: this is not one, or no longer. */
    private val onNotAdmin: () -> Unit,
) {
    private val _answer = MutableStateFlow(PluginsAnswer())
    val answer: StateFlow<PluginsAnswer> = _answer.asStateFlow()

    private var asking: Job? = null

    /** Asks, unless there is an answer for [asker], or one on its way. */
    fun show(asker: PluginsAsker) {
        if (!isAsking(asker) && _answer.value.stateFor(asker) !is ServerPluginsState.Ready) ask(asker, last = null)
    }

    fun refresh(asker: PluginsAsker) {
        if (!isAsking(asker)) ask(asker, last = (_answer.value.stateFor(asker) as? ServerPluginsState.Ready)?.report)
    }

    /** A question also ends without an answer: when somebody else signed in meanwhile. */
    private fun isAsking(asker: PluginsAsker): Boolean {
        val answer = _answer.value
        return asking?.isActive == true && answer.isFor(asker) && answer.stateFor(asker) is ServerPluginsState.Checking
    }

    private fun ask(
        asker: PluginsAsker,
        last: ServerPluginsReport?,
    ) {
        asking?.cancel()
        _answer.value = PluginsAnswer(asker, ServerPluginsState.Checking(last))
        // An answer that comes after a switch says nothing about the next server.
        asking =
            scope.launch(client.forThisSession()) {
                val info = async { orNull { client.getPublicSystemInfo() } }
                var isAdmin = asker.isAdmin
                val rows =
                    orNull {
                        try {
                            if (isAdmin) ServerPluginRows.forAdmin(client.getInstalledPlugins()) else rowsForUser()
                        } catch (e: JellyfinError.Forbidden) {
                            // The rights went since they were last read: asked like anybody else.
                            isAdmin = false
                            _answer.value = PluginsAnswer(asker.copy(isAdmin = false), ServerPluginsState.Checking(last))
                            onNotAdmin()
                            rowsForUser()
                        }
                    }
                // With the server down, some proxies answer 404 themselves, which would read as "not there".
                val isAnswered = isAdmin || info.await() != null
                val name = info.await()?.serverName?.ifEmpty { null } ?: asker.serverName
                val version = info.await()?.version?.ifEmpty { null }
                client.checkSession()
                _answer.value =
                    PluginsAnswer(
                        asker.copy(isAdmin = isAdmin),
                        rows?.takeIf { isAnswered }?.let {
                            ServerPluginsState.Ready(
                                ServerPluginsReport(isAdmin, name, version, it),
                            )
                        } ?: ServerPluginsState.Failed,
                    )
            }
    }

    /** Asks for each plugin's own route. One that can't be told fails them all. */
    private suspend fun rowsForUser(): List<ServerPluginRow> =
        coroutineScope {
            SashimiPlugin.entries
                .mapNotNull { plugin -> plugin.route?.let { async { plugin to client.hasRoute(it) } } }
                .awaitAll()
                .toMap()
                .let(ServerPluginRows::forUser)
        }

    private suspend fun <T> orNull(ask: suspend () -> T): T? =
        try {
            ask()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
}
