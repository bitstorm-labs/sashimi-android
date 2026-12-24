package dev.bitstorm.sashimi.ui.components

import dev.bitstorm.sashimi.core.session.ServerConfig
import org.junit.Assert.assertEquals
import org.junit.Test

/** Addresses where there is room for ten letters. */
class ShownAddressesTest {
    private fun shown(vararg addresses: String): List<String> {
        val servers = addresses.map { ServerConfig(it, "Fable House", "http://$it", "maple", "maple") }
        val shown = shownAddresses(servers) { it.length <= 10 }
        return addresses.map { shown.getValue(it).shown }
    }

    @Test
    fun `what fits is whole, and the rest keeps as much of its start and end as fits`() =
        assertEquals(listOf("abcdefghij", "12345…890a"), shown("abcdefghij", "1234567890a"))

    @Test
    fun `two that would look the same are whole, and a third isn't`() =
        assertEquals(
            listOf("media-east.example", "media-west.example", "attic…mple"),
            shown("media-east.example", "media-west.example", "attic.somewhere.example"),
        )
}
