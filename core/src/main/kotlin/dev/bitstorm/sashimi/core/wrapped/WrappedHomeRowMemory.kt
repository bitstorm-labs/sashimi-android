package dev.bitstorm.sashimi.core.wrapped

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Device-local record of which Wrapped years the user hid from Home (the Wrapped row's "Hide Wrapped"),
 * per [account] (server + user): a year one person hid stays visible for another account (#318). A
 * null account (signed out) has nothing hidden and hides nothing.
 */
interface WrappedHomeRowStore {
    fun dismissedYears(account: String?): Set<Int>

    fun dismiss(
        account: String?,
        year: Int,
    )
}

class InMemoryWrappedHomeRowStore : WrappedHomeRowStore {
    private val years = mutableMapOf<String, MutableSet<Int>>()

    override fun dismissedYears(account: String?): Set<Int> = account?.let { years[it]?.toSet() }.orEmpty()

    override fun dismiss(
        account: String?,
        year: Int,
    ) {
        if (account != null) years.getOrPut(account) { mutableSetOf() } += year
    }
}

/**
 * Home-row hiding keyed by the response's year (never the device clock, which has no part here).
 * The stored years are read here, at construction and on [accountChanged], so [showsHomeRow] is a
 * pure read and safe to call during composition; only [dismiss] and [accountChanged] change
 * [dismissedYears].
 */
class WrappedHomeRowMemory(
    private val store: WrappedHomeRowStore,
    /** The signed-in server + user, or null when signed out. */
    private val account: () -> String? = { null },
) {
    private val _dismissedYears = MutableStateFlow(store.dismissedYears(account()))
    val dismissedYears: StateFlow<Set<Int>> = _dismissedYears.asStateFlow()

    fun showsHomeRow(w: Wrapped?): Boolean = w != null && w.showsEntry && w.year !in _dismissedYears.value

    fun dismiss(year: Int) {
        store.dismiss(account(), year)
        _dismissedYears.update { it + year }
    }

    /** Sign-in, sign-out and server or user switch: the new account's own hidden years. */
    fun accountChanged() {
        _dismissedYears.value = store.dismissedYears(account())
    }
}
