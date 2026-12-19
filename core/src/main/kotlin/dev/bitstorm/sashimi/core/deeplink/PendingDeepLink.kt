package dev.bitstorm.sashimi.core.deeplink

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate

/**
 * A `sashimi://` link stashed until the app is signed in (the port of the iOS
 * ContentView `pendingDeepLink`): a cold start while signed out opens it after
 * sign-in. It belongs to the account that was signed in when it arrived, or to
 * the next sign-in when none was (#318).
 */
class PendingDeepLink {
    private val _link = MutableStateFlow<String?>(null)
    val link: StateFlow<String?> = _link.asStateFlow()

    private var account: String? = null

    fun set(uri: String?) {
        _link.value = uri
    }

    /**
     * Takes the stashed link, resolvable or not. A link that resolved to
     * nothing used to stay stashed for good and could open later on another
     * account.
     */
    fun take(): DeepLinkTarget? = DeepLinkResolver.resolve(_link.getAndUpdate { null })

    fun clear() {
        _link.value = null
    }

    /**
     * The signed-in account ("server/user"), or null when signed out. Signing
     * out or switching account drops a stashed link: its item id belongs to the
     * account it arrived under. Signing in from signed-out keeps it, which is
     * the cold-start case.
     */
    fun accountChanged(now: String?) {
        val before = account
        account = now
        if (before != null && before != now) clear()
    }
}
