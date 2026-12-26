package dev.bitstorm.sashimi

import dev.bitstorm.sashimi.core.network.Credential
import dev.bitstorm.sashimi.core.plex.PlexAccountStore
import dev.bitstorm.sashimi.core.plex.PlexConnect
import dev.bitstorm.sashimi.core.plex.PlexConnectionPicker
import dev.bitstorm.sashimi.core.plex.PlexIdentity
import dev.bitstorm.sashimi.core.plex.PlexTvClient
import dev.bitstorm.sashimi.core.seerr.PlexPinClient
import dev.bitstorm.sashimi.core.seerr.PlexPinSignIn
import dev.bitstorm.sashimi.core.server.ActiveServerClient
import dev.bitstorm.sashimi.core.server.ServerKind
import dev.bitstorm.sashimi.core.session.PlexServerInfo
import dev.bitstorm.sashimi.core.session.PlexSignIn
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.core.session.ServerStore
import dev.bitstorm.sashimi.core.session.SessionManager
import dev.bitstorm.sashimi.core.session.TokenStore
import dev.bitstorm.sashimi.ui.plex.PlexConnectMaker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.coroutines.EmptyCoroutineContext

/** plex.tv and a session that can open Plex servers, for tests of the screens. */
class PlexStandIn {
    /** The token the PIN gives, once somebody has signed in on Plex's page. */
    @Volatile
    var pinToken: String? = null

    @Volatile
    var username = "moviefan"

    /** JSON of the servers plex.tv lists; null when it is out of reach. */
    @Volatile
    var servers: String? = listOf(server("Living Room"), server("Movie Night", sharedBy = "Sam"), server("Cabin", "Alex", false)).json()

    /** Every request, as "METHOD path?query". */
    val asked = CopyOnWriteArrayList<String>()

    private val http =
        OkHttpClient
            .Builder()
            .addInterceptor { chain ->
                val request = chain.request()
                val path = request.url.encodedPath
                asked += "${request.method} $path" +
                    request.url.encodedQuery
                        ?.let { "?$it" }
                        .orEmpty()
                val body =
                    when {
                        path.startsWith("/pins/") -> """{"id":7,"code":"K7QF","authToken":${pinToken?.let { "\"$it\"" }}}"""
                        path == "/pins" -> """{"id":7,"code":"K7QF"}"""
                        path == "/user" -> """{"uuid":"plex-$username","username":"$username"}"""
                        else -> servers
                    }
                Response
                    .Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(if (body == null) 503 else 200)
                    .message("")
                    .body(body.orEmpty().toResponseBody("application/json".toMediaType()))
                    .build()
            }.build()

    val tokens = MemoryTokens()
    val store = MemoryServerStore()
    val account = PlexAccountStore(tokens) { PlexTvClient(it, IDENTITY, http, "https://plex.test/user", "https://plex.test/resources") }
    private val jellyfin = HeldServer()
    private var ids = 0
    val session =
        SessionManager(
            jellyfin.client,
            store,
            tokens,
            CoroutineScope(Dispatchers.Unconfined),
            EmptyCoroutineContext,
            { "saved-${++ids}" },
            plex = ActiveServerClient(jellyfin.client) { _, _, _ -> HeldServer().client },
        )

    val connect: PlexConnectMaker = { scope, strongPin, target ->
        val signIn = PlexPinSignIn(NoSeerrSettings, { PlexPinClient(it, "1", http, "https://plex.test/pins") }, 10)
        PlexConnect(account, signIn, session, { PlexConnectionPicker { true } }, scope, strongPin, target, pageClosedMillis = 100)
    }

    /** As one added earlier, with [token] unless that has gone. */
    fun saved(
        name: String,
        token: String?,
        sharedBy: String? = null,
    ): ServerConfig {
        val info = PlexServerInfo(name, isOwned = sharedBy == null, sharedBy = sharedBy)
        val entry = PlexSignIn(name, "https://home.plex.test", username, "plex-$username", info, Credential("", "")).entry(name)
        store.saved += entry
        store.active = store.active ?: entry.id
        if (token != null) {
            tokens.values["plexToken.$name"] = token
            tokens.values["plexClientId.$name"] = "device"
        }
        return entry
    }

    companion object {
        private val IDENTITY = PlexIdentity("device", "1")

        fun server(
            name: String,
            sharedBy: String? = null,
            isOnline: Boolean = true,
        ) = """{"name":"$name","provides":"server","clientIdentifier":"$name","owned":${sharedBy == null},"presence":$isOnline,""" +
            """"sourceTitle":${sharedBy?.let { "\"$it\"" }},"accessToken":"$name-token",""" +
            """"connections":[{"uri":"https://home.plex.test:32400","local":true,"relay":false}]}"""

        fun List<String>.json() = joinToString(",", "[", "]")
    }
}

class MemoryTokens : TokenStore {
    val values = mutableMapOf<String, String>()

    override fun get(key: String) = values[key]

    override fun save(
        value: String,
        key: String,
    ) = true.also { values[key] = value }

    override fun delete(key: String) {
        values.remove(key)
    }
}

class MemoryServerStore : ServerStore {
    var saved = listOf<ServerConfig>()
    var active: String? = null

    override fun loadServers() = saved

    override fun saveServers(servers: List<ServerConfig>) {
        saved = servers
    }

    override fun getActiveServerId() = active

    override fun setActiveServerId(id: String?) {
        active = id
    }
}

internal val ServerConfig.isPlex: Boolean get() = kind == ServerKind.PLEX
