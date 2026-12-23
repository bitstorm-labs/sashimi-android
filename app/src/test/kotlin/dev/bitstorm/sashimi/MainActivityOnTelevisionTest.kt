package dev.bitstorm.sashimi

import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.tv.TvActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** On a TV the phone app hands over to the TV app, with the link it was opened by. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MainActivityOnTelevisionTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val link = "sashimi://item/0123456789abcdef0123456789abcdef"

    @Before
    fun onTelevision() = shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_LEANBACK, true)

    @After
    fun tearDown() = ServiceLocator.setPendingDeepLink(null)

    private fun open(flags: Int = 0) {
        val intent = Intent(Intent.ACTION_VIEW, link.toUri(), app, MainActivity::class.java).addFlags(flags)
        val activity = Robolectric.buildActivity(MainActivity::class.java, intent).create().get()
        assertEquals(
            TvActivity::class.java.name,
            shadowOf(activity)
                .nextStartedActivity.component
                ?.className,
        )
        assertTrue(activity.isFinishing)
    }

    @Test
    fun `a link goes on to the TV app`() {
        open()
        assertEquals(link, ServiceLocator.pendingDeepLink.value)
    }

    @Test
    fun `reopened from the recent apps, the old link is not opened again`() {
        open(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)
        assertNull(ServiceLocator.pendingDeepLink.value)
    }
}
