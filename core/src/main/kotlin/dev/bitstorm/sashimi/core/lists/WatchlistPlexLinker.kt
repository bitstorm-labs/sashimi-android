package dev.bitstorm.sashimi.core.lists

import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** A question the app asks about the Watchlist's Plex link. Carries only what it shows. */
sealed interface LinkPrompt {
    /**
     * Requests sign-in got a Plex token: also sync the Watchlist with it? The
     * Jellyfin server keeps the token, so it's only sent after a yes.
     */
    data object Offer : LinkPrompt

    /** The Watchlist syncs with another Plex account; switch to [username]? */
    data class Replace(
        val username: String,
    ) : LinkPrompt
}

/**
 * Links the Watchlist to Plex: from the Watchlist's own Connect Plex, and,
 * after the person agrees ([LinkPrompt.Offer]), when Requests sign-in gets a
 * Plex token. The token is held in memory only while the person answers, then dropped.
 */
class WatchlistPlexLinker(
    private val service: WatchlistService,
    private val scope: CoroutineScope,
    /**
     * Whether the signed-in Jellyfin user is an administrator. Only an admin is
     * offered the link from a Requests sign-in: the Jellyfin server keeps the
     * token, and on someone else's server that's a full plex.tv sign-in handed
     * to its owner. The Watchlist's own Connect Plex is unaffected.
     */
    private val isAdmin: () -> Boolean,
) {
    private val _prompt = MutableStateFlow<LinkPrompt?>(null)
    val prompt: StateFlow<LinkPrompt?> = _prompt.asStateFlow()

    private class Notice(
        val message: String,
        val person: String,
    )

    // Room for those that wait while something is playing.
    private val said = MutableSharedFlow<Notice>(extraBufferCapacity = 16)

    /**
     * What to say on whichever page is open. While [isBusy], something is playing,
     * they wait. One meant for somebody who has since gone is dropped.
     */
    fun notices(isBusy: Flow<Boolean> = flowOf(false)): Flow<String> =
        said.transform { notice ->
            isBusy.first { !it }
            if (notice.person == service.sessionKey()) emit(notice.message)
        }

    /** Says [message] on whichever page is open: the one it is about has been left. It names what it is about. */
    fun notice(message: String) = say(message, service.sessionKey())

    private fun say(
        message: String,
        person: String,
    ) {
        said.tryEmit(Notice(message, person))
    }

    private val _changes = MutableSharedFlow<Unit>(extraBufferCapacity = 4)

    /**
     * Fires each time the Watchlist's Plex link changes (linked, switched or
     * disconnected), so the Watchlist screen and Settings re-read it.
     */
    val changes: SharedFlow<Unit> = _changes.asSharedFlow()

    @Volatile private var heldToken: String? = null

    /** The Jellyfin server and user the held token was offered for. */
    @Volatile private var heldFor: String? = null

    /** Whether the Watchlist had no Plex link when [LinkPrompt.Offer] was asked (a first link is announced). */
    @Volatile private var offeredUnlinked = false

    /** Goes up as the app signs out of Plex. */
    @Volatile internal var plexTurn = 0
        private set

    /** Held while the server is asked to link, and by [signingOut]. */
    private val linking = Mutex()

    /** Whom the last link was asked for, unless the server said that it made none. The answer may have been lost. */
    @Volatile private var mayBeLinkedFor: String? = null

    /** What was to be linked with the account's token isn't any more, and the open question goes. */
    @Synchronized
    private fun endPlexSignIn() {
        plexTurn++
        drop()
    }

    /**
     * Does [work] once a link on its way has had its answer. None begun before this is done is made any more.
     * All of it is for whoever is signed in now, whom [work] gets: a request once somebody else is ends it.
     */
    internal suspend fun <T> signingOut(work: suspend (person: String) -> T): T {
        val person = service.sessionKey()
        return service.inThisSession {
            endPlexSignIn()
            linking.withLock {
                try {
                    work(person)
                } finally {
                    endPlexSignIn()
                }
            }
        }
    }

    /** Whom [person]'s Watchlist is linked to: [known], unless something was linked, or may have been. Errors reach the caller. */
    internal suspend fun linkedAs(
        known: String?,
        person: String,
    ): String? = if (mayBeLinkedFor == person) service.view()?.plex?.username else known

    /** Links with [token], from [turn]. Null when they signed out of Plex meanwhile, which sees to a link that was made. */
    private suspend fun link(
        token: String,
        replace: Boolean,
        turn: Int,
    ): PlexLinkResult? =
        linking.withLock {
            if (turn != plexTurn) return null
            mayBeLinkedFor = service.sessionKey()
            val result =
                runCatchingCancellable { service.linkPlex(token, replace) }
                    .getOrElse { if (turn == plexTurn) throw it else return null }
            if (result is PlexLinkResult.Rejected || result is PlexLinkResult.ConflictsWith) mayBeLinkedFor = null
            result.takeIf { turn == plexTurn }
        }

    /**
     * Connect / Reconnect Plex from the Watchlist. Errors reach the caller, which shows them.
     * [turn]: [plexTurn] from before [token] was read. Null when they signed out of Plex since.
     */
    suspend fun connect(
        token: String,
        turn: Int = plexTurn,
    ): PlexLinkResult? {
        val person = service.sessionKey()
        val result = link(token, replace = false, turn) ?: return null
        if (result is PlexLinkResult.ConflictsWith) ask(token, result, person, turn)
        if (result is PlexLinkResult.Linked) _changes.tryEmit(Unit)
        return result
    }

    /** For a sign-in to Plex that takes a while: it is only for the person who started it. */
    internal suspend fun <T> inThisSession(work: suspend () -> T): T = service.inThisSession(work)

    /** Says whether the one signed in is still who it is now. */
    internal fun whileSamePerson(): () -> Boolean {
        val person = service.sessionKey()
        return { service.sessionKey() == person }
    }

    /** Disconnect Plex. Errors reach the caller, which shows them. */
    suspend fun disconnect() {
        service.unlinkPlex()
        mayBeLinkedFor = null
        _changes.tryEmit(Unit)
    }

    /**
     * [autoLink] without holding up the caller: Requests sign-in finishes (and
     * Plex's page closes) while the Watchlist link runs on its own.
     */
    fun autoLinkInBackground(token: String): Job {
        val turn = plexTurn
        return scope.launch(service.forThisSession()) { autoLink(token, turn) }
    }

    /**
     * Requests sign-in just got [token]. Asks first ([LinkPrompt.Offer]): the
     * token is a full plex.tv sign-in and the Jellyfin server would keep it, so
     * it's never handed over without a yes. Only reads the Watchlist before
     * asking; no plugin, an error, or someone who disconnected Plex
     * ([WatchlistView.plexOptedOut]) are all silent and drop the token.
     */
    internal suspend fun autoLink(
        token: String,
        turn: Int = plexTurn,
    ) {
        if (!isAdmin()) return
        val person = service.sessionKey()
        try {
            val view = service.view() ?: return
            // They disconnected Plex: only their own Connect links it again.
            if (view.plexOptedOut) return
            offer(token, person, isUnlinked = view.plex == null, turn)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Jellyfin unreachable or signed out: Requests sign-in carries on, the token is dropped.
        }
    }

    @Synchronized
    private fun offer(
        token: String,
        person: String,
        isUnlinked: Boolean,
        turn: Int,
    ) {
        if (turn != plexTurn) return
        heldToken = token
        heldFor = person
        offeredUnlinked = isUnlinked
        _prompt.value = LinkPrompt.Offer
    }

    /**
     * The answer to the open [LinkPrompt]. No: the held token is dropped. Yes to
     * [LinkPrompt.Offer] links (and may then ask [LinkPrompt.Replace]); yes to
     * Replace relinks over the other account. Returns the link, if any.
     */
    fun answer(yes: Boolean): Job? {
        val session = service.forThisSession()
        val person = service.sessionKey()
        val token = heldToken.takeIf { heldFor == person }
        val asked = _prompt.value
        val wasUnlinked = offeredUnlinked
        drop()
        if (!yes || token == null || asked == null) return null
        val replace = asked is LinkPrompt.Replace
        val turn = plexTurn
        return scope.launch(session) {
            try {
                when (val result = link(token, replace, turn)) {
                    is PlexLinkResult.Linked -> {
                        if (replace || wasUnlinked) say(LINKED_NOTICE, person)
                        // Even a quiet relink of the same account can clear "Plex stopped syncing".
                        _changes.tryEmit(Unit)
                    }
                    is PlexLinkResult.ConflictsWith -> if (!replace) ask(token, result, person, turn)
                    PlexLinkResult.Rejected, PlexLinkResult.PlexUnreachable, null -> Unit
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The Watchlist screen still offers Connect Plex.
            }
        }
    }

    /**
     * False (and the question and token dropped) when the Jellyfin session
     * changed since it was asked: another person must never be offered, or
     * linked with, someone else's Plex token.
     */
    fun promptStillValid(): Boolean {
        if (_prompt.value == null) return false
        if (heldFor == service.sessionKey()) return true
        drop()
        return false
    }

    private fun drop() {
        heldToken = null
        heldFor = null
        offeredUnlinked = false
        _prompt.value = null
    }

    @Synchronized
    private fun ask(
        token: String,
        conflict: PlexLinkResult.ConflictsWith,
        person: String,
        turn: Int,
    ) {
        if (turn != plexTurn) return
        heldToken = token
        heldFor = person
        _prompt.value = LinkPrompt.Replace(conflict.newUsername.ifBlank { conflict.username })
    }

    override fun toString(): String = "WatchlistPlexLinker(prompt=${_prompt.value})"

    companion object {
        const val LINKED_NOTICE = "Your Watchlist now syncs with Plex"
    }
}
