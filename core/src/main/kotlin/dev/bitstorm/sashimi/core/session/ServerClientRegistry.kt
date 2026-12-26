package dev.bitstorm.sashimi.core.session

import dev.bitstorm.sashimi.core.network.Credential

/**
 * One client instance per saved server, for work that targets a server other
 * than (or independently of) the active one: the cross-server filmography, a
 * detail route opened from it, and that title's playback, downloads and theme.
 * See [ServerScopedClients] for which client a given piece of work gets.
 *
 * The shared client is never repointed. A cached client is also never
 * reconfigured in place, because a screen may still be holding it: when a
 * server's URL, user or credential changes, a new instance replaces the old one and
 * the old one keeps working against what it was built for until it is dropped.
 */
class ServerClientRegistry<C : Any>(
    private val factory: (server: ServerConfig, credential: Credential) -> C?,
) {
    private data class Entry<C>(
        val server: ServerConfig,
        val credential: Credential,
        val client: C,
    )

    private val entries = HashMap<String, Entry<C>>()

    @Synchronized
    fun clientFor(
        server: ServerConfig,
        credential: Credential,
    ): C? {
        // Only what a client is made of: another name, or the address that answered last, makes no new one.
        val madeOf = server.copy(name = "", plex = server.plex?.copy(lastGoodUri = null))
        val cached = entries[server.id]
        if (cached != null && cached.server == madeOf && cached.credential == credential) {
            return cached.client
        }
        val client = factory(server, credential) ?: return null
        entries[server.id] = Entry(madeOf, credential, client)
        return client
    }
}
