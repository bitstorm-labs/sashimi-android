package dev.bitstorm.sashimi.core.plex

import dev.bitstorm.sashimi.core.session.PlexServerAddress
import dev.bitstorm.sashimi.core.session.PlexServerInfo

/** What plex.tv says of a server, as it is saved. */
val PlexServerChoice.addresses: List<PlexServerAddress> get() = connections.map { PlexServerAddress(it.uri, it.isLocal, it.isRelay) }

fun PlexServerChoice.info(lastGoodUri: String?) =
    PlexServerInfo(
        machineIdentifier = id,
        isOwned = isOwned,
        sharedBy = sourceTitle.takeUnless { isOwned },
        addresses = addresses,
        lastGoodUri = lastGoodUri,
    )
