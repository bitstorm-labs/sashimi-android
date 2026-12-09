package dev.bitstorm.sashimi.core.wrapped

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Device-local record of which Wrapped years the user dismissed from the Home banner. */
interface WrappedBannerStore {
    fun dismissedYears(): Set<Int>

    fun dismiss(year: Int)
}

class InMemoryWrappedBannerStore : WrappedBannerStore {
    private val years = mutableSetOf<Int>()

    override fun dismissedYears(): Set<Int> = years.toSet()

    override fun dismiss(year: Int) {
        years += year
    }
}

/**
 * Banner dismissal keyed by the response's year (never the device clock, which has no part here).
 * The stored years are read once, here, so [showsBanner] is a pure read and safe to call during
 * composition; only [dismiss] changes [dismissedYears].
 */
class WrappedBannerMemory(
    private val store: WrappedBannerStore,
) {
    private val _dismissedYears = MutableStateFlow(store.dismissedYears())
    val dismissedYears: StateFlow<Set<Int>> = _dismissedYears.asStateFlow()

    fun showsBanner(w: Wrapped?): Boolean = w != null && w.showsEntry && w.year !in _dismissedYears.value

    fun dismiss(year: Int) {
        store.dismiss(year)
        _dismissedYears.update { it + year }
    }
}
