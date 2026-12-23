package dev.bitstorm.sashimi

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.tv.TvActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** What started the app is read once; nothing after that, the navigation library included, finds anything in it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class StartingIntentTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val link = "sashimi://item/0123456789abcdef0123456789abcdef"

    @After
    fun tearDown() = ServiceLocator.setPendingDeepLink(null)

    private fun isTelevision(yes: Boolean) = shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_LEANBACK, yes)

    private fun intentFor(activity: Class<out Activity>) =
        Intent(Intent.ACTION_VIEW, link.toUri(), app, activity).putExtra("android-support-nav:controller:deepLinkIds", intArrayOf(1))

    private fun assertForgotten(activity: Activity) {
        assertNull(activity.intent.data)
        assertNull(activity.intent.extras)
    }

    @Test
    fun `the phone app keeps the link and forgets the rest`() {
        isTelevision(false)
        val controller = Robolectric.buildActivity(MainActivity::class.java, intentFor(MainActivity::class.java)).create()
        assertEquals(link, ServiceLocator.pendingDeepLink.value)
        assertForgotten(controller.get())

        ServiceLocator.setPendingDeepLink(null)
        controller.newIntent(intentFor(MainActivity::class.java))
        assertEquals(link, ServiceLocator.pendingDeepLink.value)
        assertForgotten(controller.get())
    }

    @Test
    fun `the TV app forgets it all`() {
        isTelevision(true)
        val activity = Robolectric.buildActivity(TvActivity::class.java, intentFor(TvActivity::class.java)).create().get()
        assertFalse(activity.isFinishing)
        assertForgotten(activity)
    }

    @Test
    fun `the TV app on a phone hands over to the phone app`() {
        isTelevision(false)
        val activity = Robolectric.buildActivity(TvActivity::class.java, intentFor(TvActivity::class.java)).create().get()
        val next = shadowOf(activity).nextStartedActivity
        assertEquals(MainActivity::class.java.name, next.component?.className)
        assertNull(next.extras)
        assertTrue(activity.isFinishing)
    }
}
