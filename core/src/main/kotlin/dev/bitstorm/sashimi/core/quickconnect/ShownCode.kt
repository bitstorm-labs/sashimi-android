package dev.bitstorm.sashimi.core.quickconnect

/** The last Quick Connect code this app asked for, and how long its page has been open. In memory only. */
class ShownCode(
    private val nowMillis: () -> Long,
) {
    private var serverUrl: String? = null
    private var shownMillis = 0L
    private var shownSince: Long? = null
    private var hasExpired = false

    fun onIssued(serverUrl: String) {
        clear()
        this.serverUrl = serverUrl
    }

    /**
     * Whether the code's page is open. Only that time counts, but all of it: a code is
     * often approved in a browser on the same phone, with this app in the background.
     */
    fun onShown(isShown: Boolean) {
        shownMillis = shownFor()
        shownSince = if (isShown && serverUrl != null) nowMillis() else null
    }

    fun onExpired() {
        hasExpired = true
    }

    /** Approved, or no longer of interest: somebody has signed in. */
    fun clear() {
        serverUrl = null
        shownMillis = 0
        shownSince = null
        hasExpired = false
    }

    /** There for long enough to be approved, and it wasn't. */
    fun wasPassedOver(serverUrl: String): Boolean = this.serverUrl == serverUrl && (hasExpired || shownFor() >= LONG_ENOUGH_MS)

    private fun shownFor(): Long = shownMillis + (shownSince?.let { nowMillis() - it } ?: 0)

    private companion object {
        const val LONG_ENOUGH_MS = 30_000L
    }
}
