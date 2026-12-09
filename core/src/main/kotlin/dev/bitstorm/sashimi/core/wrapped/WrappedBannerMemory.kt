package dev.bitstorm.sashimi.core.wrapped

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Device-local record of which Wrapped years the user dismissed from the Home banner. */
interface WrappedBannerStore {
    fun isDismissed(year: Int): Boolean

    fun dismiss(year: Int)
}

class InMemoryWrappedBannerStore : WrappedBannerStore {
    private val years = mutableSetOf<Int>()

    override fun isDismissed(year: Int): Boolean = year in years

    override fun dismiss(year: Int) {
        years += year
    }
}

/**
 * Banner dismissal keyed by the response's year (never the device clock, which has no part here).
 * [dismissedYears] holds the years known so far; [showsBanner] seeds it from the store on demand.
 */
class WrappedBannerMemory(
    private val store: WrappedBannerStore,
) {
    private val _dismissedYears = MutableStateFlow<Set<Int>>(emptySet())
    val dismissedYears: StateFlow<Set<Int>> = _dismissedYears.asStateFlow()

    fun showsBanner(w: Wrapped?): Boolean {
        if (w == null || !w.showsEntry) return false
        val year = w.year
        if (year in _dismissedYears.value) return false
        if (store.isDismissed(year)) {
            _dismissedYears.update { it + year }
            return false
        }
        return true
    }

    fun dismiss(year: Int) {
        store.dismiss(year)
        _dismissedYears.update { it + year }
    }
}
