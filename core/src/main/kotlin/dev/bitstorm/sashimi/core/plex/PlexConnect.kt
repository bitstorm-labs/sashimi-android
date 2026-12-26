package dev.bitstorm.sashimi.core.plex

import dev.bitstorm.sashimi.core.network.Credential
import dev.bitstorm.sashimi.core.seerr.PlexPin
import dev.bitstorm.sashimi.core.seerr.PlexPinSignIn
import dev.bitstorm.sashimi.core.server.ServerKind
import dev.bitstorm.sashimi.core.session.PlexSignIn
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.core.session.SessionError
import dev.bitstorm.sashimi.core.session.SessionManager
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** One server in the list to pick from. */
data class PlexServerOffer(
    val id: String,
    val name: String,
    val isOwned: Boolean,
    val sharedBy: String?,
    val isOnline: Boolean,
    /** Saved already, and signed in: there is nothing to pick. */
    val isAdded: Boolean,
)

/** Why it can't go on. */
sealed interface PlexConnectProblem {
    data object CouldNotStart : PlexConnectProblem

    data object CodeExpired : PlexConnectProblem

    data object Rejected : PlexConnectProblem

    /** plex.tv doesn't answer, or not with anything of use. */
    data object PlexUnreachable : PlexConnectProblem

    /** This device couldn't save the sign-in. */
    data object NotSaved : PlexConnectProblem

    data class NoServers(
        val accountName: String,
    ) : PlexConnectProblem

    /** None of the picked ones answers. [name] when it was one. */
    data class ServersUnreachable(
        val name: String?,
    ) : PlexConnectProblem

    /** Somebody else signed in to Plex in the app since the list came: it is [accountName]'s now. */
    data class AccountChanged(
        val accountName: String,
    ) : PlexConnectProblem

    /** Nobody is signed in to Plex any more. */
    data object SignedOut : PlexConnectProblem

    /** [name] turned down a sign-in fresh from Plex. */
    data class Refused(
        val name: String,
    ) : PlexConnectProblem
}

sealed interface PlexConnectState {
    data object Idle : PlexConnectState

    /** [pin] is null until plex.tv has given one. */
    data class SigningIn(
        val pin: PlexPin?,
        /** Whoever Plex's page knows already is not who is wanted. */
        val isForAnother: Boolean = false,
    ) : PlexConnectState

    data object LoadingServers : PlexConnectState

    data class Choosing(
        val accountName: String,
        val servers: List<PlexServerOffer>,
        val ticked: Set<String>,
        val isAdding: Boolean = false,
        val problem: PlexConnectProblem? = null,
        /** Nobody is signed in to a server: one that is added already is opened by picking it. */
        val opensAdded: Boolean = false,
    ) : PlexConnectState

    /**
     * Signing in again to [server], and somebody else signed in. Never mixed up: one person's sign-in
     * doesn't go into another's entry.
     */
    data class OtherAccount(
        val accountName: String,
        val server: ServerConfig,
        /** Whether this account reaches it too, and it can be added for them beside the other. */
        val canAdd: Boolean,
        val isAdding: Boolean = false,
        val problem: PlexConnectProblem? = null,
    ) : PlexConnectState

    data class Failed(
        val problem: PlexConnectProblem,
    ) : PlexConnectState

    /** Closed by the person, before anything was saved. */
    data object Cancelled : PlexConnectState

    /** Added and active, or there is nothing left to do here: see [SessionManager.unsharedServer]. */
    data object Done : PlexConnectState
}

/**
 * Signing in with Plex and picking servers, or signing in again to [target]. Somebody signed in
 * with Plex already goes straight to the list. Nothing is saved before Plex has said yes, and
 * closing it halfway leaves everything as it was.
 *
 * For the main thread.
 */
class PlexConnect(
    private val accounts: PlexAccountStore,
    private val signIn: PlexPinSignIn,
    private val session: SessionManager,
    private val picker: (machineIdentifier: String) -> PlexConnectionPicker,
    private val scope: CoroutineScope,
    /** For Plex's web page. A television shows a short code instead. */
    private val strongPin: Boolean,
    private val target: ServerConfig? = null,
    /** How long an answer may take once Plex's page is closed: the last look can be on its way. */
    private val pageClosedMillis: Long = 4_000,
) {
    private val _state = MutableStateFlow<PlexConnectState>(PlexConnectState.Idle)
    val state: StateFlow<PlexConnectState> = _state.asStateFlow()

    private var work: Job? = null
    private var closing: Job? = null

    /** What Plex gave for a sign-in while plex.tv couldn't yet say whose it is. Never logged. */
    private var granted: String? = null

    /** Whose [choices] these are: they come with that account's tokens. Not the app's account before it is kept. */
    private var listedFor: PlexGrant? = null
    private var choices = emptyList<PlexServerChoice>()

    /** What comes of anything before counts for nothing. */
    private fun run(block: suspend () -> Unit) {
        work?.cancel()
        closing?.cancel()
        work = scope.launch { block() }
    }

    /**
     * [resume] is a PIN from before Android closed the app behind Plex's page: it may have been used by now.
     * [resumesForAnother]: what [PlexConnectState.SigningIn.isForAnother] was.
     */
    fun start(
        resume: PlexPin? = null,
        resumesForAnother: Boolean = false,
    ) {
        if (_state.value != PlexConnectState.Idle) return
        if (target != null && session.takeRefusedAtOnce(target.id)) return fail(PlexConnectProblem.Refused(target.name))
        run {
            val token = granted
            val saved = accounts.saved()
            when {
                token != null -> adopt(token)
                resume != null -> resumePin(resume, resumesForAnother)
                // Whoever is signed in is not who the entry is for: only a new sign-in helps.
                target != null && saved != null && saved.account.uuid != target.userId -> askPlex(isForAnother = true)
                saved != null -> loadServers(saved)
                else -> askPlex()
            }
        }
    }

    /** After a failure. A sign-in that went through isn't asked for again. */
    fun tryAgain() {
        _state.value = PlexConnectState.Idle
        start()
    }

    /** Android cuts off what an app asks behind another one: a failure from then is no answer. */
    fun appReturned() {
        if (_state.value == PlexConnectState.Failed(PlexConnectProblem.PlexUnreachable)) tryAgain()
    }

    /** Signs in with Plex anew, whoever is signed in. They stay that until somebody else is. */
    fun useAnotherAccount() = run { askPlex(isForAnother = true) }

    fun cancel() {
        work?.cancel()
        closing?.cancel()
        granted = null
        _state.value = PlexConnectState.Cancelled
    }

    /** Plex's page was closed. Whoever finished there is signed in within moments; anybody else changed their mind. */
    fun pageClosed() {
        if (_state.value !is PlexConnectState.SigningIn) return
        closing?.cancel()
        closing =
            scope.launch {
                delay(pageClosedMillis)
                if (_state.value is PlexConnectState.SigningIn) cancel()
            }
    }

    fun toggle(id: String) {
        val now = _state.value as? PlexConnectState.Choosing ?: return
        val offer = now.servers.firstOrNull { it.id == id }
        if (now.isAdding || offer == null) return
        if (offer.isAdded) {
            if (now.opensAdded) open(id)
            return
        }
        _state.value = now.copy(ticked = if (id in now.ticked) now.ticked - id else now.ticked + id, problem = null)
    }

    private fun open(id: String) {
        val saved = listedFor?.let { saved(id, it.account) } ?: return
        session.switchServer(saved.id)
        if (session.isAuthenticated.value) _state.value = PlexConnectState.Done
    }

    private suspend fun askPlex(isForAnother: Boolean = false) {
        granted = null
        listedFor = null
        _state.value = PlexConnectState.SigningIn(null, isForAnother)
        val pin = runCatchingCancellable { signIn.begin(strongPin) }.getOrElse { return fail(PlexConnectProblem.CouldNotStart) }
        val token = awaitPin(pin, isForAnother) ?: return fail(PlexConnectProblem.CodeExpired)
        adopt(token)
    }

    /** A code that ran out while the app was closed is no news to anybody: they get a new one. */
    private suspend fun resumePin(
        pin: PlexPin,
        isForAnother: Boolean,
    ) {
        val token = awaitPin(pin, isForAnother) ?: return askPlex(isForAnother)
        adopt(token)
    }

    private suspend fun awaitPin(
        pin: PlexPin,
        isForAnother: Boolean,
    ): String? {
        _state.value = PlexConnectState.SigningIn(pin, isForAnother)
        return signIn.awaitToken(pin) { true }.also { closing?.cancel() }
    }

    /** Signing in again to [target], somebody else doesn't become the app's account before they say so. */
    private suspend fun adopt(token: String) {
        _state.value = PlexConnectState.LoadingServers
        granted = token
        val grant =
            try {
                accounts.ask(token)
            } catch (_: PlexError.Unauthorized) {
                granted = null
                return fail(PlexConnectProblem.Rejected)
            } catch (_: PlexError) {
                return fail(PlexConnectProblem.PlexUnreachable)
            }
        granted = null
        val isWanted = target == null || target.userId == grant.account.uuid
        if (isWanted) accounts.keep(grant).problem?.let { return fail(it) }
        loadServers(grant)
    }

    /** [says]: why the list is a new one. */
    private suspend fun loadServers(
        grant: PlexGrant,
        says: PlexConnectProblem? = null,
    ) {
        _state.value = PlexConnectState.LoadingServers
        choices =
            try {
                accounts.servers(grant)
            } catch (_: PlexError.Unauthorized) {
                // Ended on plex.tv since: asking again is all there is to do.
                return askPlex()
            } catch (_: PlexError) {
                // Not kept yet, so it has to be remembered here.
                if (accounts.saved()?.token != grant.token) granted = grant.token
                return fail(PlexConnectProblem.PlexUnreachable)
            }
        listedFor = grant
        if (target != null) signInAgain(target, grant) else offer(grant.account, says)
    }

    /**
     * Whether the app is still signed in to Plex as whom the list is for. If not, that is said and nothing
     * is added: the list has one person's tokens, and would put them into somebody else's entry.
     */
    private suspend fun isStillFor(grant: PlexGrant): Boolean {
        val now = accounts.saved()
        when {
            now == null -> fail(PlexConnectProblem.SignedOut)
            now.account.uuid != grant.account.uuid -> loadServers(now, PlexConnectProblem.AccountChanged(now.account.username))
            else -> return true
        }
        return false
    }

    private fun offer(
        account: PlexAccount,
        says: PlexConnectProblem?,
    ) {
        if (choices.isEmpty()) return fail(PlexConnectProblem.NoServers(account.username))
        val offers =
            choices.map { choice ->
                PlexServerOffer(
                    id = choice.id,
                    name = choice.name.ifBlank { "Plex" },
                    isOwned = choice.isOwned,
                    sharedBy = choice.sourceTitle,
                    isOnline = choice.isOnline,
                    isAdded = saved(choice.id, account)?.let { session.credentialFor(it.id) } != null,
                )
            }
        // An own server that is off is still theirs to have; somebody else's can wait.
        val ticked = offers.filter { !it.isAdded && (it.isOwned || it.isOnline) }.map { it.id }.toSet()
        _state.value =
            PlexConnectState.Choosing(account.username, offers, ticked, problem = says, opensAdded = !session.isAuthenticated.value)
    }

    private fun saved(
        machineIdentifier: String,
        account: PlexAccount,
    ) = session.servers.value.firstOrNull {
        it.kind == ServerKind.PLEX && it.plex?.machineIdentifier == machineIdentifier && it.userId == account.uuid
    }

    /** Adds what is ticked, and switches to the first. Those that don't answer are left out, unless none does. */
    fun add() {
        val now = _state.value as? PlexConnectState.Choosing ?: return
        val grant = listedFor ?: return
        val picked = choices.filter { it.id in now.ticked }
        if (now.isAdding || picked.isEmpty()) return
        _state.value = now.copy(isAdding = true, problem = null)
        run {
            if (isStillFor(grant)) save(picked, grant, isKept = true) { now.copy(isAdding = false, problem = it) }
        }
    }

    private suspend fun save(
        picked: List<PlexServerChoice>,
        grant: PlexGrant,
        /** Whether [grant] is the app's account already. Otherwise it becomes that here. */
        isKept: Boolean,
        /** Back to the question, saying why. */
        otherwise: (PlexConnectProblem) -> PlexConnectState,
    ) {
        val reached =
            coroutineScope {
                picked.map { choice -> async { picker(choice.id).pick(choice.connections)?.let { choice to it.uri } } }.awaitAll()
            }.filterNotNull()
        if (reached.isEmpty()) {
            _state.value = otherwise(PlexConnectProblem.ServersUnreachable(picked.singleOrNull()?.name))
            return
        }
        // They may have signed out, or somebody else in, while the servers were tried.
        if (isKept && !isStillFor(grant)) return
        val problem = if (isKept) null else accounts.keep(grant).problem
        if (problem != null) {
            _state.value = if (problem == PlexConnectProblem.NotSaved) otherwise(problem) else PlexConnectState.Failed(problem)
            return
        }
        try {
            val entries = reached.map { (choice, uri) -> entry(choice, uri, grant.account) }
            // Asked once more as they are saved: signing out can come right before.
            if (!session.addPlexServers(entries) { accounts.isCurrent(grant) }) {
                isStillFor(grant)
                return
            }
        } catch (_: SessionError.CredentialStorageFailed) {
            _state.value = otherwise(PlexConnectProblem.NotSaved)
            return
        } catch (_: SessionError.DuplicateServer) {
            // In use already.
        }
        session.reportPlexLeftOut((picked - reached.map { it.first }.toSet()).map { it.name.ifBlank { "Plex" } })
        _state.value = PlexConnectState.Done
    }

    private fun entry(
        choice: PlexServerChoice,
        uri: String,
        account: PlexAccount,
    ) = PlexSignIn(
        name = choice.name.ifBlank { "Plex" },
        url = uri,
        username = account.username,
        accountId = account.uuid,
        info = choice.info(uri),
        credential = Credential(choice.accessToken, signIn.clientIdentifier),
    )

    private suspend fun signInAgain(
        server: ServerConfig,
        grant: PlexGrant,
    ) {
        val account = grant.account
        val choice = choices.firstOrNull { it.id == server.plex?.machineIdentifier }
        if (account.uuid != server.userId) {
            val canAdd = choice != null && saved(choice.id, account) == null
            _state.value = PlexConnectState.OtherAccount(account.username, server, canAdd)
            return
        }
        if (choice == null) {
            session.reportUnshared(server, asksAgain = true)
            _state.value = PlexConnectState.Done
            return
        }
        // Also when it doesn't answer now: the sign-in is good, and the app says what else is wrong.
        val uri = picker(choice.id).pick(choice.connections)?.uri ?: server.url
        try {
            val isAdded = session.addPlexServers(listOf(entry(choice, uri, account))) { accounts.isCurrent(grant) }
            if (isAdded) {
                _state.value = PlexConnectState.Done
            } else {
                // Signed out meanwhile, or somebody else in.
                if (accounts.saved() == null) fail(PlexConnectProblem.SignedOut) else askPlex(isForAnother = true)
            }
        } catch (_: SessionError.CredentialStorageFailed) {
            fail(PlexConnectProblem.NotSaved)
        } catch (_: SessionError.DuplicateServer) {
            _state.value = PlexConnectState.Done
        }
    }

    /** What to say when a sign-in wasn't kept. */
    private val PlexAccountCheck.problem: PlexConnectProblem?
        get() =
            when (this) {
                PlexAccountCheck.SIGNED_IN -> null
                PlexAccountCheck.CANCELLED -> PlexConnectProblem.SignedOut
                else -> PlexConnectProblem.NotSaved
            }

    /** The answer to [PlexConnectState.OtherAccount]: this account's own entry, beside the other's. */
    fun addForOtherAccount() {
        val now = _state.value as? PlexConnectState.OtherAccount ?: return
        val grant = listedFor ?: return
        val choice = choices.firstOrNull { it.id == now.server.plex?.machineIdentifier } ?: return
        if (now.isAdding || !now.canAdd) return
        _state.value = now.copy(isAdding = true, problem = null)
        run { save(listOf(choice), grant, isKept = false) { now.copy(isAdding = false, problem = it) } }
    }

    private fun fail(problem: PlexConnectProblem) {
        _state.value = PlexConnectState.Failed(problem)
    }
}
