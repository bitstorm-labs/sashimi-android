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

/**
 * The token store is wiped only when it can never be read again: an
 * undecryptable keyset at once, an unknown failure only after it repeats on
 * three separate launches with the user unlocked. Each [TokenStoreOpener] is
 * one launch; the [Ledger] is what survives between them.
 */
class TokenStoreOpenerTest {
    /** A store on "disk": [tokens] survive until [reset] deletes them. */
    private class Disk {
        var tokens = mutableMapOf("server.a" to "token-a", "seerr.session.x" to "cookie")
        var resets = 0
        var opens = 0
        var failing: (() -> Throwable)? = null
        val failures = ArrayDeque<Throwable>()

        fun open(): MutableMap<String, String> {
            opens++
            failures.removeFirstOrNull()?.let { throw it }
            failing?.let { throw it() }
            return tokens
        }

        fun reset() {
            resets++
            tokens = mutableMapOf()
        }
    }

    private class Ledger : TokenStoreFailureLedger {
        var entry: Pair<String, Int>? = null

        override fun read() = entry

        override fun write(
            failureClass: String,
            launches: Int,
        ) {
            entry = failureClass to launches
        }

        override fun clear() {
            entry = null
        }
    }

    private var now = 0L
    private var unlocked = true
    private val ledger = Ledger()

    private fun launch(disk: Disk) =
        TokenStoreOpener(
            disk::open,
            disk::reset,
            ledger,
            isUserUnlocked = { unlocked },
            clock = { now },
            backoffMillis = 1_000,
            maxLaunches = 3,
        )

    @Test
    fun `a temporary keystore failure keeps every token and a later access reads them`() {
        val disk = Disk()
        disk.failures += KeyStoreException("Keystore not initialized")
        val opener = launch(disk)

        assertNull("nothing readable right now", opener.get())
        now += 1_000
        assertEquals("token-a", opener.get()?.get("server.a"))
        assertEquals("cookie", opener.get()?.get("seerr.session.x"))
        assertEquals(0, disk.resets)
    }

    @Test
    fun `repeats within one launch never reset, however many`() {
        val disk = Disk().apply { failing = { IllegalStateException("odd OEM failure") } }
        val opener = launch(disk)

        repeat(50) {
            assertNull(opener.get())
            now += 1_000
        }
        assertEquals(0, disk.resets)
        assertEquals("counted once for the launch", IllegalStateException::class.java.name to 1, ledger.entry)
    }

    @Test
    fun `within the backoff the keystore isn't asked again`() {
        val disk = Disk()
        disk.failures += KeyStoreException("busy")
        val opener = launch(disk)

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
    fun `failures while the user is locked never count`() {
        val disk = Disk().apply { failing = { IllegalStateException("locked") } }
        unlocked = false
        repeat(5) {
            val opener = launch(disk)
            assertNull(opener.get())
        }
        assertEquals(0, disk.resets)
        assertNull("nothing recorded", ledger.entry)
    }

    @Test
    fun `the same unknown failure on three unlocked launches resets so sign-in works again`() {
        val disk = Disk().apply { failing = { IllegalStateException("odd OEM failure") } }
        assertNull(launch(disk).get())
        assertNull(launch(disk).get())
        assertEquals(0, disk.resets)

        disk.failing = null
        disk.failures += IllegalStateException("odd OEM failure")
        val store = launch(disk).get()

        assertEquals(1, disk.resets)
        assertTrue("a fresh, empty store", store!!.isEmpty())
        assertNull(ledger.entry)
    }

    @Test
    fun `different failures on different launches don't add up`() {
        val disk = Disk()
        disk.failures += KeyStoreException("busy")
        assertNull(launch(disk).get())
        disk.failures += IOException("read failed")
        assertNull(launch(disk).get())
        disk.failures += ProviderException("busy")
        assertNull(launch(disk).get())
        assertEquals(0, disk.resets)
        assertEquals(ProviderException::class.java.name to 1, ledger.entry)
    }

    @Test
    fun `a success clears the count`() {
        val disk = Disk()
        disk.failures += IllegalStateException("odd")
        assertNull(launch(disk).get())
        disk.failures += IllegalStateException("odd")
        assertNull(launch(disk).get())
        assertEquals(2, ledger.entry?.second)

        assertEquals("token-a", launch(disk).get()?.get("server.a"))
        assertNull(ledger.entry)

        // Two more failures after the success are 1 and 2 again, not a reset.
        disk.failures += IllegalStateException("odd")
        assertNull(launch(disk).get())
        disk.failures += IllegalStateException("odd")
        assertNull(launch(disk).get())
        assertEquals(0, disk.resets)
    }

    @Test
    fun `a keyset the key can no longer decrypt is reset at once`() {
        val disk = Disk()
        disk.failures += GeneralSecurityException("decryption failed", AEADBadTagException("tag mismatch"))
        val opener = launch(disk)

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
