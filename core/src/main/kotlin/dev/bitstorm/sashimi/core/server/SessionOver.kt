package dev.bitstorm.sashimi.core.server

import kotlinx.coroutines.CancellationException

/** Nobody is left to tell, so it stops the work as a cancellation does. */
internal class SessionOver : CancellationException("Somebody else has signed in")
