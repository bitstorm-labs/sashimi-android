package dev.bitstorm.sashimi.core.home

import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.server.MediaServerClient
import dev.bitstorm.sashimi.core.util.runCatchingCancellable

/**
 * A series page's Next Up episode, in at most two requests. It used to ask
 * for the user's whole Next Up list (50 items, each a possible extra lookup)
 * and then, on a miss, one `getEpisodes` per season in sequence, so a fully
 * watched long-running show held its detail page for seconds on a slow
 * server (#316). Same rule as before ([NextUpSelector]): the server's Next Up
 * for this series, else the first unwatched episode, specials last.
 */
object NextEpisodeLookup {
    suspend fun find(
        client: MediaServerClient,
        seriesId: String,
    ): BaseItemDto? {
        runCatchingCancellable { client.getNextUp(limit = 1, seriesId = seriesId) }
            .getOrNull()
            ?.let { NextUpSelector.fromNextUp(it, seriesId) }
            ?.let { return it }
        val episodes = runCatchingCancellable { client.getEpisodes(seriesId) }.getOrNull() ?: return null
        val (specials, regular) = episodes.partition { it.isSpecial }
        return NextUpSelector.firstUnwatched(regular) ?: NextUpSelector.firstUnwatched(specials)
    }
}
