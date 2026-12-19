package dev.bitstorm.sashimi.core.session

import java.security.InvalidKeyException
import java.security.UnrecoverableKeyException
import javax.crypto.AEADBadTagException
import javax.crypto.BadPaddingException

/**
 * Opens the encrypted token store, and decides what a failure to open means.
 *
 * Only a store that can never be read again is reset: the keyset no longer
 * decrypts with the hardware key (a restored backup or device transfer brings
 * the keyset without the key; some OEMs invalidate the key when the screen
 * lock changes) or the keyset itself is corrupt. Nothing in it is recoverable,
 * and without a reset the person could never sign in again.
 *
 * Anything else (the keystore not ready yet, busy, an I/O error) is treated as
 * temporary: the file is left alone and this access sees no store. Two limits
 * keep that from going wrong:
 *  - After a failure, accesses within [backoffMillis] get null without touching
 *    the keystore, so request paths (some on the main thread) don't queue up
 *    behind repeated keystore opens.
 *  - [maxSameFailures] failed opens in a row with the same exception class
 *    count as permanent, and the store is reset: an unknown permanent failure
 *    would otherwise leave sign-in impossible until Clear data.
 */
internal class TokenStoreOpener<T : Any>(
    private val open: () -> T,
    private val reset: () -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
    private val backoffMillis: Long = BACKOFF_MILLIS,
    private val maxSameFailures: Int = MAX_SAME_FAILURES,
) {
    @Volatile
    private var opened: T? = null

    private var failedAt: Long? = null
    private var failureClass: Class<*>? = null
    private var sameFailures = 0

    @Synchronized
    fun get(): T? {
        opened?.let { return it }
        failedAt?.let { if (clock() - it < backoffMillis) return null }
        val error =
            try {
                return open().also { succeeded(it) }
            } catch (e: Throwable) {
                e
            }
        sameFailures = if (error.javaClass == failureClass) sameFailures + 1 else 1
        failureClass = error.javaClass
        if (!isUnrecoverable(error) && sameFailures < maxSameFailures) {
            failedAt = clock()
            return null
        }
        reset()
        return try {
            open().also { succeeded(it) }
        } catch (_: Throwable) {
            failedAt = clock()
            null
        }
    }

    private fun succeeded(store: T) {
        opened = store
        failedAt = null
        failureClass = null
        sameFailures = 0
    }

    companion object {
        const val BACKOFF_MILLIS = 5_000L
        const val MAX_SAME_FAILURES = 3

        /** Whether [error] means the stored keyset can never be decrypted again. */
        fun isUnrecoverable(error: Throwable): Boolean =
            generateSequence(error) { it.cause.takeIf { cause -> cause !== it } }.take(10).any { e ->
                e is AEADBadTagException ||
                    e is BadPaddingException ||
                    e is UnrecoverableKeyException ||
                    // Includes KeyPermanentlyInvalidatedException.
                    e is InvalidKeyException ||
                    // Tink's shaded protobuf: the keyset bytes are corrupt.
                    e.javaClass.simpleName == "InvalidProtocolBufferException" ||
                    // Tink: "the master key ... exists but is unusable".
                    e.message?.contains("unusable", ignoreCase = true) == true
            }
    }
}
