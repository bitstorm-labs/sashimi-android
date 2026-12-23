package dev.bitstorm.sashimi.core.util

import org.junit.Assert.assertEquals
import org.junit.Test

class AppVersionTest {
    private fun labelAndNumber(versionName: String) = AppVersion(versionName).let { it.label to it.number }

    @Test
    fun `Settings shows the beta, and servers get the plain version`() {
        assertEquals("0.38.0 (beta 1)" to "0.38.0", labelAndNumber("0.38.0-beta1"))
        assertEquals("0.38.0 (beta 12)" to "0.38.0", labelAndNumber("0.38.0-beta12"))
        assertEquals("0.38.0" to "0.38.0", labelAndNumber("0.38.0"))
    }
}
