package dev.bitstorm.sashimi.core.server

import dev.bitstorm.sashimi.core.network.Credential
import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.session.PlexServerInfo
import dev.bitstorm.sashimi.core.session.ServerConfig
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.lang.reflect.Proxy
import java.util.Collections
import kotlin.coroutines.Continuation
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.intrinsics.startCoroutineUninterceptedOrReturn

/** What a stand-in client was asked: the method, and what it was given. */
data class Asked(
    val method: String,
    val with: List<Any?>,
)

/** Answers every call of the interface with [answer], and writes it down in [asked]. */
private fun standIn(
    asked: MutableList<Asked>,
    answer: suspend (Asked) -> Any?,
): MediaServerClient =
    Proxy.newProxyInstance(MediaServerClient::class.java.classLoader, arrayOf(MediaServerClient::class.java)) { _, method, args ->
        val given = args.orEmpty().toList()

        @Suppress("UNCHECKED_CAST")
        val caller = given.lastOrNull() as? Continuation<Any?>
        val call = Asked(method.name, if (caller == null) given else given.dropLast(1))
        asked += call
        when {
            caller != null -> suspend { answer(call) }.startCoroutineUninterceptedOrReturn(caller)
            method.returnType == Boolean::class.javaPrimitiveType -> true
            else -> null
        }
    } as MediaServerClient

/** A Plex server's client: made for one server and one token, and asked nothing outside this process. */
class FakePlex(
    val server: ServerConfig,
    val credential: Credential,
    /** Null for a client of a server that isn't the active one. */
    val onTokenRefused: ((String) -> Unit)?,
    val asked: MutableList<Asked> = Collections.synchronizedList(mutableListOf()),
    answer: suspend (Asked) -> Any? = { null },
) : MediaServerClient by standIn(asked, answer) {
    override val kind get() = ServerKind.PLEX
    override val capabilities get() = ServerCapabilities.PLEX
    override val jellyfin: JellyfinClient? get() = null
    override val currentServerUrl get() = server.url
    override val currentUserId get() = server.userId
    override val storageKey get() = server.account.key

    override fun forThisSession(): CoroutineContext = EmptyCoroutineContext

    override suspend fun <T> inThisSession(work: suspend () -> T): T = work()

    override suspend fun checkSession() = Unit

    override fun pinned() = this

    override fun forThisAccount() = this

    override fun isOn(server: ServerConfig) = super<MediaServerClient>.isOn(server)
}

/** Makes [FakePlex]es, and keeps them. */
class FakePlexes : PlexClientFactory {
    val made = mutableListOf<FakePlex>()
    var answer: suspend (Asked) -> Any? = { null }

    val last get() = made.last()

    override fun create(
        server: ServerConfig,
        credential: Credential,
        onTokenRefused: ((String) -> Unit)?,
    ): MediaServerClient = FakePlex(server, credential, onTokenRefused, answer = { answer(it) }).also { made += it }

    companion object {
        fun server(
            id: String,
            machine: String = "machine-$id",
            account: String = "plex-ada",
        ) = ServerConfig(
            id = id,
            name = "Plex $id",
            url = "https://$id.plex.test:32400",
            username = "Ada",
            userId = account,
            kind = ServerKind.PLEX,
            plex = PlexServerInfo(machineIdentifier = machine),
        )
    }
}

/** A Jellyfin that writes down every request it gets, as "METHOD host/path token". */
class RequestLog(
    private val answer: (Request) -> Pair<Int, String> = { 200 to EMPTY },
) : Interceptor {
    val requests: MutableList<String> = Collections.synchronizedList(mutableListOf())

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val token = Regex("Token=\"([^\"]*)\"").find(request.header("Authorization").orEmpty())?.groupValues?.get(1)
        requests += "${request.method} ${request.url.host}${request.url.encodedPath} $token"
        val (code, body) = answer(request)
        return Response
            .Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("stub")
            .body(body.toResponseBody())
            .build()
    }

    fun client() = JellyfinClient(deviceId = "install", httpClient = OkHttpClient.Builder().addInterceptor(this).build())

    companion object {
        const val EMPTY = """{"Items":[],"TotalRecordCount":0,"Id":"x","Name":"X","Type":"Movie"}"""
    }
}
