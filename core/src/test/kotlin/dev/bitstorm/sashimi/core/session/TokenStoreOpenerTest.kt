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
        var opens = 0
        val failures = ArrayDeque<Throwable>()

        fun open(): MutableMap<String, String> {
            opens++
            failures.removeFirstOrNull()?.let { throw it }
            return tokens
        }

        fun reset() {
            resets++
            tokens = mutableMapOf()
        }
    }

    private var now = 0L

    private fun opener(disk: Disk) = TokenStoreOpener(disk::open, disk::reset, clock = { now }, backoffMillis = 1_000, maxSameFailures = 3)

    @Test
    fun `a temporary keystore failure keeps every token and a later access reads them`() {
        val disk = Disk()
        disk.failures += KeyStoreException("Keystore not initialized")
        val opener = opener(disk)

        assertNull("nothing readable right now", opener.get())
        now += 1_000
        assertEquals("token-a", opener.get()?.get("server.a"))
        assertEquals("cookie", opener.get()?.get("seerr.session.x"))
        assertEquals(0, disk.resets)
    }

    @Test
    fun `failures of different kinds never add up to a reset`() {
        val disk = Disk()
        disk.failures += KeyStoreException("busy")
        disk.failures += IOException("read failed")
        disk.failures += ProviderException("busy")
        disk.failures += KeyStoreException("busy")
        val opener = opener(disk)

        repeat(4) {
            assertNull(opener.get())
            now += 1_000
        }
        assertEquals("token-a", opener.get()?.get("server.a"))
        assertEquals(0, disk.resets)
    }

    @Test
    fun `within the backoff the keystore isn't asked again`() {
        val disk = Disk()
        disk.failures += KeyStoreException("busy")
        val opener = opener(disk)

        assertNull(opener.get())
        repeat(20) { assertNull(opener.get()) }
        assertEquals("one open for 21 accesses", 1, disk.opens)
        now += 999
        assertNull(opener.get())
        assertEquals(1, disk.opens)
        now += 1
        assertEquals("token-a", opener.get()?.get("server.a"))
        assertEquals(2, disk.opens)
    }

    @Test
    fun `the same unknown failure three times in a row resets so sign-in works again`() {
        val disk = Disk()
        repeat(3) { disk.failures += IllegalStateException("some permanent OEM failure") }
        val opener = opener(disk)

        assertNull(opener.get())
        now += 1_000
        assertNull(opener.get())
        now += 1_000
        assertEquals(0, disk.resets)
        val store = opener.get()
        assertEquals(1, disk.resets)
        assertTrue("a fresh, empty store", store!!.isEmpty())
    }

    @Test
    fun `a keyset the key can no longer decrypt is reset at once`() {
        val disk = Disk()
        disk.failures += GeneralSecurityException("decryption failed", AEADBadTagException("tag mismatch"))
        val opener = opener(disk)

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
