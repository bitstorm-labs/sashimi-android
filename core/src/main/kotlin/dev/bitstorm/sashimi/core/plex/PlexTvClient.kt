package dev.bitstorm.sashimi.core.plex

import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.io.IOException

/** The person signed in with Plex. */
@Serializable
data class PlexAccount(
    val uuid: String,
    val username: String,
    val thumb: String? = null,
)

/** One of a server's addresses, as plex.tv lists them. */
@Serializable
data class PlexConnectionInfo(
    val uri: String,
    val isLocal: Boolean = false,
    val isRelay: Boolean = false,
)

/** A Plex server the account can reach. */
class PlexServerChoice(
    /** The server's machine identifier. */
    val id: String,
    val name: String,
    val isOwned: Boolean,
    /** Whose server it is, when it is somebody else's. */
    val sourceTitle: String?,
    /** This account's token for this server alone. Never logged; not a data class, so never printed. */
    val accessToken: String,
    val connections: List<PlexConnectionInfo>,
    /** False while plex.tv says the server is off. One it says nothing about counts as on. */
    val isOnline: Boolean = true,
)

/** plex.tv's own endpoints, asked with the account's token. The PIN that gets it is [dev.bitstorm.sashimi.core.seerr.PlexPinSignIn]'s. */
class PlexTvClient(
    private val accountToken: String,
    identity: PlexIdentity,
    http: OkHttpClient? = null,
    private val userUrl: String = USER_URL,
    private val resourcesUrl: String = RESOURCES_URL,
) {
    private val http = PlexHttp(identity, http ?: PlexHttp.defaultClient)

    suspend fun user(): PlexAccount = PlexJson.account(get(userUrl))

    /** Whether this account has a Plex Pass of its own. */
    suspend fun plexPass(): PlexPass =
        when (PlexJson.isPlexPassActive(get(userUrl))) {
            true -> PlexPass.ACTIVE
            false -> PlexPass.NONE
            null -> PlexPass.UNKNOWN
        }

    /** The servers this account owns or has been let into, each with a token of its own. */
    suspend fun servers(): List<PlexServerChoice> =
        PlexJson.resources(get(resourcesUrl)).mapNotNull { resource ->
            val isServer = resource.provides?.split(',')?.any { it.trim() == "server" } == true
            val id = resource.clientIdentifier
            val token = resource.accessToken
            if (!isServer || id.isNullOrEmpty() || token.isNullOrEmpty()) return@mapNotNull null
            PlexServerChoice(
                id = id,
                name = resource.name.orEmpty(),
                isOwned = resource.owned == true,
                sourceTitle = resource.sourceTitle,
                accessToken = token,
                connections = resource.connections,
                isOnline = resource.presence != false,
            )
        }

    private suspend fun get(url: String): String {
        val reply =
            try {
                http.send(http.request(url.toHttpUrl(), accountToken))
            } catch (_: IOException) {
                throw PlexError.Network
            }
        if (!reply.isSuccessful) throw PlexError.HttpStatus(reply.code)
        return reply.text
    }

    companion object {
        const val USER_URL = "https://plex.tv/api/v2/user"
        const val RESOURCES_URL = "https://clients.plex.tv/api/v2/resources?includeHttps=1&includeRelay=1"
    }
}
