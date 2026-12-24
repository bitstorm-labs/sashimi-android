package dev.bitstorm.sashimi.core.network

import dev.bitstorm.sashimi.core.model.AuthenticationResult
import dev.bitstorm.sashimi.core.model.PublicSystemInfo

/**
 * The subset of [JellyfinClient] that [dev.bitstorm.sashimi.core.session.SessionManager]
 * drives. Extracted as an interface so the session-manager unit tests can fake
 * the network without a real HTTP stack.
 */
interface JellyfinAuthGateway {
    /** The device id of this install, which every token saved without an id of its own was given to. */
    val installId: String

    /** The server URL the client is currently pointed at, or null. */
    val currentServerUrl: String?

    /**
     * Invoked with the server a non-auth request went to and the token it was
     * sent with, when that receives a 401. SessionManager sets this and gates the
     * actual logout on both being the ACTIVE server's (the 401-only-on-active lesson).
     */
    var sessionExpiredHandler: ((serverUrl: String, refusedToken: String?) -> Unit)?

    fun configure(
        serverUrl: String,
        credential: Credential?,
        userId: String?,
    )

    fun clearCredentials()

    /** A client with no session, for signing in to [serverUrl] as [deviceId] without touching this one. */
    fun forSignIn(
        serverUrl: String,
        deviceId: String,
    ): JellyfinAuthGateway

    /**
     * Ends the session [credential] belongs to on [serverUrl], without touching this
     * client's own. One short try; throws when the server didn't do it.
     */
    suspend fun endSession(
        serverUrl: String,
        credential: Credential,
    )

    /** Whether [serverUrl] says that [credential] is no session of its any more. False when it can't be asked. */
    suspend fun isRefused(
        serverUrl: String,
        credential: Credential,
    ): Boolean

    /** Throws [JellyfinError.SignInRefused] when that may be because of the device id. */
    suspend fun authenticate(
        username: String,
        password: String,
    ): AuthenticationResult

    suspend fun authenticateWithQuickConnect(secret: String): AuthenticationResult

    suspend fun getPublicSystemInfo(): PublicSystemInfo
}
