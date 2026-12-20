package dev.bitstorm.sashimi.core

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * core/build.gradle.kts hands Robolectric one android-all jar, and the tests ask for
 * `@Config(sdk = [34])`. The jar's version is a hard-coded string, so a bump of one
 * without the other would surface as an obscure offline-resolution failure. Fail here
 * instead, saying what to change.
 */
class RobolectricJarMatchesSdkTest {
    @Test
    fun `the offline Robolectric jar is the Android 14 one that sdk 34 maps to`() {
        val dir = File(System.getProperty("robolectric.dependency.dir") ?: error("robolectric.dependency.dir is not set"))
        val jars = dir.listFiles { f -> f.name.startsWith("android-all-instrumented-") }.orEmpty().map { it.name }
        assertEquals(
            "core/build.gradle.kts must resolve exactly one android-all jar, the 14-robolectric one for @Config(sdk = [34]); found $jars",
            1,
            jars.count { it.startsWith("android-all-instrumented-14-robolectric-") },
        )
        assertEquals("unexpected extra android-all jars: $jars", 1, jars.size)
    }
}
