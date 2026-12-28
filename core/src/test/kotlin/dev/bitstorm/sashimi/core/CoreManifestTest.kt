package dev.bitstorm.sashimi.core

import android.content.ComponentName
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** What :core's own code needs, it declares, so that any app built on it has it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CoreManifestTest {
    private val context = RuntimeEnvironment.getApplication()

    @Test
    fun `the network may be asked about, and a download may run in the foreground`() {
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        val asked = info.requestedPermissions.orEmpty().map { it.substringAfterLast('.') }
        val needed = listOf("ACCESS_NETWORK_STATE", "FOREGROUND_SERVICE", "FOREGROUND_SERVICE_DATA_SYNC")
        assertTrue("asked: $asked", asked.containsAll(needed))
    }

    @Test
    fun `WorkManager's service, which runs a download, says it carries data`() {
        val service = ComponentName(context, "androidx.work.impl.foreground.SystemForegroundService")
        val type = context.packageManager.getServiceInfo(service, 0).foregroundServiceType
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC, type)
    }
}
