package dev.bitstorm.sashimi.core.deeplink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PendingDeepLinkTest {
    private val id = "0123456789abcdef0123456789abcdef"

    @Test
    fun `a link that resolves to nothing is consumed too`() {
        val pending = PendingDeepLink()
        pending.set("sashimi://nonsense/..")

        assertNull(pending.take())
        assertNull(pending.link.value)
    }

    @Test
    fun `a link stashed while signed out opens after sign-in`() {
        val pending = PendingDeepLink()
        pending.accountChanged(null)
        pending.set("sashimi://item/$id")
        pending.accountChanged("server-a/user-1")

        assertEquals(DeepLinkTarget.Detail(id), pending.take())
        assertNull(pending.link.value)
    }

    @Test
    fun `signing out drops a stashed link so another account never opens it`() {
        val pending = PendingDeepLink()
        pending.accountChanged("server-a/user-1")
        pending.set("sashimi://play/$id")
        pending.accountChanged(null)
        pending.accountChanged("server-b/user-2")

        assertNull(pending.take())
    }

    @Test
    fun `switching account drops a stashed link`() {
        val pending = PendingDeepLink()
        pending.accountChanged("server-a/user-1")
        pending.set("sashimi://play/$id")
        pending.accountChanged("server-b/user-1")

        assertNull(pending.link.value)
    }
}
