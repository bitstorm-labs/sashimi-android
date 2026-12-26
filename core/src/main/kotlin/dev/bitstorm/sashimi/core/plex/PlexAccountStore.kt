package dev.bitstorm.sashimi.core.plex

import dev.bitstorm.sashimi.core.session.TokenStore
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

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

/**
 * The one Plex account on this device: its token, which every server's own token comes from,
 * and whose it is. Both live in the app's encrypted [TokenStore].
 *
 * A store that can't be read just then (a keystore that isn't ready) is not "signed out": then
 * nothing is deleted, and the next read may work.
 */
class PlexAccountStore(
    private val tokens: TokenStore,
    private val plexTv: (accountToken: String) -> PlexTvClient,
) {
    private val _account = MutableStateFlow<PlexAccount?>(null)

    /** Who is signed in; null for nobody, and until the store can be read. */
    val account: StateFlow<PlexAccount?> = _account.asStateFlow()

    init {
        saved()
    }

    /** The account's token, while there is an account to go with it. Never logged. */
    fun token(): String? = saved()?.second

    /** Whether nobody is signed in for certain. False when the store can't say. */
    val isSignedOut: Boolean get() = tokens.getAll(KEYS)?.isEmpty() == true

    /**
     * Asks plex.tv whose [token] is and keeps both, in place of the account there was. That one
     * stays unless plex.tv takes the new one and [isWanted] still holds by then.
     */
    suspend fun adopt(
        token: String,
        isWanted: () -> Boolean = { true },
    ): PlexAccountCheck {
        if (token.isEmpty()) return PlexAccountCheck.REJECTED
        val account =
            try {
                plexTv(token).user()
            } catch (_: PlexError.Unauthorized) {
                return PlexAccountCheck.REJECTED
            } catch (_: PlexError) {
                return PlexAccountCheck.UNREACHABLE
            }
        return when {
            !isWanted() -> PlexAccountCheck.CANCELLED
            save(token, account) -> PlexAccountCheck.SIGNED_IN
            else -> PlexAccountCheck.NOT_SAVED
        }
    }

    /** Asks plex.tv whether the saved token still works. */
    suspend fun revalidate(): PlexAccountCheck {
        val token = token() ?: return if (isSignedOut) PlexAccountCheck.REJECTED else PlexAccountCheck.UNREACHABLE
        return try {
            val account = plexTv(token).user()
            // Signed out while plex.tv answered: that stands.
            if (token() != token) return PlexAccountCheck.CANCELLED
            save(token, account)
            PlexAccountCheck.SIGNED_IN
        } catch (_: PlexError.Unauthorized) {
            forget(token)
            PlexAccountCheck.REJECTED
        } catch (_: PlexError) {
            PlexAccountCheck.UNREACHABLE
        }
    }

    /** The servers the account reaches. When plex.tv refuses the account, it is signed out here and the error goes on. */
    suspend fun servers(): List<PlexServerChoice> {
        val token = token() ?: throw PlexError.NotSignedIn
        try {
            return plexTv(token).servers()
        } catch (e: PlexError.Unauthorized) {
            forget(token)
            throw e
        }
    }

    /** Forgets the account on this device. Saved Plex servers keep their own tokens. False when the store refused. */
    fun signOut(): Boolean {
        if (!tokens.deleteAll(KEYS)) return false
        _account.value = null
        return true
    }

    /** Somebody may have signed in again while plex.tv refused the old token. */
    private fun forget(refused: String) {
        if (token() == refused) signOut()
    }

    private fun saved(): Pair<PlexAccount, String>? {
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
        return account to token
    }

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
