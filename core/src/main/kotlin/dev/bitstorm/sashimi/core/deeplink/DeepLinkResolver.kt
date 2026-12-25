package dev.bitstorm.sashimi.core.deeplink

/**
 * What a `sashimi://` deep link resolves to. Port of the iOS ContentView
 * `pendingDeepLink` targets: `sashimi://play/{id}` opens the player,
 * `sashimi://item/{id}` opens the detail page. `sashimi://channel/{id}` is the
 * app's own, from a reminder: no filter in the manifest lets it in from elsewhere.
 */
sealed interface DeepLinkTarget {
    val itemId: String

    data class Play(
        override val itemId: String,
    ) : DeepLinkTarget

    data class Detail(
        override val itemId: String,
    ) : DeepLinkTarget

    data class Channel(
        /** The channel's id. */
        override val itemId: String,
    ) : DeepLinkTarget
}

/**
 * Pure parser for `sashimi://` deep-link URIs, kept in :core so the cold-start
 * "stash until authenticated" flow is unit-testable without Android. Accepts both
 * `sashimi://play/{id}` (host = play) and, defensively, `sashimi:play/{id}`.
 */
object DeepLinkResolver {
    private const val SCHEME = "sashimi"

    /**
     * The ids a link may carry, as on Apple and Roku: a Jellyfin GUID (32 hex
     * digits, with or without dashes) or a Plex rating key (digits). Anything
     * else (`..`, `%2F`, a query smuggled into the path) is not an item.
     */
    private val ITEM_ID =
        Regex("^(?:[0-9a-fA-F]{32}|[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}|[0-9]{1,20})$")

    fun channelLink(channelId: String): String = "$SCHEME://channel/$channelId"

    fun isItemId(id: String): Boolean = ITEM_ID.matches(id)

    fun resolve(uri: String?): DeepLinkTarget? {
        val raw = uri?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val withoutScheme =
            when {
                raw.startsWith("$SCHEME://") -> raw.removePrefix("$SCHEME://")
                raw.startsWith("$SCHEME:") -> raw.removePrefix("$SCHEME:").trimStart('/')
                else -> return null
            }
        // withoutScheme is now "<host>/<id>[/...]" — split off query/fragment first.
        val path = withoutScheme.substringBefore('?').substringBefore('#')
        val segments = path.split('/').filter { it.isNotEmpty() }
        if (segments.size < 2) return null
        val host = segments[0].lowercase()
        val id = segments[1]
        // Refused before anything is requested: the id goes into a server path.
        if (!isItemId(id)) return null
        return when (host) {
            "play" -> DeepLinkTarget.Play(id)
            "item" -> DeepLinkTarget.Detail(id)
            "channel" -> DeepLinkTarget.Channel(id)
            else -> null
        }
    }
}
