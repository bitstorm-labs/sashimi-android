package dev.bitstorm.sashimi.core.server

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** What a saved server runs. */
@Serializable
enum class ServerKind {
    @SerialName("jellyfin")
    JELLYFIN,

    @SerialName("plex")
    PLEX,
}

/**
 * What the app offers on a kind of server. What is off is hidden there, not shown and refused.
 * Requests (Seerr) and downloads already on the device don't depend on it.
 */
data class ServerCapabilities(
    val favorites: Boolean,
    val lists: Boolean,
    val watchlist: Boolean,
    val wrapped: Boolean,
    val channels: Boolean,
    val dashboard: Boolean,
    val serverPlugins: Boolean,
    /** Signing in with a code, and Sign In a TV. */
    val quickConnect: Boolean,
    val settingsSync: Boolean,
    val deleteItem: Boolean,
    val refreshMetadata: Boolean,
    /** Edit Metadata and Edit Artwork. */
    val editItem: Boolean,
    /** Pages for the people in a title. */
    val personPages: Boolean,
    /** The socket that lets the server stop playback here or send a message. */
    val remoteControl: Boolean,
    /** New downloads. */
    val downloads: Boolean,
    val keepNextEpisodes: Boolean,
    /** Auto follows the connection while playing. */
    val adaptiveQuality: Boolean,
    /** Search and the person pages also ask this server while another one is active. */
    val crossServerDiscovery: Boolean,
) {
    companion object {
        val JELLYFIN =
            ServerCapabilities(
                favorites = true,
                lists = true,
                watchlist = true,
                wrapped = true,
                channels = true,
                dashboard = true,
                serverPlugins = true,
                quickConnect = true,
                settingsSync = true,
                deleteItem = true,
                refreshMetadata = true,
                editItem = true,
                personPages = true,
                remoteControl = true,
                downloads = true,
                keepNextEpisodes = true,
                adaptiveQuality = true,
                crossServerDiscovery = true,
            )

        val PLEX =
            ServerCapabilities(
                favorites = false,
                lists = false,
                watchlist = false,
                wrapped = false,
                channels = false,
                dashboard = false,
                serverPlugins = false,
                quickConnect = false,
                settingsSync = false,
                deleteItem = false,
                refreshMetadata = false,
                editItem = false,
                personPages = false,
                remoteControl = false,
                downloads = false,
                keepNextEpisodes = false,
                adaptiveQuality = false,
                crossServerDiscovery = false,
            )

        fun of(kind: ServerKind): ServerCapabilities =
            when (kind) {
                ServerKind.JELLYFIN -> JELLYFIN
                ServerKind.PLEX -> PLEX
            }
    }
}
