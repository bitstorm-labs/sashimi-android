package dev.bitstorm.sashimi.core.network

import okhttp3.Call
import okhttp3.Connection
import okhttp3.EventListener
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.SocketTimeoutException
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * Marks playback, downloads and background work, where a read keeps trying a server that can't
 * be reached. Without it somebody is looking at a page that waits, and [JellyfinClient] gives
 * up sooner. Launch in a scope that has it, or run with it as the context.
 */
object KeepsTrying : AbstractCoroutineContextElement(Key) {
    private object Key : CoroutineContext.Key<KeepsTrying>

    fun isIn(context: CoroutineContext): Boolean = context[Key] != null
}

/** Whether one request got a connection to the server at all, and a new one: tagged onto it, and noted by [Listener]. */
class ConnectAttempt {
    @Volatile var hasConnected = false
        private set

    @Volatile private var askedForNew = false

    /** It went out on a connection from before, which says nothing about whether the server is still there. */
    val usedOldConnection get() = hasConnected && !askedForNew

    internal object Listener : EventListener() {
        /** Also when the connection there was turned out to be dead, and a new one is needed. */
        override fun connectStart(
            call: Call,
            inetSocketAddress: InetSocketAddress,
            proxy: Proxy,
        ) {
            call.request().tag(ConnectAttempt::class.java)?.askedForNew = true
            note(call, hasConnected = false)
        }

        override fun connectionAcquired(
            call: Call,
            connection: Connection,
        ) = note(call, hasConnected = true)

        private fun note(
            call: Call,
            hasConnected: Boolean,
        ) {
            call.request().tag(ConnectAttempt::class.java)?.hasConnected = hasConnected
        }
    }
}

/**
 * Whether some address of the server never answered. Of a name with several, the first
 * failure is what is thrown, and it carries the others. Coroutines can wrap it once more.
 */
internal fun Throwable.ranOutOfTime(): Boolean =
    generateSequence(this) { it.cause }.any { it is SocketTimeoutException || it.suppressed.any { other -> other.ranOutOfTime() } }
