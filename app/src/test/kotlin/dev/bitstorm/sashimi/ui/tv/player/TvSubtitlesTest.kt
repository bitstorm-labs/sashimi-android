package dev.bitstorm.sashimi.ui.tv.player

import android.app.Activity
import android.app.Application
import android.os.Looper
import android.view.View.MeasureSpec
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.media3.ui.R
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Where the words can go, on a 1920 by 1080 TV with two pixels to a dp. */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w960dp-h540dp-television-xhdpi")
class TvSubtitlesTest {
    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val view =
        PlayerView(activity).apply {
            useController = false
            // In a window, or what it posts never runs.
            activity.addContentView(this, ViewGroup.LayoutParams(1920, 1080))
        }
    private val subtitles = TvSubtitles(view)

    /** Pixels between the lowest a subtitle can reach and the foot of the screen. */
    private fun clearance(shape: Float = 16f / 9f): Int {
        val frame = view.findViewById<AspectRatioFrameLayout>(R.id.exo_content_frame)
        frame.setAspectRatio(shape)
        repeat(2) {
            view.measure(MeasureSpec.makeMeasureSpec(1920, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(1080, MeasureSpec.EXACTLY))
            view.layout(0, 0, 1920, 1080)
            shadowOf(Looper.getMainLooper()).idle()
        }
        val words = view.subtitleView!!
        return 1080 - (frame.top + words.top + words.getChildAt(0).bottom)
    }

    @Test
    fun `they stay inside the edge a TV may cut off`() = assertEquals(54, clearance())

    @Test
    fun `they move above the controls, and back`() {
        subtitles.areCovered = true
        assertEquals(306, clearance())
        subtitles.areCovered = false
        assertEquals(54, clearance())
    }

    @Test
    fun `a wide film's stay in its picture, which is well inside already`() = assertEquals(156, clearance(2.5f))

    @Test
    fun `zoomed in, they are not cut off with the picture`() {
        view.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        assertEquals(54, clearance(4f / 3f))
    }
}
