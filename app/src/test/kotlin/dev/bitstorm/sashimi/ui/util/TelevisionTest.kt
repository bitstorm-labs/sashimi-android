package dev.bitstorm.sashimi.ui.util

import android.app.Application
import android.content.pm.PackageManager
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class TelevisionTest {
    private val context = RuntimeEnvironment.getApplication()

    private fun televisionWith(feature: String?): Boolean {
        val packages = shadowOf(context.packageManager)
        feature?.let { packages.setSystemFeature(it, true) }
        return isTelevision(context).also { feature?.let { packages.setSystemFeature(it, false) } }
    }

    @Test
    fun `Android TV and Fire TV are televisions, a phone is not`() {
        assertEquals(false, televisionWith(null))
        assertEquals(true, televisionWith(PackageManager.FEATURE_LEANBACK))
        assertEquals(true, televisionWith("amazon.hardware.fire_tv"))
        assertEquals(false, televisionWith(PackageManager.FEATURE_TOUCHSCREEN))
    }
}
