package dev.bitstorm.sashimi.core.session

import java.security.InvalidKeyException
import java.security.UnrecoverableKeyException
import javax.crypto.AEADBadTagException
import javax.crypto.BadPaddingException

/**
 * What failed to open the token store on earlier launches: plain storage, so
 * it survives the store itself being unreadable. [launches] counts separate
 * launches that failed with [failureClass].
 */
interface TokenStoreFailureLedger {
    fun read(): Pair<String, Int>?

    fun write(
        failureClass: String,
        launches: Int,
    )

    fun clear()
}

/**
 * Opens the encrypted token store, and decides what a failure to open means.
 * One instance per process, so one instance is one launch.
 *
 * Reset at once only when the store can never be read again: the keyset no
 * longer decrypts with the hardware key (a restored backup or device transfer
 * brings the keyset without the key; some OEMs invalidate the key when the
 * screen lock changes) or the keyset itself is corrupt. Nothing in it is
 * recoverable, and without a reset the person could never sign in again.
 *
 * Anything else is treated as temporary and the file is left alone; this
 * access sees no store. Then:
 *  - While the user is locked (after a reboot, before the first unlock) the
 *    keystore can't work at all: nothing is counted.
 *  - Within a launch, accesses within [backoffMillis] of a failure get null
 *    without asking the keystore again, so request paths don't queue behind
 *    repeated keystore opens. Repeats within one launch never reset anything.
 *  - Across launches, the same unknown failure class on [maxLaunches]
 *    different launches with the user unlocked counts as permanent and the
 *    store is reset, so an unknown permanent failure can't block sign-in until
 *    Clear data. A daemon restart or a busy keystore clears by the next launch.
 *  - Any successful open clears the count.
 */
internal class TokenStoreOpener<T : Any>(
    private val open: () -> T,
    private val reset: () -> Unit,
    private val ledger: TokenStoreFailureLedger,
    private val isUserUnlocked: () -> Boolean,
    private val clock: () -> Long = System::currentTimeMillis,
    private val backoffMillis: Long = BACKOFF_MILLIS,
    private val maxLaunches: Int = MAX_FAILED_LAUNCHES,
) {
    @Volatile
    private var opened: T? = null

    private var failedAt: Long? = null

    /** This launch already added itself to the ledger. */
    private var counted = false

    @Synchronized
    fun get(): T? {
        opened?.let { return it }
        failedAt?.let { if (clock() - it < backoffMillis) return null }
        val error =
            try {
                return open().also(::succeeded)
            } catch (e: Throwable) {
                e
            }
        failedAt = clock()
        if (isUnrecoverable(error)) return resetAndOpen()
        // Locked: the keystore can't work yet, which says nothing about the store.
        if (!runCatching(isUserUnlocked).getOrDefault(false)) return null
        if (counted) return null
        counted = true
        val name = error.javaClass.name
        val previous = runCatching(ledger::read).getOrNull()
        val launches = if (previous != null && previous.first == name) previous.second + 1 else 1
        if (launches >= maxLaunches) return resetAndOpen()
        runCatching { ledger.write(name, launches) }
        return null
    }

    private fun resetAndOpen(): T? {
        reset()
        runCatching(ledger::clear)
        return try {
            open().also(::succeeded)
        } catch (_: Throwable) {
            failedAt = clock()
            null
        }
    }

    private fun succeeded(store: T) {
        opened = store
        failedAt = null
        runCatching { if (ledger.read() != null) ledger.clear() }
    }

    companion object {
        const val BACKOFF_MILLIS = 5_000L
        const val MAX_FAILED_LAUNCHES = 3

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
