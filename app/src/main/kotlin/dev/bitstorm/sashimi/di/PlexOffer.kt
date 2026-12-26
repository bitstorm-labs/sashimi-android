package dev.bitstorm.sashimi.di

import dev.bitstorm.sashimi.core.plex.PlexTvClient
import dev.bitstorm.sashimi.core.seerr.PlexPinClient

/**
 * Whether a release offers Plex servers. False until browsing and playing from them is in as well:
 * then this is all there is to change. A debug build offers them as soon as it can talk to one.
 */
internal const val OFFERS_PLEX_SERVERS = false

/** Where plex.tv is. Always the real one in a release; a debug build can be sent to a stand-in on the same machine. */
internal data class PlexTvAddresses(
    val signInPage: String = PlexPinClient.SIGN_IN_PAGE,
    val pins: String = PlexPinClient.PINS_URL,
    val user: String = PlexTvClient.USER_URL,
    val resources: String = PlexTvClient.RESOURCES_URL,
)
