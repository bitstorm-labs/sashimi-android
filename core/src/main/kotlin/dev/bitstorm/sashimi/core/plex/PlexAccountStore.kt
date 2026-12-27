package dev.bitstorm.sashimi.core.plex

import dev.bitstorm.sashimi.core.session.TokenStore
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

/** What plex.tv said about a token. */
enum class PlexAccountCheck {
    /** Taken, and the token and the account are saved. */
    SIGNED_IN,

    /** Refused. A new one isn't saved, and a saved one is forgotten. */
    REJECTED,

    /** No answer, or an odd one. Nothing changed. */
    UNREACHABLE,

    /** Taken, and this device couldn't save it. Nothing changed. */
    NOT_SAVED,

    /** Whoever asked no longer wanted it by the time plex.tv answered. Nothing changed. */
    CANCELLED,
}

/** A sign-in plex.tv has taken, and whose it is. Good until somebody signs out of Plex. */
class PlexGrant internal constructor(
    internal val token: String,
    val account: PlexAccount,
    /** How many times this device had signed out by then: see [PlexAccountStore.isCurrent]. */
    internal val signOuts: Int,
)

/**
 * The one Plex account on this device: its token, which every server's own token comes from,
 * and whose it is. Both live in the app's encrypted [TokenStore].
 *
 * A store that can't be read just then (a keystore that isn't ready) is not "signed out": then
 * nothing is deleted, and the next read may work.
 *
 * Nothing is read before somebody asks, and then on [io]: opening the store takes a while.
 */
class PlexAccountStore(
    private val tokens: TokenStore,
    private val io: CoroutineContext = EmptyCoroutineContext,
    private val plexTv: (accountToken: String) -> PlexTvClient,
) {
    private val _account = MutableStateFlow<PlexAccount?>(null)

    /** Goes up with each [signOut], so that nothing begun before it is saved after it. */
    private var signOuts = 0

    /** Who is signed in; null for nobody, and until [saved] has read the store. */
    val account: StateFlow<PlexAccount?> = _account.asStateFlow()

    /** The sign-in there is, once read into [account] too. */
    suspend fun saved(): PlexGrant? = withContext(io) { read() }

    /** The account's token, while there is an account to go with it. Never logged. */
    suspend fun token(): String? = saved()?.token

    /**
     * Whether the person of [accountUuid] has a Plex Pass. Only their own counts: with somebody else signed in to
     * Plex here it isn't known, and plex.tv isn't asked. Throws a [PlexError] when there is nobody to ask for, or no answer.
     */
    suspend fun plexPass(accountUuid: String): PlexPass {
        val grant = saved() ?: throw PlexError.NotSignedIn
        if (grant.account.uuid != accountUuid) return PlexPass.UNKNOWN
        return try {
            plexTv(grant.token).plexPass()
        } catch (_: PlexError.Unauthorized) {
            throw PlexError.NotSignedIn
        }
    }

    /** Whether nobody is signed in for certain. False when the store can't say. */
    suspend fun isSignedOut(): Boolean = withContext(io) { tokens.getAll(KEYS)?.isEmpty() == true }

    /**
     * Asks plex.tv whose [token] is and keeps both, in place of the account there was. That one
     * stays unless plex.tv takes the new one and [isWanted] still holds by then.
     */
    suspend fun adopt(
        token: String,
        isWanted: () -> Boolean = { true },
    ): PlexAccountCheck {
        val grant =
            try {
                ask(token)
            } catch (_: PlexError.Unauthorized) {
                return PlexAccountCheck.REJECTED
            } catch (_: PlexError) {
                return PlexAccountCheck.UNREACHABLE
            }
        return keep(grant, isWanted)
    }

    /** Asks plex.tv whose [token] is, and keeps nothing. */
    @Throws(PlexError::class)
    suspend fun ask(token: String): PlexGrant {
        if (token.isEmpty()) throw PlexError.Unauthorized
        val before = signOutsSoFar()
        return PlexGrant(token, plexTv(token).user(), before)
    }

    @Synchronized
    private fun signOutsSoFar() = signOuts

    /** Makes [grant] the account of the app, unless somebody has signed out since or [isWanted] no longer holds. */
    suspend fun keep(
        grant: PlexGrant,
        isWanted: () -> Boolean = { true },
    ): PlexAccountCheck = withContext(io) { saveIf(grant) { isWanted() } }

    /** Looking and saving are one step: a sign-out in between would be undone. */
    @Synchronized
    private fun saveIf(
        grant: PlexGrant,
        isWanted: () -> Boolean,
    ): PlexAccountCheck =
        when {
            grant.signOuts != signOuts || !isWanted() -> PlexAccountCheck.CANCELLED
            save(grant.token, grant.account) -> PlexAccountCheck.SIGNED_IN
            else -> PlexAccountCheck.NOT_SAVED
        }

    /** Whether [grant] is still whom the app is signed in to Plex as. Never waits, for right before something is saved for it. */
    @Synchronized
    fun isCurrent(grant: PlexGrant): Boolean = grant.signOuts == signOuts && _account.value?.uuid == grant.account.uuid

    /** Asks plex.tv whether the saved token still works. */
    suspend fun revalidate(): PlexAccountCheck {
        val token = token() ?: return if (isSignedOut()) PlexAccountCheck.REJECTED else PlexAccountCheck.UNREACHABLE
        return try {
            val grant = ask(token)
            // Signed out, or somebody else in, while plex.tv answered: that stands.
            val check = withContext(io) { saveIf(grant) { read()?.token == token } }
            // One that couldn't be written again is still there from before.
            if (check == PlexAccountCheck.NOT_SAVED) PlexAccountCheck.SIGNED_IN else check
        } catch (_: PlexError.Unauthorized) {
            forget(token)
            PlexAccountCheck.REJECTED
        } catch (_: PlexError) {
            PlexAccountCheck.UNREACHABLE
        }
    }

    /** The servers the account reaches. When plex.tv refuses the account, it is signed out here and the error goes on. */
    suspend fun servers(): List<PlexServerChoice> = servers(saved() ?: throw PlexError.NotSignedIn)

    /** The servers [grant] reaches, whether or not it is the app's. */
    suspend fun servers(grant: PlexGrant): List<PlexServerChoice> {
        try {
            return plexTv(grant.token).servers()
        } catch (e: PlexError.Unauthorized) {
            forget(grant.token)
            throw e
        }
    }

    /** Forgets the account on this device. Saved Plex servers keep their own tokens. False when the store refused. */
    @Synchronized
    fun signOut(): Boolean {
        if (!clear()) return false
        signOuts++
        return true
    }

    @Synchronized
    private fun clear(): Boolean {
        if (!tokens.deleteAll(KEYS)) return false
        _account.value = null
        return true
    }

    /** Somebody may have signed in again while plex.tv refused the old token. */
    private suspend fun forget(refused: String) = withContext(io) { clearIf(refused) }

    @Synchronized
    private fun clearIf(token: String) {
        if (read()?.token == token) clear()
    }

    @Synchronized
    private fun read(): PlexGrant? {
        val values = tokens.getAll(KEYS) ?: return null
        val account =
            values[ACCOUNT]?.let { runCatchingCancellable { Json.decodeFromString<PlexAccount>(it) }.getOrNull() }
        val token = values[TOKEN]
        if (account == null || token.isNullOrEmpty()) {
            // Half a sign-in is none: "Signed in as" must agree with whether there is a token.
            if (values.isNotEmpty()) tokens.deleteAll(KEYS)
            _account.value = null
            return null
        }
        _account.value = account
        return PlexGrant(token, account, signOuts)
    }

    @Synchronized
    private fun save(
        token: String,
        account: PlexAccount,
    ): Boolean {
        if (!tokens.saveAll(mapOf(TOKEN to token, ACCOUNT to Json.encodeToString(account)))) return false
        _account.value = account
        return true
    }

    companion object {
        const val TOKEN = "plex.accountToken"
        const val ACCOUNT = "plex.account"
        private val KEYS = setOf(TOKEN, ACCOUNT)
    }
}
