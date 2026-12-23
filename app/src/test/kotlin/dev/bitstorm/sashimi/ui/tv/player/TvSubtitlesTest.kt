package dev.bitstorm.sashimi.ui.tv.player

import android.app.Activity
import android.app.Application
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.os.Looper
import android.view.View.MeasureSpec
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.core.graphics.createBitmap
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.text.SubtitleParser
import androidx.media3.extractor.text.ssa.SsaParser
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.media3.ui.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Where the words can go, on a 1920 by 1080 TV with two pixels to a dp. */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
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
        return 1080 - (frame.top + words.top + words.getChildAt(0).run { bottom - paddingBottom })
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

    /** Where on the screen the magenta of [cues] ends up. */
    private fun drawn(vararg cues: Cue): Rect {
        clearance()
        subtitles.show(cues.toList())
        val screen = createBitmap(1920, 1080)
        view.draw(Canvas(screen))
        val pixels = IntArray(1920 * 1080).also { screen.getPixels(it, 0, 1920, 0, 0, 1920, 1080) }
        val found = pixels.indices.filter { pixels[it] == Color.MAGENTA }
        assertTrue("something is drawn", found.isNotEmpty())
        return Rect(found.minOf { it % 1920 }, found.first() / 1920, found.maxOf { it % 1920 } + 1, found.last() / 1920 + 1)
    }

    /** An image subtitle as Media3's PGS and VobSub parsers make them, at [top] on a 1920 by 1080 plane. */
    private fun image(
        top: Int,
        height: Int = 100,
    ) = Cue
        .Builder()
        .setBitmap(createBitmap(960, height).apply { eraseColor(Color.MAGENTA) })
        .setPosition(480 / 1920f)
        .setPositionAnchor(Cue.ANCHOR_TYPE_START)
        .setLine(top / 1080f, Cue.LINE_TYPE_FRACTION)
        .setLineAnchor(Cue.ANCHOR_TYPE_START)
        .setSize(960 / 1920f)
        .setBitmapHeight(height / 1080f)
        .build()

    @Test
    fun `an image keeps its shape as it moves off the edge and above the controls`() {
        assertEquals(Rect(480, 926, 1440, 1026), drawn(image(top = 970)))
        subtitles.areCovered = true
        assertEquals(Rect(480, 674, 1440, 774), drawn(image(top = 970)))
    }

    @Test
    fun `an image that is clear of both stays where the film puts it`() {
        subtitles.areCovered = true
        assertEquals(Rect(480, 60, 1440, 160), drawn(image(top = 60)))
        assertEquals("also with one below it", 60, drawn(image(top = 60), image(top = 970)).top)
    }

    @Test
    fun `two images at the foot keep their distance`() {
        subtitles.areCovered = true
        assertEquals(Rect(480, 554, 1440, 774), drawn(image(top = 850), image(top = 970)))
    }

    @Test
    fun `an image nearly as tall as the screen is not pushed off the top`() {
        subtitles.areCovered = true
        assertEquals(Rect(480, 0, 1440, 900), drawn(image(top = 100, height = 900)))
    }

    /** A line of a styled (ASS) file, through Media3's own parser. */
    private fun styled(text: String): Cue {
        val file =
            """
            [Script Info]
            PlayResX: 1920
            PlayResY: 1080

            [V4+ Styles]
            Format: Name, Fontsize, PrimaryColour, Alignment
            Style: Big,120,&H00FF00FF,2

            [Events]
            Format: Start, End, Style, Text
            Dialogue: 0:00:00.00,0:00:05.00,Big,$text
            """.trimIndent().toByteArray()
        val cues = mutableListOf<Cue>()
        SsaParser().parse(file, 0, file.size, SubtitleParser.OutputOptions.allCues()) { cues += it.cues }
        return cues.single()
    }

    @Test
    fun `styled text keeps its own size as it moves`() {
        val before = drawn(styled("HHHH"))
        assertTrue("$before", before.bottom <= 1026)
        subtitles.areCovered = true
        val above = drawn(styled("HHHH"))
        assertTrue("$above", above.bottom <= 774)
        assertEquals(before.height(), above.height())
        assertEquals(before.width(), above.width())
    }

    @Test
    fun `styled text at the top of the picture stays there`() {
        val before = drawn(styled("{\\an8}HHHH"))
        subtitles.areCovered = true
        val after = drawn(styled("{\\an8}HHHH"))
        assertTrue("$after", after.top in 0..before.top)
        assertTrue("$before to $after", before.top - after.top < 20)
        assertEquals(before.height(), after.height())
    }
}
