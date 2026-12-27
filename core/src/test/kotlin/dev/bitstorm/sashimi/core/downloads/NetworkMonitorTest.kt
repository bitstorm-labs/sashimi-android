package dev.bitstorm.sashimi.core.downloads

import android.content.Context
import android.net.ConnectivityManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetwork

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NetworkMonitorTest {
    @Test
    fun `another Wi-Fi is another network, though nothing else about it differs`() {
        val context = RuntimeEnvironment.getApplication()
        val monitor = NetworkMonitor(context)
        val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val callback = shadowOf(connectivity).networkCallbacks.single()
        val (first, second) = ShadowNetwork.newInstance(101) to ShadowNetwork.newInstance(102)
        callback.onAvailable(first)
        assertEquals(first, monitor.network.value)
        callback.onAvailable(second)
        callback.onLost(first)
        assertEquals("the old one going is no change", second, monitor.network.value)
        callback.onLost(second)
        assertNull(monitor.network.value)
    }
}
