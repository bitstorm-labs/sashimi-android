package dev.bitstorm.sashimi.core.home

import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.server.MediaServerClient
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/**
 * Where Home's Continue Watching row comes from. The server's Continue Watching
 * plugin (bitstorm-labs/jellyfin-plugin-continue-watching) ranks it, so every
 * client shows the same order; without the plugin the row is merged here from
 * Resume and Next Up by [ContinueWatchingMerger]. Series the user removed are
 * filtered out by [hides] either way.
 *
 * Throws when no source answered at all (the plugin route and both Resume and
 * Next Up failed), so Home can say the server could not be reached instead of
 * "Start watching something" over an empty row.
 */
object ContinueWatchingSource {
    suspend fun load(
        client: MediaServerClient,
        hides: ContinueWatchingHides? = null,
    ): List<BaseItemDto> =
        // One person's row must not be held against another's hides: it drops the ones it finds stale.
        client.inThisSession {
            val row = loadUnfiltered(client, hides?.hidden(client)?.size ?: 0)
            client.checkSession()
            hides?.filter(client, row)?.take(ContinueWatchingMerger.LIMIT) ?: row
        }

    private suspend fun loadUnfiltered(
        client: MediaServerClient,
        hiddenCount: Int,
    ): List<BaseItemDto> =
        coroutineScope {
            // A 404 (no plugin) comes back as null and falls through to the
            // merge; so does any other plugin failure, since the merge still
            // gives a row, just in this client's order.
            runCatchingCancellable { client.getContinueWatching() }.getOrNull()?.let { return@coroutineScope it }

            // Each list is tolerant on its own: one failing call leaves the others.
            val resume = async { runCatchingCancellable { client.getResumeItems() } }
            val nextUp = async { runCatchingCancellable { client.getNextUp() } }
            // Optional: without it the row still loads, just ordered by Next Up alone.
            val recent = async { runCatchingCancellable { client.getRecentlyPlayedEpisodes() }.getOrDefault(emptyList()) }
            val resumeResult = resume.await()
            val nextUpResult = nextUp.await()
            // Both load-bearing lists failed: the server did not answer, which
            // is not the same as having nothing to continue.
            if (resumeResult.isFailure && nextUpResult.isFailure) {
                recent.cancel()
                throw nextUpResult.exceptionOrNull()!!
            }
            ContinueWatchingMerger.merge(
                resumeResult.getOrDefault(emptyList()),
                nextUpResult.getOrDefault(emptyList()),
                ContinueWatchingMerger.seriesLastPlayed(recent.await()),
                // Room for the hidden series, so the row still fills after filtering.
                limit = ContinueWatchingMerger.LIMIT + hiddenCount,
            )
        }
}
