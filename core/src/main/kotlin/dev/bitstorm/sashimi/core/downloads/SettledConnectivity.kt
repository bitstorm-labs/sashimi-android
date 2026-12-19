package dev.bitstorm.sashimi.core.downloads

import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * [NetworkMonitor.isOnline] once it has held for [settleMs]. For UI that
 * swaps whole screens on connectivity: Home replaced its online screen with
 * the offline one on every flip, so a flapping connection rebuilt both and
 * lost the scroll position each time (#316). A real change still lands, a
 * couple of seconds late.
 */
@OptIn(FlowPreview::class)
fun Flow<Boolean>.settled(settleMs: Long = SETTLE_MS): Flow<Boolean> = debounce(settleMs).distinctUntilChanged()

const val SETTLE_MS = 2_500L
