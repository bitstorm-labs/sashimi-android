package dev.bitstorm.sashimi.ui.wrapped

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.graphics.asImageBitmap
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WrappedShareTest {
    private val app: Application = ApplicationProvider.getApplicationContext()

    private fun bitmap() = Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888)

    @Test
    fun `writes a png under cache wrapped`() {
        val file = WrappedShare.writePng(bitmap(), app.cacheDir, 2026)
        assertEquals(File(app.cacheDir, "wrapped/sashimi-wrapped-2026.png"), file)
        assertTrue(file.exists())
        val head = file.readBytes().take(4)
        assertEquals(listOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte()), head)
    }

    @Test
    fun `writing removes other years' images`() {
        val old = WrappedShare.writePng(bitmap(), app.cacheDir, 2025)
        val other = File(old.parentFile, "keep.txt").apply { writeText("x") }
        val now = WrappedShare.writePng(bitmap(), app.cacheDir, 2026)
        assertTrue(!old.exists())
        assertTrue(now.exists())
        assertTrue(other.exists())
    }

    @Test
    fun `prepare and launch start a chooser for an image stream`() {
        val prepared = WrappedShare.prepare(app, bitmap().asImageBitmap(), 2026)
        WrappedShare.launch(app, prepared)
        val chooser = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        @Suppress("DEPRECATION")
        val send = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals("image/png", send.type)
        @Suppress("DEPRECATION")
        val uri = send.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)!!
        assertEquals("dev.bitstorm.sashimi.wrappedshare", uri.authority)
        assertEquals(uri, send.clipData!!.getItemAt(0).uri)
    }

    @Test
    fun `failed shows a toast and starts nothing`() {
        WrappedShare.failed(app, java.io.IOException("disk full"))
        assertEquals("Couldn't share your year", ShadowToast.getTextOfLatestToast())
        assertEquals(null, shadowOf(app).nextStartedActivity)
    }
}
