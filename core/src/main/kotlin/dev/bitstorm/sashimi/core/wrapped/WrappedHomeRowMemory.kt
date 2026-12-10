package dev.bitstorm.sashimi.core.wrapped

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Device-local record of which Wrapped years the user hid from Home (the Wrapped row's "Hide Wrapped"). */
interface WrappedHomeRowStore {
    fun dismissedYears(): Set<Int>

    fun dismiss(year: Int)
}

class InMemoryWrappedHomeRowStore : WrappedHomeRowStore {
    private val years = mutableSetOf<Int>()

    override fun dismissedYears(): Set<Int> = years.toSet()

    override fun dismiss(year: Int) {
        years += year
    }
}

/**
 * Home-row hiding keyed by the response's year (never the device clock, which has no part here).
 * The stored years are read once, here, so [showsHomeRow] is a pure read and safe to call during
 * composition; only [dismiss] changes [dismissedYears].
 */
class WrappedHomeRowMemory(
    private val store: WrappedHomeRowStore,
) {
    private val _dismissedYears = MutableStateFlow(store.dismissedYears())
    val dismissedYears: StateFlow<Set<Int>> = _dismissedYears.asStateFlow()

    fun showsHomeRow(w: Wrapped?): Boolean = w != null && w.showsEntry && w.year !in _dismissedYears.value

    fun dismiss(year: Int) {
        store.dismiss(year)
        _dismissedYears.update { it + year }
    }
}
