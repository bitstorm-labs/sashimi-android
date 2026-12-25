package dev.bitstorm.sashimi.core.deeplink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeepLinkResolverTest {
    private val id = "0123456789abcdef0123456789abcdef"

    @Test
    fun `play link resolves to Play target`() {
        assertEquals(DeepLinkTarget.Play(id), DeepLinkResolver.resolve("sashimi://play/$id"))
    }

    @Test
    fun `item link resolves to Detail target`() {
        assertEquals(DeepLinkTarget.Detail(id), DeepLinkResolver.resolve("sashimi://item/$id"))
    }

    @Test
    fun `a reminder's link leads to its channel`() {
        assertEquals(DeepLinkTarget.Channel(id), DeepLinkResolver.resolve(DeepLinkResolver.channelLink(id)))
        assertNull(DeepLinkResolver.resolve(DeepLinkResolver.channelLink("../Users")))
    }

    @Test
    fun `query and fragment are stripped`() {
        assertEquals(DeepLinkTarget.Detail(id), DeepLinkResolver.resolve("sashimi://item/$id?foo=bar#frag"))
    }

    @Test
    fun `scheme without double slash still parses`() {
        assertEquals(DeepLinkTarget.Play(id), DeepLinkResolver.resolve("sashimi:play/$id"))
    }

    @Test
    fun `dashed GUIDs and numeric rating keys are ids`() {
        val dashed = "01234567-89ab-cdef-0123-456789ABCDEF"
        assertEquals(DeepLinkTarget.Detail(dashed), DeepLinkResolver.resolve("sashimi://item/$dashed"))
        assertEquals(DeepLinkTarget.Play("12345"), DeepLinkResolver.resolve("sashimi://play/12345"))
    }

    @Test
    fun `anything that isn't an item id is refused`() {
        for (bad in listOf("..", "%2E%2E", "abc123", "$id%2F..", "$id;x", "x$id", "${id}0", "%00", "Users", "123456789012345678901")) {
            assertNull(bad, DeepLinkResolver.resolve("sashimi://play/$bad"))
            assertNull(bad, DeepLinkResolver.resolve("sashimi://item/$bad"))
        }
    }

    @Test
    fun `unknown host returns null`() {
        assertNull(DeepLinkResolver.resolve("sashimi://library/$id"))
    }

    @Test
    fun `missing id returns null`() {
        assertNull(DeepLinkResolver.resolve("sashimi://play"))
        assertNull(DeepLinkResolver.resolve("sashimi://play/"))
    }

    @Test
    fun `foreign scheme and blank input return null`() {
        assertNull(DeepLinkResolver.resolve("https://example.com/item/1"))
        assertNull(DeepLinkResolver.resolve(""))
        assertNull(DeepLinkResolver.resolve(null))
    }
}
