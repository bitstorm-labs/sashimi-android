package dev.bitstorm.sashimi.core.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStoreException
import java.security.ProviderException
import javax.crypto.AEADBadTagException

/** The token store is only wiped when it can never be read again; a hiccup keeps every token. */
class TokenStoreOpenerTest {
    /** A store on "disk": [tokens] survive until [reset] deletes them. */
    private class Disk {
        var tokens = mutableMapOf("server.a" to "token-a", "seerr.session.x" to "cookie")
        var resets = 0
        val failures = ArrayDeque<Throwable>()

        fun open(): MutableMap<String, String> {
            failures.removeFirstOrNull()?.let { throw it }
            return tokens
        }

        fun reset() {
            resets++
            tokens = mutableMapOf()
        }
    }

    @Test
    fun `a temporary keystore failure keeps every token and the next access reads them`() {
        val disk = Disk()
        // Fails the first open and its immediate retry, then the keystore is back.
        disk.failures += KeyStoreException("Keystore not initialized")
        disk.failures += ProviderException("Keystore operation failed")
        val opener = TokenStoreOpener(disk::open, disk::reset)

        assertNull("nothing readable right now", opener.get())
        assertEquals(0, disk.resets)

        assertEquals("token-a", opener.get()?.get("server.a"))
        assertEquals("cookie", opener.get()?.get("seerr.session.x"))
    }

    @Test
    fun `an I O error is temporary too`() {
        val disk = Disk()
        disk.failures += IOException("read failed")
        val opener = TokenStoreOpener(disk::open, disk::reset)

        assertEquals("the immediate retry reads the store", "token-a", opener.get()?.get("server.a"))
        assertEquals(0, disk.resets)
    }

    @Test
    fun `a keyset the key can no longer decrypt is reset so sign-in works again`() {
        val disk = Disk()
        disk.failures += GeneralSecurityException("decryption failed", AEADBadTagException("tag mismatch"))
        val opener = TokenStoreOpener(disk::open, disk::reset)

        val store = opener.get()
        assertEquals(1, disk.resets)
        assertTrue("a fresh, empty store", store!!.isEmpty())
        assertSame("opened once, kept", store, opener.get())
    }

    @Test
    fun `classifies the failures`() {
        assertTrue(TokenStoreOpener.isUnrecoverable(AEADBadTagException()))
        assertTrue(
            TokenStoreOpener.isUnrecoverable(
                IllegalStateException(GeneralSecurityException(java.security.InvalidKeyException("Key permanently invalidated"))),
            ),
        )
        assertTrue(TokenStoreOpener.isUnrecoverable(KeyStoreException("the master key exists but is unusable")))
        assertFalse(TokenStoreOpener.isUnrecoverable(KeyStoreException("Keystore not initialized")))
        assertFalse(TokenStoreOpener.isUnrecoverable(ProviderException("Failed to load key")))
        assertFalse(TokenStoreOpener.isUnrecoverable(IOException("disk")))
    }
}
