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
 * temporary: the file is left alone, this access sees no store, and the next
 * access tries again. Resetting on those used to sign people out of every
 * server for good over a hiccup.
 */
internal class TokenStoreOpener<T : Any>(
    private val open: () -> T,
    private val reset: () -> Unit,
) {
    @Volatile
    private var opened: T? = null

    @Synchronized
    fun get(): T? {
        opened?.let { return it }
        try {
            return open().also { opened = it }
        } catch (e: Throwable) {
            if (isUnrecoverable(e)) reset()
        }
        // After a reset: a fresh store. After a temporary failure: one immediate
        // retry, else nothing now and another try on the next access.
        return runCatching(open).getOrNull()?.also { opened = it }
    }

    companion object {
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
