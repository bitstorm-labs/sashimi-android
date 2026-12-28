package dev.bitstorm.sashimi.core.util

import org.junit.Assert.assertEquals
import org.junit.Test

class AppVersionTest {
    private fun betaAndNumber(versionName: String) = AppVersion(versionName).let { it.beta to it.number }

    @Test
    fun `the beta is read apart, and servers get the plain version`() {
        assertEquals("1" to "0.38.0", betaAndNumber("0.38.0-beta1"))
        assertEquals("12" to "0.38.0", betaAndNumber("0.38.0-beta12"))
        assertEquals(null to "0.38.0", betaAndNumber("0.38.0"))
    }
}
