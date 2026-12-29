package dev.bitstorm.sashimi.core.network

import androidx.annotation.VisibleForTesting
import dev.bitstorm.sashimi.core.admin.ActivityLogEntryDto
import dev.bitstorm.sashimi.core.admin.ActivityLogResult
import dev.bitstorm.sashimi.core.admin.CurrentUserDto
import dev.bitstorm.sashimi.core.admin.EncodingOptionsDto
import dev.bitstorm.sashimi.core.admin.ScheduledTaskDto
import dev.bitstorm.sashimi.core.admin.SessionInfoDto
import dev.bitstorm.sashimi.core.admin.SessionMessage
import dev.bitstorm.sashimi.core.admin.SystemInfoDto
import dev.bitstorm.sashimi.core.admin.SystemStorageDto
import dev.bitstorm.sashimi.core.channels.ChannelChangeBody
import dev.bitstorm.sashimi.core.channels.ChannelGuide
import dev.bitstorm.sashimi.core.channels.ChannelItemBody
import dev.bitstorm.sashimi.core.channels.ChannelMembership
import dev.bitstorm.sashimi.core.channels.ChannelNowPlaying
import dev.bitstorm.sashimi.core.channels.ManagedChannel
import dev.bitstorm.sashimi.core.channels.NewChannelBody
import dev.bitstorm.sashimi.core.channels.ProblemBody
import dev.bitstorm.sashimi.core.channels.VirtualChannel
import dev.bitstorm.sashimi.core.edit.ArtworkKind
import dev.bitstorm.sashimi.core.edit.ItemArtwork
import dev.bitstorm.sashimi.core.edit.OfferedArtwork
import dev.bitstorm.sashimi.core.edit.OfferedArtworkPage
import dev.bitstorm.sashimi.core.home.NextUpSelector
import dev.bitstorm.sashimi.core.home.isSpecial
import dev.bitstorm.sashimi.core.model.AuthenticationResult
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ImageRef
import dev.bitstorm.sashimi.core.model.IntroSkipperSegment
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.model.ItemsResponse
import dev.bitstorm.sashimi.core.model.JellyfinLibrary
import dev.bitstorm.sashimi.core.model.LibraryViewsResponse
import dev.bitstorm.sashimi.core.model.MediaSegmentDto
import dev.bitstorm.sashimi.core.model.MediaSegmentType
import dev.bitstorm.sashimi.core.model.MediaSegmentsResponse
import dev.bitstorm.sashimi.core.model.PersonInfo
import dev.bitstorm.sashimi.core.model.PlaybackInfoResponse
import dev.bitstorm.sashimi.core.model.PublicSystemInfo
import dev.bitstorm.sashimi.core.person.PersonFilmographyClient
import dev.bitstorm.sashimi.core.playback.BandwidthProbeMath
import dev.bitstorm.sashimi.core.playback.DeviceProfile
import dev.bitstorm.sashimi.core.playback.NegotiationFlags
import dev.bitstorm.sashimi.core.playback.PlaybackInfoRequest
import dev.bitstorm.sashimi.core.plugins.InstalledPlugin
import dev.bitstorm.sashimi.core.plugins.PluginRoute
import dev.bitstorm.sashimi.core.quickconnect.QuickConnectApprovalClient
import dev.bitstorm.sashimi.core.quickconnect.QuickConnectRequest
import dev.bitstorm.sashimi.core.remote.ClientCapabilitiesDto
import dev.bitstorm.sashimi.core.remote.OkHttpRemoteSocketConnector
import dev.bitstorm.sashimi.core.remote.RemoteProtocol
import dev.bitstorm.sashimi.core.remote.RemoteSocketConnector
import dev.bitstorm.sashimi.core.remote.RemoteTarget
import dev.bitstorm.sashimi.core.server.ConversionRights
import dev.bitstorm.sashimi.core.server.MediaServerClient
import dev.bitstorm.sashimi.core.server.ServerCapabilities
import dev.bitstorm.sashimi.core.server.ServerKind
import dev.bitstorm.sashimi.core.server.SessionOver
import dev.bitstorm.sashimi.core.time.Ticks
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Dispatcher
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.Response
import retrofit2.Retrofit
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.math.pow

/**
 * Jellyfin REST client — the Android port of Shared/Services/JellyfinClient.swift.
 * Holds the active server URL / access token / user id, builds requests against
 * whichever server is configured, and carries the Swift client's hard-won retry
 * and session-expiry behaviour.
 *
 * Not a UI object (:core is Compose-free). The app constructs a single instance
 * and hands it to the SessionManager.
 */
class JellyfinClient(
    /** This install's own id: for asking a server that isn't signed in to, and for entries with none of their own. */
    private val deviceId: String,
    private val clientName: String = "Sashimi",
    private val deviceName: String = "Sashimi Android",
    private val clientVersion: String = "0.1.0",
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val signInTimeoutMillis: Long = TimeUnit.SECONDS.toMillis(SIGN_IN_TIMEOUT_SECONDS),
) : JellyfinAuthGateway,
    MediaServerClient,
    PersonFilmographyClient,
    QuickConnectApprovalClient {
    override val kind get() = ServerKind.JELLYFIN

    override val capabilities get() = ServerCapabilities.JELLYFIN

    override val jellyfin get() = this

    private val json =
        Json {
            ignoreUnknownKeys = true
            isLenient = true
            encodeDefaults = false
        }

    // Playback request bodies need defaults emitted (MaxStaticBitrate,
    // BreakOnNonKeyFrames, the Enable* flags, …) but nulls omitted (StartTimeTicks
    // etc. are only present when set). The default [json] would drop the defaults.
    private val playbackJson =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            explicitNulls = false
        }

    private val api: JellyfinApi =
        Retrofit
            .Builder()
            // Dummy base URL: every call passes an absolute @Url, so this is
            // never used except to satisfy Retrofit's builder validation.
            .baseUrl("http://localhost/")
            .client(httpClient)
            .build()
            .create(JellyfinApi::class.java)

    // OkHttp sends a request again by itself when its connection breaks, also when the server may have had it.
    private val onceApi: JellyfinApi =
        Retrofit
            .Builder()
            .baseUrl("http://localhost/")
            .client(httpClient.newBuilder().retryOnConnectionFailure(false).build())
            .build()
            .create(JellyfinApi::class.java)

    // What somebody is waiting for has a line of its own: OkHttp sends five requests to a server at a
    // time, and behind background work, which tries for longer, a page waited for up to a minute.
    private val waitedForLine = httpClient.dispatcher.withOwnLine()

    // A page that is waiting: nothing but the time to connect is shorter. A server that has the
    // connection may be waking its disks.
    private val pageApi: JellyfinApi =
        Retrofit
            .Builder()
            .baseUrl("http://localhost/")
            .client(
                httpClient
                    .newBuilder()
                    .dispatcher(waitedForLine)
                    .connectTimeout(PAGE_CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                    .eventListener(ConnectAttempt.Listener)
                    .build(),
            ).build()
            .create(JellyfinApi::class.java)

    // Sign-in steps get their own bounded call (#59). newBuilder() shares the
    // browsing client's connection pool. The budget starts once a call leaves the
    // line, so waiting there would come on top of it.
    private val signInApi: JellyfinApi =
        Retrofit
            .Builder()
            .baseUrl("http://localhost/")
            .client(
                httpClient
                    .newBuilder()
                    .dispatcher(waitedForLine)
                    .callTimeout(signInTimeoutMillis, TimeUnit.MILLISECONDS)
                    .build(),
            ).build()
            .create(JellyfinApi::class.java)

    /**
     * Where requests go and as whom. One value, replaced whole: every request takes
     * all it says from one reading, so nothing of two entries is ever in the same one.
     */
    private data class Account(
        val server: HttpUrl?,
        val token: String?,
        val userId: String?,
        val deviceId: String,
    ) {
        fun isSamePersonAs(other: Account) = server == other.server && userId == other.userId

        /** Never the token: this may end up in a log. */
        override fun toString() = "Account(server=$server, userId=$userId, deviceId=$deviceId)"
    }

    private val nobody = Account(server = null, token = null, userId = null, deviceId = deviceId)

    @Volatile private var ownAccount = nobody

    /** The last sign-in there was of each person, known to the copies made of this client too. */
    private var signIns = ConcurrentHashMap<Pair<HttpUrl?, String?>, Account>()

    /** For [forThisAccount]. */
    private var goesOnWithNewerSignIn = false

    private var account: Account
        get() = ownAccount.let { own -> if (goesOnWithNewerSignIn) signIns[own.server to own.userId] ?: own else own }
        set(value) {
            ownAccount = value
        }

    /**
     * Invoked with the server a non-auth request went to and the token it was sent
     * with, when that gets a 401 (a 403 is Forbidden, never a sign-out). The SessionManager decides whether to expire the session — it
     * only does so when this URL is the ACTIVE server's (the 401-only-on-active
     * lesson: an Add Server probe briefly repoints the client, and a 401 there
     * must not nuke the live session). See SessionManager.
     */
    override var sessionExpiredHandler: ((serverUrl: String, refusedToken: String?) -> Unit)? = null

    private val maxRetries = 3

    override val installId: String
        get() = deviceId

    override val currentServerUrl: String?
        get() = account.server?.toString()?.trimEnd('/')

    override val currentUserId: String?
        get() = account.userId

    /** For requests made outside this client; null when there is no server or no token. */
    override fun connection(): Connection? {
        val now = account
        if (now.server == null || now.token == null) return null
        return Connection(now.server, authorizationHeader(now), now.deviceId)
    }

    override val isConfigured: Boolean
        get() = account.let { it.server != null && it.token != null && it.userId != null }

    override fun clearCredentials() {
        account = nobody
    }

    override fun configure(
        serverUrl: String,
        credential: Credential?,
        userId: String?,
    ) {
        account =
            Account(serverUrl.toHttpUrlOrNull(), credential?.token, userId, credential?.deviceId ?: installId)
                .also { if (it.token != null) signIns[it.server to it.userId] = it }
    }

    /** Signed in with the install's own id. The app always says which id a token goes with. */
    @VisibleForTesting
    fun configure(
        serverUrl: String,
        accessToken: String? = null,
        userId: String? = null,
    ) {
        configure(serverUrl, accessToken?.let { Credential(it, installId) }, userId)
    }

    /** MediaBrowser authorization header (X-Emby-Authorization scheme). */
    private fun authorizationHeader(from: Account): String {
        val parts =
            mutableListOf(
                "MediaBrowser Client=\"$clientName\"",
                "Device=\"$deviceName\"",
                "DeviceId=\"${from.deviceId}\"",
                "Version=\"$clientVersion\"",
            )
        from.token?.let { parts.add("Token=\"$it\"") }
        return parts.joinToString(", ")
    }

    private fun requireUserId(): String = account.userId ?: throw JellyfinError.NotConfigured

    private fun Account.buildUrl(
        path: String,
        query: List<Pair<String, String>> = emptyList(),
    ): String {
        val base = server ?: throw JellyfinError.NotConfigured
        val builder = base.newBuilder()
        path
            .trim('/')
            .split('/')
            .filter { it.isNotEmpty() }
            .forEach { builder.addPathSegment(it) }
        query.forEach { (name, value) -> builder.addQueryParameter(name, value) }
        return builder.build().toString()
    }

    /**
     * [send], for the calls (nearly all) where any status but a 2xx is a
     * failure: [JellyfinError.HttpError]. Returns the body.
     */
    private suspend fun execute(
        method: String,
        path: String,
        query: List<Pair<String, String>> = emptyList(),
        jsonBody: String? = null,
        isAuthRequest: Boolean = false,
        isSignInStep: Boolean = false,
        mayRepeat: Boolean = true,
    ): String {
        val response = send(method, path, query, jsonBody, isAuthRequest, isSignInStep, mayRepeat = mayRepeat)
        if (!response.isSuccessful) {
            response.errorBody()?.close()
            throw JellyfinError.HttpError(response.code())
        }
        return response.body()?.string() ?: ""
    }

    private class Session(
        val client: JellyfinClient,
        val account: Account,
    ) : AbstractCoroutineContextElement(Session) {
        companion object Key : CoroutineContext.Key<Session>

        val isOver get() = !client.account.isSamePersonAs(account)
    }

    /**
     * For work that goes on after its page was left: launched with this, its
     * requests are made for whoever is signed in now, or not at all. Once
     * somebody else is, or nobody, the next one ends the work, quietly. The same
     * person signing in again is nobody else: it goes on, with their new token.
     */
    override fun forThisSession(): CoroutineContext = Session(this, account)

    /** [forThisSession] for part of a coroutine. One that has a session already stays with it. */
    override suspend fun <T> inThisSession(work: suspend () -> T): T {
        val session = currentCoroutineContext()[Session]?.takeIf { it.client === this } ?: Session(this, account)
        if (session.isOver) throw SessionOver()
        return withContext(session) { work() }
    }

    /**
     * Before writing down what an answer held: ends the work, quietly, if
     * somebody else has signed in since it began ([forThisSession]). The answer
     * may have come just before they did.
     */
    override suspend fun checkSession() {
        if (currentCoroutineContext()[Session]?.takeIf { it.client === this }?.isOver == true) throw SessionOver()
    }

    /**
     * Sends a request with the retry + session-expiry semantics ported from
     * the Swift `request(...)`:
     *  - GET/DELETE are idempotent → retried on 5xx and network errors with
     *    exponential backoff. POST is not (a delivered-but-timed-out
     *    reportPlaybackStopped must not double-apply). Neither is tried again for
     *    whoever signed in meanwhile: whatever asked was not theirs. A DELETE is also
     *    only sent again as it was first sent, with the same token.
     *  - A 401 on an auth request → InvalidCredentials (wrong password, not a dead
     *    session), and a 403 → SignInRefused (the account isn't let in, whatever the
     *    password). A 403 on any other request → Forbidden (the token is
     *    fine, the action isn't allowed). A 401 on any other request → notify
     *    the session-expiry handler (SessionManager gates the actual logout on
     *    the active server) and throw SessionExpired.
     *  - A GET for a page (not [KeepsTrying]) waits [PAGE_CONNECT_TIMEOUT_SECONDS] at most
     *    for a connection, and is only tried once more when that has run out: its server is
     *    off or out of reach, and the page should say so. A connection refused at once
     *    costs no time, and may be a server that is just starting: all the tries. When a
     *    connection from before gives no answer, the next try gets a new one, which shows
     *    whether the server is still there.
     *  - [isSignInStep] uses the sign-in call budget and never retries: a retried
     *    probe would multiply the budget the user is sitting through (#59).
     *
     * Any other status is the caller's to judge; the caller closes or reads the body.
     */
    private suspend fun send(
        method: String,
        path: String,
        query: List<Pair<String, String>>,
        jsonBody: String?,
        isAuthRequest: Boolean = false,
        isSignInStep: Boolean = false,
        retryCount: Int = 0,
        /** For a request that may only go out again exactly as it first did. */
        firstTry: Account? = null,
        askedAs: Account = account,
        /** A try before this one spent its whole time without getting a connection. */
        hasWaitedToConnect: Boolean = false,
        /** False where a second time does more than the first, if only the answer was lost. */
        mayRepeat: Boolean = true,
    ): Response<okhttp3.ResponseBody> {
        val session = currentCoroutineContext()[Session]?.takeIf { it.client === this }
        if (session?.isOver == true) throw SessionOver()
        val sentAs = firstTry ?: account
        val url = sentAs.buildUrl(path, query)
        val auth = authorizationHeader(sentAs)
        // Again: it may have ended meanwhile.
        if (session?.isOver == true) throw SessionOver()
        if (!sentAs.isSamePersonAs(askedAs) || !account.isSamePersonAs(askedAs)) throw JellyfinError.SessionExpired
        val mayRetry = mayRepeat && !isSignInStep && (method == "GET" || method == "DELETE")
        val again = sentAs.takeIf { method == "DELETE" }

        fun isStillSignedIn() = account.let { if (method == "DELETE") it == sentAs else it.isSamePersonAs(askedAs) }

        val isForPage = method == "GET" && !isSignInStep && !KeepsTrying.isIn(currentCoroutineContext())
        val attempt = ConnectAttempt()
        val service =
            when {
                !mayRepeat -> onceApi
                isSignInStep -> signInApi
                // Also approving a code for a TV, which somebody is looking at.
                isForPage || isAuthRequest -> pageApi
                else -> api
            }

        val response: Response<okhttp3.ResponseBody> =
            try {
                when (method) {
                    "GET" -> service.get(url, auth, attempt)
                    "DELETE" -> service.delete(url, auth)
                    "POST" ->
                        if (jsonBody != null) {
                            service.post(url, auth, jsonBody.toRequestBody(JSON_MEDIA_TYPE))
                        } else {
                            service.postEmpty(url, auth)
                        }
                    "PATCH" -> service.patch(url, auth, jsonBody.orEmpty().toRequestBody(JSON_MEDIA_TYPE))
                    else -> throw JellyfinError.InvalidResponse
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (session?.isOver == true) throw SessionOver()
                val hasWaited = hasWaitedToConnect || (!attempt.hasConnected && e.ranOutOfTime())
                // One more try once that time has run out, whatever ended the tries before or after it.
                val isLastTry = isForPage && !attempt.hasConnected && hasWaited && retryCount >= PAGE_CONNECT_RETRIES
                // The others are as old: each would cost its whole time again before a new one is tried.
                if (isForPage && attempt.usedOldConnection && e.ranOutOfTime()) httpClient.connectionPool.evictAll()
                if (mayRetry && retryCount < maxRetries && !isLastTry) {
                    delay(backoffMillis(retryCount))
                    if (session?.isOver == true) throw SessionOver()
                    if (isStillSignedIn()) {
                        return send(method, path, query, jsonBody, isAuthRequest, isSignInStep, retryCount + 1, again, askedAs, hasWaited)
                    }
                }
                throw JellyfinError.NetworkError(e)
            }

        val code = response.code()

        // An answer for somebody who has gone, good or bad, is nothing to show the next one.
        if (session?.isOver == true) {
            response.errorBody()?.close()
            response.body()?.close()
            throw SessionOver()
        }

        if (code == 403 && !isAuthRequest) {
            // A 403 refuses a valid token: not an admin (any more), no delete
            // permission, a parental or library restriction. Not a dead session,
            // so the user stays signed in and sees "not allowed". Only a 401
            // signs out.
            response.errorBody()?.close()
            throw JellyfinError.Forbidden
        }

        if (code == 401 || code == 403) {
            response.errorBody()?.close()
            if (isAuthRequest) throw if (code == 403) JellyfinError.SignInRefused else JellyfinError.InvalidCredentials
            // An answer about a token replaced while the request was out says nothing
            // about the session there is now.
            if (sentAs.token == account.token) {
                sentAs.server?.let { sessionExpiredHandler?.invoke(it.toString().trimEnd('/'), sentAs.token) }
            } else if (method == "GET" && mayRetry && retryCount < maxRetries && isStillSignedIn()) {
                // The same person has signed in again meanwhile: it is read with their new token.
                return send(method, path, query, jsonBody, isAuthRequest, isSignInStep, retryCount + 1, again, askedAs)
            }
            throw JellyfinError.SessionExpired
        }

        if (code in 500..599 && mayRetry && retryCount < maxRetries) {
            response.errorBody()?.close()
            delay(backoffMillis(retryCount))
            // The failure isn't the next one's to hear about either.
            if (session?.isOver == true) throw SessionOver()
            if (!isStillSignedIn()) throw JellyfinError.HttpError(code)
            return send(method, path, query, jsonBody, isAuthRequest, isSignInStep, retryCount + 1, again, askedAs)
        }

        return response
    }

    private fun backoffMillis(retryCount: Int): Long = (2.0.pow(retryCount) * 1000).toLong()

    private inline fun <reified T> decode(body: String): T =
        try {
            json.decodeFromString(body)
        } catch (e: Exception) {
            throw JellyfinError.DecodingError
        }

    // MARK: - Auth / system

    override suspend fun authenticate(
        username: String,
        password: String,
    ): AuthenticationResult {
        val body = json.encodeToString(mapOf("Username" to username, "Pw" to password))
        val data =
            execute(
                method = "POST",
                path = "/Users/AuthenticateByName",
                jsonBody = body,
                isAuthRequest = true,
                isSignInStep = true,
            )
        return adoptSession(decode(data))
    }

    /** Trades an approved Quick Connect [secret] for a session. A POST, never retried. */
    override suspend fun authenticateWithQuickConnect(secret: String): AuthenticationResult {
        val data =
            execute(
                method = "POST",
                path = "/Users/AuthenticateWithQuickConnect",
                jsonBody = json.encodeToString(mapOf("Secret" to secret)),
                isAuthRequest = true,
                isSignInStep = true,
            )
        return adoptSession(decode(data))
    }

    private fun adoptSession(result: AuthenticationResult): AuthenticationResult {
        account = account.copy(token = result.accessToken, userId = result.user.id)
        return result
    }

    override suspend fun getPublicSystemInfo(): PublicSystemInfo {
        val data = execute("GET", "/System/Info/Public", isSignInStep = true)
        return decode(data)
    }

    // MARK: - Quick Connect (signing in, and Settings › Sign In a TV)

    // All are auth requests, so a 401 from a server with Quick Connect turned
    // off reads as InvalidCredentials instead of expiring the live session.

    /**
     * Whether the server accepts Quick Connect. Any failure reads as "no": the
     * Settings row is an extra and stays hidden rather than showing an error.
     */
    override suspend fun isQuickConnectEnabled(): Boolean =
        try {
            execute("GET", "/QuickConnect/Enabled", isAuthRequest = true, isSignInStep = true).trim() == "true"
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }

    /**
     * Approves the request another device (a TV) is showing [code] for,
     * signing that device in as this client's user. Sent with this client's
     * own token, never retried (a POST). An unknown or expired code is a 404.
     */
    override suspend fun authorizeQuickConnect(code: String): Boolean =
        execute(
            "POST",
            "/QuickConnect/Authorize",
            query = listOf("code" to code),
            isAuthRequest = true,
        ).trim() == "true"

    /**
     * Asks for a code to show. Call on a [forProbe] client: a device signing in
     * has no token. Jellyfin 10.8 only answers GET here and newer servers are
     * dropping it, so POST goes first and a 405 tries the other.
     */
    suspend fun initiateQuickConnect(): QuickConnectRequest {
        suspend fun ask(method: String) = execute(method, "/QuickConnect/Initiate", isAuthRequest = true, isSignInStep = true)
        val data =
            try {
                ask("POST")
            } catch (e: JellyfinError.HttpError) {
                if (e.statusCode == 405) ask("GET") else throw e
            }
        return decode(data)
    }

    /** One poll of a request, not retried here: the caller polls again anyway. 404 once the server dropped it. */
    suspend fun quickConnectState(secret: String): QuickConnectRequest =
        decode(
            execute(
                "GET",
                "/QuickConnect/Connect",
                query = listOf("secret" to secret),
                isAuthRequest = true,
                isSignInStep = true,
            ),
        )

    // MARK: - Libraries / home rows

    override suspend fun getUserViews(): List<JellyfinLibrary> {
        val uid = requireUserId()
        val data = execute("GET", "/Users/$uid/Views")
        return decode<LibraryViewsResponse>(data).items
    }

    override suspend fun getResumeItems(limit: Int): List<BaseItemDto> {
        val uid = requireUserId()
        val data =
            execute(
                "GET",
                "/Users/$uid/Items/Resume",
                query =
                    listOf(
                        "Limit" to "$limit",
                        "Fields" to
                            "Overview,PrimaryImageAspectRatio,CommunityRating,OfficialRating," +
                            "Genres,Taglines,ParentBackdropImageTags,UserData,Path,MediaStreams",
                        "EnableImageTypes" to "Primary,Backdrop,Thumb",
                        "Recursive" to "true",
                    ),
            )
        return decode<ItemsResponse>(data).items
    }

    /**
     * The Continue Watching row ranked by the server's Continue Watching plugin
     * (bitstorm-labs/jellyfin-plugin-continue-watching), or null when the server
     * doesn't have it (404) -- the caller then builds the row itself.
     */
    override suspend fun getContinueWatching(limit: Int): List<BaseItemDto>? {
        val uid = requireUserId()
        val data =
            try {
                execute(
                    "GET",
                    "/ContinueWatching",
                    query =
                        listOf(
                            "userId" to uid,
                            "limit" to "$limit",
                            "fields" to
                                "Overview,PrimaryImageAspectRatio,CommunityRating,OfficialRating," +
                                "Genres,Taglines,ParentBackdropImageTags,UserData,Path,MediaStreams",
                            "enableImageTypes" to "Primary,Backdrop,Thumb",
                        ),
                )
            } catch (e: JellyfinError.HttpError) {
                if (e.statusCode == 404) return null else throw e
            }
        return decode<ItemsResponse>(data).items
    }

    /**
     * Most recently finished episodes, newest first. Continue Watching dates an
     * unstarted Next Up episode by its series' latest one: Jellyfin gives neither
     * the episode nor the Series item a LastPlayedDate.
     */
    override suspend fun getRecentlyPlayedEpisodes(limit: Int): List<BaseItemDto> {
        val uid = requireUserId()
        val data =
            execute(
                "GET",
                "/Users/$uid/Items",
                query =
                    listOf(
                        "Recursive" to "true",
                        "IncludeItemTypes" to "Episode",
                        "Filters" to "IsPlayed",
                        "SortBy" to "DatePlayed",
                        "SortOrder" to "Descending",
                        "Limit" to "$limit",
                        "EnableUserData" to "true",
                        "EnableImages" to "false",
                    ),
            )
        return decode<ItemsResponse>(data).items
    }

    override suspend fun getNextUp(
        limit: Int,
        seriesId: String?,
    ): List<BaseItemDto> {
        val uid = requireUserId()
        val query =
            mutableListOf(
                "UserId" to uid,
                "Limit" to "$limit",
                "Fields" to
                    "Overview,PrimaryImageAspectRatio,CommunityRating,OfficialRating," +
                    "Genres,Taglines,UserData,ParentBackdropImageTags,Path,MediaStreams",
                "EnableImageTypes" to "Primary,Backdrop,Thumb",
                "EnableRewatching" to "false",
                "DisableFirstEpisode" to "false",
            )
        seriesId?.let { query.add("SeriesId" to it) }
        val data = execute("GET", "/Shows/NextUp", query = query)
        // A special is never next while regular episodes are left (sashimi-roku#134).
        return decode<ItemsResponse>(data).items.map { item ->
            val seriesId = item.seriesId
            if (!item.isSpecial || seriesId == null) return@map item
            runCatchingCancellable {
                NextUpSelector.firstRegular(getEpisodes(seriesId))?.let { getItem(it.id) }
            }.getOrNull() ?: item
        }
    }

    /**
     * Latest media for a library. Mirrors the Swift branch: `includeWatched`
     * uses /Items with date sorting (TV series sort by DateLastContentAdded so
     * shows with new episodes float up); otherwise /Items/Latest (which hides
     * watched by default and returns a bare array).
     */
    override suspend fun getLatestMedia(
        parentId: String?,
        limit: Int,
        includeWatched: Boolean,
        collectionType: String?,
        isYouTubeLibrary: Boolean,
        groupItems: Boolean,
    ): List<BaseItemDto> {
        val uid = requireUserId()

        if (includeWatched) {
            val itemTypes =
                when (collectionType?.lowercase()) {
                    "tvshows" -> if (isYouTubeLibrary) "Episode" else "Series"
                    "movies" -> "Movie"
                    else -> "Movie,Series,Episode"
                }
            val isTvSeries = collectionType?.lowercase() == "tvshows" && !isYouTubeLibrary
            val sortBy = if (isTvSeries) "DateLastContentAdded,SortName" else "DateCreated,SortName"

            val query =
                mutableListOf(
                    "Limit" to "$limit",
                    "Fields" to
                        "Overview,PrimaryImageAspectRatio,CommunityRating,OfficialRating," +
                        "Genres,Taglines,MediaStreams",
                    "EnableImageTypes" to "Primary,Backdrop,Thumb",
                    "SortBy" to sortBy,
                    "SortOrder" to "Descending",
                    "Recursive" to "true",
                    "IncludeItemTypes" to itemTypes,
                )
            parentId?.let { query.add("ParentId" to it) }

            val data = execute("GET", "/Users/$uid/Items", query)
            return decode<ItemsResponse>(data).items
        }

        val query =
            mutableListOf(
                "Limit" to "$limit",
                "Fields" to
                    "Overview,PrimaryImageAspectRatio,CommunityRating,OfficialRating," +
                    "Genres,Taglines,MediaStreams",
                "EnableImageTypes" to "Primary,Backdrop,Thumb",
            )
        if (!groupItems) query.add("GroupItems" to "false")
        parentId?.let { query.add("ParentId" to it) }
        val data = execute("GET", "/Users/$uid/Items/Latest", query)
        return decode(data)
    }

    // MARK: - Items / paging / filters

    override suspend fun getItems(
        parentId: String?,
        includeTypes: List<ItemType>?,
        sortBy: String,
        sortOrder: String,
        limit: Int,
        startIndex: Int,
        isPlayed: Boolean?,
        isFavorite: Boolean?,
        isResumable: Boolean?,
        personIds: String?,
        genres: List<String>?,
        ids: List<String>?,
        nameLessThan: String?,
    ): ItemsResponse {
        val uid = requireUserId()
        val query =
            mutableListOf(
                "SortBy" to sortBy,
                "SortOrder" to sortOrder,
                "Recursive" to "true",
                "Fields" to
                    "Overview,PrimaryImageAspectRatio,CommunityRating,OfficialRating," +
                    "Genres,Studios,Taglines,MediaStreams,SortName",
                "EnableImageTypes" to "Primary,Backdrop,Thumb",
                "Limit" to "$limit",
                "StartIndex" to "$startIndex",
            )
        parentId?.let { query.add("ParentId" to it) }
        includeTypes?.let { types ->
            query.add("IncludeItemTypes" to types.joinToString(",") { it.wireName })
        }
        isPlayed?.let { query.add("IsPlayed" to if (it) "true" else "false") }
        if (isFavorite == true) query.add("IsFavorite" to "true")
        if (isResumable == true) query.add("Filters" to "IsResumable")
        personIds?.let { query.add("PersonIds" to it) }
        genres?.takeIf { it.isNotEmpty() }?.let { query.add("Genres" to it.joinToString("|")) }
        ids?.let { query.add("Ids" to it.joinToString(",")) }
        // Compared with each item's SortName (the server lowercases both sides).
        nameLessThan?.let { query.add("NameLessThan" to it) }

        val data = execute("GET", "/Users/$uid/Items", query)
        return decode(data)
    }

    /**
     * Just the ids of a library's items, in one request and the server's order:
     * no paging, images or user data. Used to draw a Random order once
     * ([dev.bitstorm.sashimi.core.browse.LibraryItemPager]).
     */
    override suspend fun getItemIds(
        parentId: String?,
        includeTypes: List<ItemType>?,
        sortBy: String,
        sortOrder: String,
        isPlayed: Boolean?,
        isFavorite: Boolean?,
        genres: List<String>?,
    ): List<String> {
        val uid = requireUserId()
        val query =
            mutableListOf(
                "SortBy" to sortBy,
                "SortOrder" to sortOrder,
                "Recursive" to "true",
                "EnableImages" to "false",
                "EnableUserData" to "false",
            )
        parentId?.let { query.add("ParentId" to it) }
        includeTypes?.let { types ->
            query.add("IncludeItemTypes" to types.joinToString(",") { it.wireName })
        }
        isPlayed?.let { query.add("IsPlayed" to if (it) "true" else "false") }
        if (isFavorite == true) query.add("IsFavorite" to "true")
        genres?.takeIf { it.isNotEmpty() }?.let { query.add("Genres" to it.joinToString("|")) }

        val data = execute("GET", "/Users/$uid/Items", query)
        return decode<ItemsResponse>(data).items.map { it.id }
    }

    /** Genre names used in a library, by name (GET /Genres). */
    override suspend fun getGenres(
        parentId: String,
        includeTypes: List<ItemType>?,
    ): List<String> {
        val uid = requireUserId()
        val query =
            mutableListOf(
                "ParentId" to parentId,
                "UserId" to uid,
                "SortBy" to "SortName",
                "SortOrder" to "Ascending",
                "Recursive" to "true",
                "EnableImages" to "false",
                "EnableUserData" to "false",
            )
        includeTypes?.let { types ->
            query.add("IncludeItemTypes" to types.joinToString(",") { it.wireName })
        }
        val data = execute("GET", "/Genres", query)
        return decode<ItemsResponse>(data).items.map { it.name }.filter { it.isNotBlank() }
    }

    override suspend fun search(
        query: String,
        limit: Int,
    ): List<BaseItemDto> {
        val uid = requireUserId()
        val data =
            execute(
                "GET",
                "/Users/$uid/Items",
                query =
                    listOf(
                        "SearchTerm" to query,
                        "Limit" to "$limit",
                        "Fields" to
                            "Overview,PrimaryImageAspectRatio,CommunityRating,OfficialRating," +
                            "Genres,Taglines,ParentBackdropImageTags,BackdropImageTags,UserData," +
                            "ParentId,Path,MediaStreams,ProviderIds",
                        "EnableImageTypes" to "Primary,Backdrop,Thumb",
                        "IncludeItemTypes" to "Movie,Series",
                        "Recursive" to "true",
                    ),
            )
        return decode<ItemsResponse>(data).items
    }

    /**
     * Titles the server considers similar to [itemId], for the detail page's
     * "More Like This" row (#253). The endpoint takes no image-type filter;
     * image tags come back by default. MediaStreams feeds the quality badge.
     */
    override suspend fun getSimilarItems(
        itemId: String,
        limit: Int,
    ): List<BaseItemDto> {
        val uid = requireUserId()
        val data =
            execute(
                "GET",
                "/Items/$itemId/Similar",
                query =
                    listOf(
                        "userId" to uid,
                        "limit" to "$limit",
                        "fields" to "PrimaryImageAspectRatio,CommunityRating,OfficialRating,UserData,MediaStreams",
                    ),
            )
        return decode<ItemsResponse>(data).items
    }

    // MARK: - People

    /**
     * Every Movie and Series visible to this user that credits [personId].
     * `/Items` is paged, so follow the pages rather than silently cutting a long
     * filmography off at the first [pageSize].
     */
    override suspend fun getPersonMedia(
        personId: String,
        pageSize: Int,
    ): List<BaseItemDto> {
        val size = pageSize.coerceAtLeast(1)
        val media = mutableListOf<BaseItemDto>()
        while (true) {
            val page =
                getItems(
                    includeTypes = listOf(ItemType.MOVIE, ItemType.SERIES),
                    limit = size,
                    startIndex = media.size,
                    personIds = personId,
                )
            if (page.items.isEmpty()) break
            media += page.items
            if (media.size >= page.totalRecordCount || page.items.size < size) break
        }
        return media
    }

    /**
     * People on this server matching [name]. Person ids are server-scoped, so a
     * person from another server has to be resolved here by name.
     */
    override suspend fun searchPeople(
        name: String,
        limit: Int,
    ): List<PersonInfo> {
        val uid = requireUserId()
        val data =
            execute(
                "GET",
                "/Persons",
                query =
                    listOf(
                        "SearchTerm" to name,
                        "UserId" to uid,
                        "Limit" to "${limit.coerceAtLeast(1)}",
                        "EnableImages" to "true",
                    ),
            )
        return decode<ItemsResponse>(data).items.map { person ->
            PersonInfo(id = person.id, name = person.name, primaryImageTag = person.imageTags?.get("Primary"))
        }
    }

    /**
     * A separate client bound to one saved server, sharing this client's device
     * identity and OkHttp connection pool. Cross-server features use one of these
     * per server instead of repointing the shared client (the source of the
     * hardest bugs on the Apple side). It has no [sessionExpiredHandler]: a 401
     * from a non-active server must never sign the user out of the active one.
     */
    fun forServer(
        serverUrl: String,
        credential: Credential,
        userId: String,
    ): JellyfinClient = sibling().also { it.configure(serverUrl, credential, userId) }

    /**
     * This client as it is now, staying that way when this one is moved to another
     * entry: for steps that belong together, like a stream and the end of its encode.
     */
    override fun pinned(): JellyfinClient =
        sibling().also {
            it.account = account
            it.signIns = signIns
            it.sessionExpiredHandler = sessionExpiredHandler
        }

    override fun forThisAccount(): JellyfinClient = pinned().also { it.goesOnWithNewerSignIn = true }

    /**
     * A credential-less client for probing a server the user is about to add.
     * The Add Server sheet used to repoint the shared client at the candidate,
     * which left the live session's progress reports, socket and Home refreshes
     * talking to the probe URL with no token (#318).
     */
    fun forProbe(serverUrl: String): JellyfinClient = signedOutAt(serverUrl, installId)

    override fun forSignIn(
        serverUrl: String,
        deviceId: String,
    ): JellyfinClient = signedOutAt(serverUrl, deviceId)

    private fun signedOutAt(
        serverUrl: String,
        deviceId: String,
    ) = sibling().also { it.account = nobody.copy(server = serverUrl.toHttpUrlOrNull(), deviceId = deviceId) }

    /** On a client with no [sessionExpiredHandler], so a refusal says nothing about the live session. */
    override suspend fun endSession(
        serverUrl: String,
        credential: Credential,
    ) {
        oneShortTry(serverUrl, credential).execute("POST", "/Sessions/Logout", isSignInStep = true)
    }

    override suspend fun isRefused(
        serverUrl: String,
        credential: Credential,
    ): Boolean =
        try {
            oneShortTry(serverUrl, credential).execute("GET", "/Users/Me", isSignInStep = true)
            false
        } catch (e: JellyfinError) {
            e is JellyfinError.SessionExpired
        }

    private fun oneShortTry(
        serverUrl: String,
        credential: Credential,
    ) = sibling(signInTimeoutMillis = SIGN_OUT_TIMEOUT_MS).also { it.configure(serverUrl, credential, userId = null) }

    private fun sibling(signInTimeoutMillis: Long = this.signInTimeoutMillis): JellyfinClient =
        JellyfinClient(
            deviceId = deviceId,
            clientName = clientName,
            deviceName = deviceName,
            clientVersion = clientVersion,
            httpClient = httpClient,
            signInTimeoutMillis = signInTimeoutMillis,
        )

    /**
     * One random item for the Shuffle button. `parentId` is the library or
     * series id; `includeTypes` scopes to movies or episodes. Port of the Swift
     * getRandomItem (SortBy=Random, limit 1).
     */
    override suspend fun getRandomItem(
        parentId: String,
        includeTypes: List<ItemType>,
    ): BaseItemDto? =
        getItems(
            parentId = parentId,
            includeTypes = includeTypes,
            sortBy = "Random",
            limit = 1,
        ).items.firstOrNull()

    /** Full item fetch — same Fields list as Swift (People + LocalTrailerCount). */
    override suspend fun getItem(itemId: String): BaseItemDto {
        val uid = requireUserId()
        val data =
            execute(
                "GET",
                "/Users/$uid/Items/$itemId",
                query =
                    listOf(
                        "Fields" to
                            "Overview,PrimaryImageAspectRatio,CommunityRating,OfficialRating," +
                            "Genres,Taglines,People,UserData,Chapters,ParentBackdropImageTags," +
                            "RemoteTrailers,LocalTrailerCount,Trickplay,ProviderIds,CanDelete",
                        // Logo/Banner too, so their tags reach the logo and banner URLs.
                        "EnableImageTypes" to "Primary,Backdrop,Thumb,Logo,Banner",
                    ),
            )
        return decode(data)
    }

    override suspend fun getSeasons(seriesId: String): List<BaseItemDto> {
        val uid = requireUserId()
        val data =
            execute(
                "GET",
                "/Shows/$seriesId/Seasons",
                query =
                    listOf(
                        "UserId" to uid,
                        "Fields" to "Overview,PrimaryImageAspectRatio",
                    ),
            )
        return decode<ItemsResponse>(data).items
    }

    override suspend fun getEpisodes(
        seriesId: String,
        seasonId: String?,
    ): List<BaseItemDto> {
        val uid = requireUserId()
        val query =
            mutableListOf(
                "UserId" to uid,
                // Trickplay so an auto-play-next episode (resolved from this list)
                // still has scrub thumbnails.
                "Fields" to "Overview,PrimaryImageAspectRatio,CommunityRating,ImageTags,PremiereDate,MediaStreams,Trickplay",
                "EnableImageTypes" to "Primary,Thumb",
            )
        seasonId?.let { query.add("SeasonId" to it) }
        val data = execute("GET", "/Shows/$seriesId/Episodes", query)
        return decode<ItemsResponse>(data).items
    }

    // MARK: - Watched / favorites

    override suspend fun markPlayed(itemId: String) {
        val uid = requireUserId()
        execute("POST", "/Users/$uid/PlayedItems/$itemId")
    }

    override suspend fun markUnplayed(itemId: String) {
        val uid = requireUserId()
        execute("DELETE", "/Users/$uid/PlayedItems/$itemId")
    }

    suspend fun markFavorite(itemId: String) {
        val uid = requireUserId()
        execute("POST", "/Users/$uid/FavoriteItems/$itemId")
    }

    suspend fun removeFavorite(itemId: String) {
        val uid = requireUserId()
        execute("DELETE", "/Users/$uid/FavoriteItems/$itemId")
    }

    /**
     * Sets only the resume position, leaving played/favorite alone. Jellyfin
     * 10.9+ takes `/UserItems/{id}/UserData`; an older server 404s there and
     * takes the per-user path instead.
     */
    override suspend fun setPlaybackPosition(
        itemId: String,
        positionTicks: Long,
    ) {
        val uid = requireUserId()
        val body = buildJsonObject { put("PlaybackPositionTicks", positionTicks) }.toString()
        try {
            execute("POST", "/UserItems/$itemId/UserData", query = listOf("userId" to uid), jsonBody = body)
        } catch (e: JellyfinError.HttpError) {
            if (e.statusCode != 404) throw e
            execute("POST", "/Users/$uid/Items/$itemId/UserData", jsonBody = body)
        }
    }

    /**
     * Asks the Continue Watching plugin to hide [episodeId]'s series from Next
     * Up. False when the server has no such endpoint (no plugin, or one older
     * than the hide feature): the caller then hides it locally.
     */
    override suspend fun hideFromContinueWatching(episodeId: String): Boolean {
        val uid = requireUserId()
        return try {
            execute("POST", "/ContinueWatching/Hidden/$episodeId", query = listOf("userId" to uid))
            true
        } catch (e: JellyfinError.HttpError) {
            if (e.statusCode == 404) false else throw e
        }
    }

    /** Undoes [hideFromContinueWatching]. Idempotent on the server. */
    override suspend fun unhideFromContinueWatching(episodeId: String) {
        val uid = requireUserId()
        execute("DELETE", "/ContinueWatching/Hidden/$episodeId", query = listOf("userId" to uid))
    }

    // MARK: - Detail: media info / trailers / ancestors / admin

    /**
     * Lightweight PlaybackInfo GET for the detail media badges
     * (resolution/codec/audio). No DeviceProfile — it only reads the file's
     * MediaStreams off mediaSources.first, which are unaffected by negotiation.
     * The real DeviceProfile POST negotiation the player uses is
     * [postPlaybackInfo] (driven by PlaybackEngine).
     */
    override suspend fun getPlaybackInfo(itemId: String): PlaybackInfoResponse {
        val uid = requireUserId()
        val data = execute("GET", "/Items/$itemId/PlaybackInfo", query = listOf("UserId" to uid))
        return decode(data)
    }

    /**
     * The real playback negotiation: POST /Items/{id}/PlaybackInfo with the
     * Android [DeviceProfile] and the streaming caps, returning the server's
     * chosen MediaSource(s) (SupportsDirectPlay/Stream, TranscodingUrl,
     * PlaySessionId). Port of the Swift getPlaybackInfo POST. See
     * [PlaybackInfoRequest] for the body and [NegotiationFlags] for the Enable*
     * derivation (Force Direct Play vs an explicit Quality pick).
     */
    override suspend fun postPlaybackInfo(
        itemId: String,
        deviceProfile: DeviceProfile,
        maxStreamingBitrate: Int,
        startTimeTicks: Long?,
        audioStreamIndex: Int?,
        subtitleStreamIndex: Int?,
        forceDirectPlay: Boolean,
        forceTranscode: Boolean,
        mediaSourceId: String,
        allowVideoStreamCopy: Boolean,
    ): PlaybackInfoResponse {
        val uid = requireUserId()
        val flags = NegotiationFlags.derive(forceDirectPlay = forceDirectPlay, forceTranscode = forceTranscode)
        val request =
            PlaybackInfoRequest(
                userId = uid,
                maxStreamingBitrate = maxStreamingBitrate,
                startTimeTicks = startTimeTicks,
                mediaSourceId = mediaSourceId,
                audioStreamIndex = audioStreamIndex,
                subtitleStreamIndex = subtitleStreamIndex,
                deviceProfile = deviceProfile,
                enableDirectPlay = flags.enableDirectPlay,
                enableDirectStream = flags.enableDirectStream,
                enableTranscoding = flags.enableTranscoding,
                allowVideoStreamCopy = allowVideoStreamCopy,
            )
        val body = playbackJson.encodeToString(request)
        val data =
            execute(
                method = "POST",
                path = "/Items/$itemId/PlaybackInfo",
                query = listOf("UserId" to uid),
                jsonBody = body,
            )
        return decode(data)
    }

    /**
     * Measures downstream bandwidth to this server from `/Playback/BitrateTest`
     * in bits/second, or null when nothing usable arrived. Streams the
     * response and stops at the probe's time or byte budget, whichever comes
     * first, so a slow link yields a partial-result estimate instead of a
     * timeout (Roku's fixed 8 MB / 20 s probe failed on exactly the links that
     * needed it, and fell back to 20 Mbps). See [BandwidthProbeMath].
     */
    override suspend fun measureBandwidth(): Int? =
        withContext(Dispatchers.IO) {
            val from = account
            val url = from.buildUrl("/Playback/BitrateTest", listOf("Size" to BandwidthProbeMath.MAX_BYTES.toString()))
            val probeClient =
                httpClient
                    .newBuilder()
                    .readTimeout(BandwidthProbeMath.MAX_DURATION_MS, TimeUnit.MILLISECONDS)
                    .callTimeout(BandwidthProbeMath.MAX_DURATION_MS + PROBE_CONNECT_ALLOWANCE_MS, TimeUnit.MILLISECONDS)
                    .build()
            val request =
                Request
                    .Builder()
                    .url(url)
                    .header(AUTHORIZATION_HEADER, authorizationHeader(from))
                    .build()
            val call = probeClient.newCall(request)
            runCatchingCancellable {
                call.execute().use { response ->
                    if (!response.isSuccessful) return@runCatchingCancellable null
                    val input = response.body?.byteStream() ?: return@runCatchingCancellable null
                    val buffer = ByteArray(16 * 1024)
                    var total = 0L
                    var steadyBytes = 0L
                    var first = 0L
                    var steadyStart = 0L
                    var last = 0L
                    while (total < BandwidthProbeMath.MAX_BYTES) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        last = System.nanoTime() / 1_000_000
                        if (first == 0L) first = last
                        total += read
                        val elapsed = last - first
                        if (elapsed >= BandwidthProbeMath.WARMUP_MS) {
                            if (steadyStart == 0L) steadyStart = last else steadyBytes += read
                        }
                        if (elapsed >= BandwidthProbeMath.MAX_DURATION_MS) break
                    }
                    call.cancel()
                    BandwidthProbeMath.bitsPerSecond(
                        totalBytes = total,
                        totalMs = last - first,
                        steadyBytes = steadyBytes,
                        steadyMs = if (steadyStart == 0L) 0 else last - steadyStart,
                    )
                }
            }.getOrNull()
        }

    /**
     * Fetches a subtitle stream as WebVTT text, allowing the server a long
     * time to answer. The first request for an EMBEDDED track makes Jellyfin
     * extract it by reading the whole media file (68 s measured for a 1080p
     * MKV on the home server; later requests are served from its cache in
     * milliseconds). The player's own 8 s HTTP read timeout would fail that
     * first load, so embedded tracks are fetched here and side-loaded from a
     * local file. Null on any failure.
     */
    override suspend fun fetchSubtitleVtt(
        itemId: String,
        subtitleStreamIndex: Int,
        mediaSourceId: String?,
    ): ByteArray? =
        withContext(Dispatchers.IO) {
            // Authorized by header only: no reason to put the token in a URL as well.
            val from = account
            val url =
                subtitleStreamUrl(from, itemId, subtitleStreamIndex, mediaSourceId, withToken = false) ?: return@withContext null
            val slowClient =
                httpClient
                    .newBuilder()
                    .readTimeout(
                        SUBTITLE_EXTRACT_TIMEOUT_MINUTES,
                        TimeUnit.MINUTES,
                    ).callTimeout(0, TimeUnit.MILLISECONDS)
                    .build()
            runCatchingCancellable {
                slowClient
                    .newCall(
                        Request
                            .Builder()
                            .url(url)
                            .header(AUTHORIZATION_HEADER, authorizationHeader(from))
                            .build(),
                    ).execute()
                    .use { r ->
                        if (r.isSuccessful) r.body?.bytes()?.takeIf { it.isNotEmpty() } else null
                    }
            }.getOrNull()
        }

    /**
     * Tears down a running server transcode. DELETE /Videos/ActiveEncodings with
     * lowercase query keys (deviceId / playSessionId), matching the Swift
     * stopActiveEncoding. Only call when a transcode was actually running.
     */
    override suspend fun stopActiveEncoding(playSessionId: String) {
        // Pinned: the id in the address must be that of the entry whose token goes with it.
        pinned().run {
            execute(
                method = "DELETE",
                path = "/Videos/ActiveEncodings",
                query = listOf("deviceId" to account.deviceId, "playSessionId" to playSessionId),
            )
        }
    }

    // MARK: - Shared lists (core.lists.SharedListsService)

    /**
     * A raw call for [dev.bitstorm.sashimi.core.lists.SharedListsService],
     * which owns the playlist and DisplayPreferences shapes. A 403 here is
     * [JellyfinError.Forbidden]: the server refusing a change to someone
     * else's list, never an expired session (as for every request now).
     */
    internal suspend fun listsRequest(
        method: String,
        path: String,
        query: List<Pair<String, String>> = emptyList(),
        jsonBody: String? = null,
    ): String = execute(method, path, query, jsonBody)

    /** The signed-in user's id, for list calls; throws when signed out. */
    internal fun listsUserId(): String = requireUserId()

    /**
     * A list call whose error answers carry meaning (the Watchlist's Plex link:
     * 409 names the linked account, 422 is Plex refusing the token). Every
     * status comes back as a [RawReply] except 401/403, which act as in
     * [listsRequest]: a 401 is a dead Jellyfin session, a 403 is [JellyfinError.Forbidden].
     * A network failure throws [JellyfinError.NetworkError]; GET/DELETE retry (see [send]).
     */
    internal suspend fun listsExchange(
        method: String,
        path: String,
        query: List<Pair<String, String>> = emptyList(),
        jsonBody: String? = null,
    ): RawReply {
        val response = send(method, path, query, jsonBody)
        val body = (if (response.isSuccessful) response.body() else response.errorBody())?.string() ?: ""
        return RawReply(response.code(), body)
    }

    // MARK: - Admin dashboard (verified against Jellyfin 12.2, see plans/sashimi-android)

    /** `GET /Users/Me`: the signed-in user with their policy (the admin gate). */
    suspend fun getCurrentUser(): CurrentUserDto = decode(execute("GET", "/Users/Me"))

    override suspend fun conversionRights(): ConversionRights {
        val policy = getCurrentUser().policy
        return ConversionRights(video = policy?.mayConvertVideo != false, audio = policy?.mayConvertAudio != false)
    }

    override fun withoutScrubPictures(path: String): String = path + (if ('?' in path) "&" else "?") + "enableTrickplay=false"

    /** Every session the server saw in the last 16 minutes (all users, for an admin). */
    suspend fun getAdminSessions(): List<SessionInfoDto> =
        decode(execute("GET", "/Sessions", query = listOf("activeWithinSeconds" to "960")))

    suspend fun getActivityLog(limit: Int): List<ActivityLogEntryDto> =
        decode<ActivityLogResult>(
            execute("GET", "/System/ActivityLog/Entries", query = listOf("limit" to limit.toString())),
        ).items

    suspend fun getScheduledTasks(): List<ScheduledTaskDto> = decode(execute("GET", "/ScheduledTasks"))

    suspend fun getSystemInfo(): SystemInfoDto = decode(execute("GET", "/System/Info"))

    /** Null when the server has no storage endpoint (it is newer than 10.9). */
    suspend fun getStorage(): SystemStorageDto? =
        try {
            decode<SystemStorageDto>(execute("GET", "/System/Info/Storage"))
        } catch (e: JellyfinError.HttpError) {
            if (e.statusCode == 404) null else throw e
        }

    suspend fun getEncodingOptions(): EncodingOptionsDto = decode(execute("GET", "/System/Configuration/encoding"))

    // MARK: - Server plugins (Settings › Server Plugins)

    /** For an administrator: every plugin the server has, in whatever state. */
    suspend fun getInstalledPlugins(): List<InstalledPlugin> = decode(execute("GET", "/Plugins"))

    /**
     * Whether something on the server answers [route]. A refusal counts: it is there.
     * Throws when the server can't be asked, which says nothing about the route.
     */
    suspend fun hasRoute(route: PluginRoute): Boolean =
        try {
            execute("GET", route.path, route.query)
            true
        } catch (e: JellyfinError.Forbidden) {
            true
        } catch (e: JellyfinError.HttpError) {
            if (e.statusCode == 404) false else throw e
        }

    suspend fun stopSession(sessionId: String) {
        execute("POST", "/Sessions/$sessionId/Playing/Stop")
    }

    /** Shows [text] on the viewer's screen for [timeoutMs]. */
    suspend fun sendSessionMessage(
        sessionId: String,
        text: String,
        timeoutMs: Long = 10_000,
    ) {
        val body = json.encodeToString(SessionMessage(header = "Sashimi", text = text, timeoutMs = timeoutMs))
        execute("POST", "/Sessions/$sessionId/Message", jsonBody = body)
    }

    // MARK: - Remote control (session socket, issue #161)

    /** Declares what this session accepts. Re-sent on every socket open: the server forgets it with the session. */
    suspend fun reportCapabilities(capabilities: ClientCapabilitiesDto = RemoteProtocol.CAPABILITIES) {
        execute("POST", "/Sessions/Capabilities/Full", jsonBody = json.encodeToString(capabilities))
    }

    /**
     * The active server's session socket, or null when signed out. Authenticated
     * by header: Jellyfin refuses `/socket?api_key=` with 403.
     */
    fun remoteTarget(): RemoteTarget? {
        val now = account
        if (now.server == null || now.token == null || now.userId == null) return null
        return RemoteTarget(
            socketUrl = now.buildUrl("/socket", listOf("deviceId" to now.deviceId)),
            authorization = authorizationHeader(now),
        )
    }

    /** Opens session sockets over this client's connection pool. */
    fun remoteSocketConnector(): RemoteSocketConnector = OkHttpRemoteSocketConnector.forSockets(httpClient)

    // MARK: - Channels (the Channels plugin)

    /** In the guide's order. Empty without the plugin. */
    suspend fun getVirtualChannels(): List<VirtualChannel> = fromChannels(emptyList()) { decode(execute("GET", "/VirtualChannels")) }

    /** Null when the channel is off the air, or gone. */
    suspend fun getChannelNowPlaying(channelId: String): ChannelNowPlaying? =
        fromChannels(null) {
            // Off the air is an answer without content.
            execute("GET", "/VirtualChannels/$channelId/NowPlaying").ifBlank { null }?.let { decode<ChannelNowPlaying>(it) }
        }

    /** Every channel's programmes for the next [hours], up to a week. Empty without the plugin. */
    suspend fun getChannelGuide(hours: Double): List<ChannelGuide> =
        fromChannels(emptyList()) { decode(execute("GET", "/VirtualChannels/Guide", query = listOf("hours" to hours.toString()))) }

    private inline fun <T> fromChannels(
        missing: T,
        ask: () -> T,
    ): T =
        try {
            ask()
        } catch (e: JellyfinError.HttpError) {
            if (e.statusCode == 404) missing else throw e
        }

    // MARK: - Managing the channels (the Channels plugin from 0.11 on, administrators only)

    /** A 404 is a server without the plugin, or with an older one. */
    suspend fun getManagedChannels(): List<ManagedChannel> = decode(manageChannels("GET"))

    /** Where a title airs, one answer for each daypart of each channel. */
    suspend fun getChannelMembership(itemId: String): List<ChannelMembership> =
        decode(manageChannels("GET", "/Membership", listOf("itemId" to itemId)))

    /** The keys of the logos a channel can have. */
    suspend fun getChannelLogoKeys(): List<String> = decode(execute("GET", "/VirtualChannels/Logos"))

    /** With [seedItemId] on it from the start, when there is one. */
    suspend fun createManagedChannel(
        name: String,
        logo: String?,
        seedItemId: String?,
    ): ManagedChannel = decode(manageChannels("POST", jsonBody = json.encodeToString(NewChannelBody(name, logo, seedItemId))))

    /** Null leaves something as it is; an empty [logo] takes it away. */
    suspend fun updateManagedChannel(
        channelId: String,
        name: String? = null,
        logo: String? = null,
    ): ManagedChannel = decode(manageChannels("PATCH", "/$channelId", jsonBody = json.encodeToString(ChannelChangeBody(name, logo))))

    suspend fun deleteManagedChannel(channelId: String) {
        manageChannels("DELETE", "/$channelId")
    }

    /** Without a [daypart] the server picks one. */
    suspend fun addToChannel(
        channelId: String,
        itemId: String,
        daypart: Int?,
    ): ManagedChannel =
        decode(manageChannels("POST", "/$channelId/Items", jsonBody = json.encodeToString(ChannelItemBody(itemId, daypart))))

    suspend fun removeFromChannel(
        channelId: String,
        itemId: String,
        daypart: Int?,
    ): ManagedChannel =
        decode(manageChannels("DELETE", "/$channelId/Items/$itemId", listOfNotNull(daypart?.let { "daypartIndex" to it.toString() })))

    /** As [execute], with the plugin's own words on why it refused. */
    private suspend fun manageChannels(
        method: String,
        path: String = "",
        query: List<Pair<String, String>> = emptyList(),
        jsonBody: String? = null,
    ): String {
        // Deleted or taken out twice, the second answer would say there is no such thing.
        val response = send(method, "/VirtualChannels/Manage$path", query, jsonBody, mayRepeat = method == "GET")
        if (response.isSuccessful) return response.body()?.string() ?: ""
        val answer = response.errorBody()?.string().orEmpty()
        val words = runCatchingCancellable { json.decodeFromString<ProblemBody>(answer).detail }.getOrNull()?.trim()
        throw JellyfinError.HttpError(response.code(), words?.ifEmpty { null })
    }

    /** One of the server's logos by its key, whichever a season shows on the channel today. */
    fun channelLogoUrl(key: String): String? = account.takeIf { it.server != null }?.buildUrl("/VirtualChannels/Logos/$key")

    /** Null for a channel without one. [inWhite] is the plain shape, to lay over a picture. */
    fun channelLogoUrl(
        channel: VirtualChannel,
        inWhite: Boolean = false,
    ): String? {
        val logo = channel.logo?.takeIf { it.isNotEmpty() } ?: return null
        val now = account.takeIf { it.server != null } ?: return null
        // The plugin doesn't read "logo": it makes a new picture a new address.
        val query = listOfNotNull("logo" to logo, if (inWhite) "style" to "mono" else null)
        return now.buildUrl("/VirtualChannels/${channel.id}/Logo", query)
    }

    /**
     * External VTT subtitle stream URL for app/player-side rendering (never
     * burn-in). Port of the Swift SubtitleManager URL (note the itemId appears
     * twice). The api_key rides in the URL so Media3 can side-load it without
     * custom auth headers.
     */
    override fun subtitleStreamUrl(
        itemId: String,
        subtitleStreamIndex: Int,
        mediaSourceId: String?,
    ): String? = subtitleStreamUrl(account, itemId, subtitleStreamIndex, mediaSourceId, withToken = true)

    private fun subtitleStreamUrl(
        from: Account,
        itemId: String,
        subtitleStreamIndex: Int,
        mediaSourceId: String?,
        withToken: Boolean,
    ): String? {
        val base = from.server ?: return null
        val token = from.token ?: return null
        val builder =
            base
                .newBuilder()
                .addPathSegments("Videos/$itemId/$itemId/Subtitles/$subtitleStreamIndex/Stream.vtt")
        if (withToken) builder.addQueryParameter("api_key", token)
        mediaSourceId?.let { builder.addQueryParameter("MediaSourceId", it) }
        return builder.build().toString()
    }

    /**
     * Local trailer items (from Trailarr etc.) that Jellyfin exposes as playable
     * Trailer items. The endpoint returns a JSON array directly. Port of Swift
     * getLocalTrailers — drives the local-first Trailer button.
     */
    override suspend fun getLocalTrailers(itemId: String): List<BaseItemDto> {
        val uid = requireUserId()
        val data = execute("GET", "/Users/$uid/Items/$itemId/LocalTrailers")
        return runCatchingCancellable { decode<List<BaseItemDto>>(data) }.getOrDefault(emptyList())
    }

    /**
     * The theme song item id for a series, or null when the server has none.
     *
     * A miss is the normal outcome — roughly 41% of a typical library has no
     * theme — so the caller treats null as "stay silent", never as an error.
     * Throws like every other call when the request itself fails, which lets
     * the caller tell "definitely no theme" (cacheable) from "could not ask"
     * (retry next visit).
     */
    override suspend fun getThemeSongItemId(itemId: String): String? {
        val data = execute("GET", "/Items/$itemId/ThemeMedia")
        return decode<ThemeMediaResponse>(data)
            .themeSongsResult
            ?.items
            ?.firstOrNull()
            ?.id
    }

    /**
     * Theme song audio stream URL for a theme item id resolved by
     * [getThemeSongItemId]. Like [getPlaybackURL] the api_key stays in the URL:
     * ExoPlayer fetches this itself and cannot carry the auth header.
     */
    override fun themeAudioStreamUrl(themeItemId: String): String? {
        val from = account
        val base = from.server?.toString() ?: return null
        val token = from.token ?: return null
        return ThemeMediaUrlBuilder.audioStreamUrl(base, themeItemId, token)
    }

    /**
     * Ancestors of an item (used to resolve the owning library's name for the
     * Continue Watching row). Port of Swift getItemAncestors.
     */
    override suspend fun getItemAncestors(itemId: String): List<BaseItemDto> {
        val uid = requireUserId()
        val data = execute("GET", "/Items/$itemId/Ancestors", query = listOf("UserId" to uid))
        return decode(data)
    }

    /** Admin: all the server says about a title, to change some of it and give it back ([updateItem]). */
    suspend fun getItemToEdit(itemId: String): JsonObject = decode(execute("GET", "/Users/${requireUserId()}/Items/$itemId"))

    /** Admin: replaces a title's metadata with [item], which has to be whole. */
    suspend fun updateItem(
        itemId: String,
        item: JsonObject,
    ) {
        execute("POST", "/Items/$itemId", jsonBody = item.toString())
    }

    /** Admin: full metadata + image refresh. Port of Swift refreshMetadata. */
    suspend fun refreshMetadata(
        itemId: String,
        replaceImages: Boolean = false,
    ) {
        val query =
            mutableListOf(
                "Recursive" to "true",
                "MetadataRefreshMode" to "FullRefresh",
                "ImageRefreshMode" to "FullRefresh",
            )
        if (replaceImages) query.add("ReplaceAllImages" to "true")
        execute("POST", "/Items/$itemId/Refresh", query)
    }

    suspend fun getArtwork(itemId: String): List<ItemArtwork> = decode(execute("GET", "/Items/$itemId/Images"))

    /** What the server's providers have for a title, in its own language or in all of them. */
    suspend fun getOfferedArtwork(
        itemId: String,
        kind: ArtworkKind,
        allLanguages: Boolean,
    ): List<OfferedArtwork> {
        val query = listOf("type" to kind.wire, "includeAllLanguages" to "$allLanguages")
        return decode<OfferedArtworkPage>(execute("GET", "/Items/$itemId/RemoteImages", query)).images.orEmpty()
    }

    /** Admin: the server fetches the picture at [url] itself. Asked only once: a backdrop would be added again. */
    suspend fun useArtwork(
        itemId: String,
        kind: ArtworkKind,
        url: String,
    ) {
        val query = listOf("type" to kind.wire, "imageUrl" to url)
        execute("POST", "/Items/$itemId/RemoteImages/Download", query, mayRepeat = false)
    }

    /** Admin. Asked only once: the next one has moved up to its place by then. */
    suspend fun deleteArtwork(
        itemId: String,
        artwork: ItemArtwork,
    ) {
        execute("DELETE", "/Items/$itemId/Images/${artwork.type}/${artwork.index ?: 0}", mayRepeat = false)
    }

    /** Admin: delete an item from the server. Port of Swift deleteItem. */
    suspend fun deleteItem(itemId: String) {
        execute("DELETE", "/Items/$itemId")
    }

    // MARK: - Playback reporting

    override suspend fun reportPlaybackStart(
        itemId: String,
        positionTicks: Long,
        playSessionId: String?,
        playMethod: String,
    ) {
        val body = playbackReportBody(itemId, positionTicks, playSessionId, isPaused = false, playMethod = playMethod)
        execute("POST", "/Sessions/Playing", jsonBody = body)
    }

    override suspend fun reportPlaybackProgress(
        itemId: String,
        positionTicks: Long,
        isPaused: Boolean,
        playSessionId: String?,
    ) {
        val body = playbackReportBody(itemId, positionTicks, playSessionId, isPaused = isPaused)
        execute("POST", "/Sessions/Playing/Progress", jsonBody = body)
    }

    override suspend fun reportPlaybackStopped(
        itemId: String,
        positionTicks: Long,
        playSessionId: String?,
    ) {
        execute("POST", "/Sessions/Playing/Stopped", jsonBody = playbackReportBody(itemId, positionTicks, playSessionId))
    }

    // MARK: - Media segments

    /**
     * Jellyfin's native `/MediaSegments` (10.10+) first, falling back to Intro Skipper's
     * private `/Episode/{id}/IntroSkipperSegments` when the server predates it (404) or
     * has nothing there. The plugin route has broken the skip button twice by moving
     * underneath us; the native API is where the plugin writes its results anyway.
     */
    override suspend fun getMediaSegments(itemId: String): List<MediaSegmentDto> {
        val native =
            try {
                val response: MediaSegmentsResponse = decode(execute("GET", "/MediaSegments/$itemId"))
                response.items.map { item ->
                    MediaSegmentDto(
                        id = item.id,
                        type = MediaSegmentType.fromNativeType(item.type),
                        startSeconds = item.startTicks / Ticks.PER_SECOND.toDouble(),
                        endSeconds = item.endTicks / Ticks.PER_SECOND.toDouble(),
                    )
                }
            } catch (e: JellyfinError.HttpError) {
                if (e.statusCode == 404) emptyList() else throw e
            }
        return native.ifEmpty { getIntroSkipperSegments(itemId) }
    }

    private suspend fun getIntroSkipperSegments(itemId: String): List<MediaSegmentDto> {
        val data =
            try {
                execute("GET", "/Episode/$itemId/IntroSkipperSegments")
            } catch (e: JellyfinError.HttpError) {
                if (e.statusCode == 404) return emptyList() else throw e
            }
        val segmentsDict: Map<String, IntroSkipperSegment> = decode(data)
        return segmentsDict.map { (key, segment) ->
            MediaSegmentDto(
                id = "$itemId-$key",
                type = MediaSegmentType.fromKey(key),
                startSeconds = segment.start,
                endSeconds = segment.end,
            )
        }
    }

    // MARK: - URL builders

    override fun buildURL(path: String): String? {
        val base = currentServerUrl ?: return null
        val fullPath = if (path.startsWith("/")) path else "/$path"
        return base + fullPath
    }

    /**
     * An item image. Pass the server's image [tag] whenever it is known: the
     * image cache is keyed by URL, so without it a picture the server replaced
     * keeps showing the cached old one.
     */
    override fun imageURL(
        itemId: String,
        imageType: String,
        maxWidth: Int,
        tag: String?,
    ): String? = account.server?.imageURL(itemId, imageType, maxWidth, tag)

    override fun imageURL(
        ref: ImageRef,
        maxWidth: Int,
    ): String? = imageURL(ref.itemId, ref.type, maxWidth, ref.tag)

    override fun personImageURL(
        personId: String,
        maxWidth: Int,
        tag: String?,
    ): String? = account.server?.imageURL(personId, "Primary", maxWidth, tag)

    /**
     * Static (direct-play) stream URL. The api_key stays in the URL on purpose:
     * this is handed to the media player, which fetches the stream itself and
     * has no supported way to attach auth headers (ported comment from Swift).
     */
    override fun getPlaybackURL(
        itemId: String,
        mediaSourceId: String,
        container: String?,
    ): String? {
        val from = account
        val base = from.server ?: return null
        val token = from.token ?: return null
        // MediaSourceInfo.Container is ffprobe's format name, a comma list for
        // the ISO family ("mov,mp4,m4a,3gp,3g2,mj2"). Spliced in whole it made
        // "stream.mov,mp4,m4a,..." and a Container= the server cannot parse.
        val ext =
            container
                ?.substringBefore(',')
                ?.trim()
                ?.takeIf { it.isNotEmpty() } ?: "mp4"
        return base
            .newBuilder()
            .addPathSegments("Videos/$itemId/stream.$ext")
            .addQueryParameter("Static", "true")
            .addQueryParameter("MediaSourceId", mediaSourceId)
            .addQueryParameter("Container", ext)
            .addQueryParameter("api_key", token)
            .addQueryParameter("DeviceId", from.deviceId)
            .build()
            .toString()
    }

    companion object {
        /** The header [Connection.authorization] is sent under. */
        const val AUTHORIZATION_HEADER = "Authorization"

        private val JSON_MEDIA_TYPE = "application/json".toMediaType()

        /** See [fetchSubtitleVtt]. */
        private const val SUBTITLE_EXTRACT_TIMEOUT_MINUTES = 4L

        /** Connection setup allowed on top of the probe's own time budget. */
        private const val PROBE_CONNECT_ALLOWANCE_MS = 5_000L

        /** See [send]. */
        private const val PAGE_CONNECT_TIMEOUT_SECONDS = 10L
        private const val PAGE_CONNECT_RETRIES = 1

        /** See [endSession]. */
        private const val SIGN_OUT_TIMEOUT_MS = 5_000L

        /** For this install (kept for good), and for each sign-in (kept with its token). */
        fun newDeviceId(): String = UUID.randomUUID().toString()

        private fun defaultHttpClient(): OkHttpClient =
            OkHttpClient
                .Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .callTimeout(120, TimeUnit.SECONDS)
                .build()
    }
}

/** The same threads and limits, and a queue of its own. */
private fun Dispatcher.withOwnLine(): Dispatcher {
    val shared = this
    return Dispatcher(executorService).apply {
        maxRequests = shared.maxRequests
        maxRequestsPerHost = shared.maxRequestsPerHost
    }
}

/** A finished list call: its status and body, read whatever the status. */
internal data class RawReply(
    val code: Int,
    val body: String,
)

/**
 * The playback-report JSON, typed on the wire (ticks a number, IsPaused a
 * boolean, ids strings) and escaped by the serializer. It used to be built by
 * hand, parsing each value back to guess its type, so an id made only of
 * digits went out as a number.
 */
internal fun playbackReportBody(
    itemId: String,
    positionTicks: Long,
    playSessionId: String?,
    isPaused: Boolean? = null,
    playMethod: String? = null,
): String =
    buildJsonObject {
        put("ItemId", itemId)
        put("PositionTicks", positionTicks)
        isPaused?.let { put("IsPaused", it) }
        playMethod?.let { put("PlayMethod", it) }
        playSessionId?.let { put("PlaySessionId", it) }
    }.toString()
