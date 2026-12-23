package dev.bitstorm.sashimi.ui.util

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LowMemoryTest {
    private val app: Application = ApplicationProvider.getApplicationContext()

    @Test
    fun `it goes by the device's own memory`() {
        app.haveMemory(gigabytes = 6.0)
        assertFalse(app.isLowOnMemory())
        app.haveMemory(gigabytes = 1.4)
        assertTrue(app.isLowOnMemory())
    }

    @Test
    fun `a device sold with 2 GB isn't small for what it keeps to itself`() {
        app.haveMemory(gigabytes = 1.6, advertised = 2.0)
        assertFalse(app.isLowOnMemory())
        app.haveMemory(gigabytes = 1.4, advertised = 1.5)
        assertTrue(app.isLowOnMemory())
    }

    @Test
    fun `a small device keeps fewer pictures`() {
        app.haveMemory(gigabytes = 6.0)
        val usual = imageLoaderFor(app).memoryCache!!.maxSize
        app.haveMemory(gigabytes = 1.4)
        val small = imageLoaderFor(app).memoryCache!!.maxSize
        assertTrue("$small of $usual", small < usual)
    }

    @Test
    fun `a small device gets a darker picture for the blur it goes without`() {
        assertEquals(Modifier, Modifier.blurUnless(isLowOnMemory = true, 28.dp))
        assertNotEquals(Modifier, Modifier.blurUnless(isLowOnMemory = false, 28.dp))
        assertTrue(posterScrim(isLowOnMemory = true) > posterScrim(isLowOnMemory = false))
    }
}

internal fun Context.haveMemory(
    gigabytes: Double,
    advertised: Double = 0.0,
) {
    val memory =
        ActivityManager.MemoryInfo().apply {
            totalMem = (gigabytes * 1024 * 1024 * 1024).toLong()
            advertisedMem = (advertised * 1024 * 1024 * 1024).toLong()
        }
    shadowOf(getSystemService(ActivityManager::class.java)).setMemoryInfo(memory)
}
