package dev.bitstorm.sashimi.ui.edit

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.coroutines.CoroutineContext

/**
 * [work] for [person] (`JellyfinClient.forThisSession`). When somebody else signs in, its next request ends
 * it as a cancellation does, and [onGone] says so. That isn't called when the work itself is cancelled.
 */
internal fun ViewModel.launchWhileHere(
    person: CoroutineContext,
    onGone: () -> Unit,
    work: suspend () -> Unit,
): Job =
    viewModelScope.launch(person) {
        try {
            work()
        } catch (e: CancellationException) {
            if (currentCoroutineContext().isActive) onGone()
            throw e
        }
    }
