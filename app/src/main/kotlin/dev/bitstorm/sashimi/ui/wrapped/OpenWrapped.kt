package dev.bitstorm.sashimi.ui.wrapped

import dev.bitstorm.sashimi.core.wrapped.WrappedService
import dev.bitstorm.sashimi.ui.nav.WrappedRoute
import kotlinx.coroutines.CancellationException

/**
 * Where [year]'s card on Home leads. A year other than the [current] one is fetched before it
 * opens, so a failure stays on Home. Null then, and when somebody else has signed in meanwhile.
 */
internal suspend fun WrappedService.routeTo(
    year: Int,
    current: Int?,
    onFailure: () -> Unit,
): WrappedRoute? {
    if (year == current) return WrappedRoute()
    return try {
        loadYear(year)?.let { WrappedRoute(year) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        onFailure()
        null
    }
}
