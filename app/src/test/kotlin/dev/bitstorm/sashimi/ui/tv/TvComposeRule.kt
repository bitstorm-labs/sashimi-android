package dev.bitstorm.sashimi.ui.tv

import android.graphics.Bitmap
import android.graphics.Color
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.NativeKeyEvent
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.rules.ActivityScenarioRule
import coil3.ColorImage
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.decode.DataSource
import coil3.intercept.Interceptor
import coil3.request.ImageResult
import coil3.request.SuccessResult
import dev.bitstorm.sashimi.HeldServer
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiBackground
import dev.bitstorm.sashimi.ui.tv.focus.setTvContent
import dev.bitstorm.sashimi.ui.util.ImageUrlBuilder
import dev.bitstorm.sashimi.ui.util.LocalImageUrls
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement
import java.io.File

/**
 * Drives Compose with a remote. Compose gives most controls no focus in touch
 * mode, which is how tests start, so [show] leaves it first: otherwise a
 * focus test could pass or fail for the wrong reason.
 */
class TvComposeRule : TestRule {
    val compose: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule<ComponentActivity>()

    override fun apply(
        base: Statement,
        description: Description,
    ): Statement = compose.apply(base, description)

    /**
     * Shows [content] in the TV theme, out of touch mode. Asked of the view
     * itself: Instrumentation.setInTouchMode has no effect under Robolectric.
     */
    fun show(content: @Composable () -> Unit) = show(isKeyboardShown = { false }, content)

    /** [show], beside a TV keyboard. */
    fun show(
        isKeyboardShown: () -> Boolean,
        content: @Composable () -> Unit,
    ) {
        SingletonImageLoader.setUnsafe(paintedImages())
        val images = ImageUrlBuilder { server.client }
        val screen: @Composable () -> Unit = {
            val inputMode = LocalInputModeManager.current
            // Listed first, so it runs before any effect of the content asks for focus. Refused
            // while nothing on screen can take focus; [send] asks again then.
            LaunchedEffect(Unit) {
                inputModes = inputMode
                inputMode.requestInputMode(InputMode.Keyboard)
            }
            SashimiTvTheme {
                CompositionLocalProvider(LocalImageUrls provides images) {
                    Box(Modifier.fillMaxSize().background(SashimiBackground)) { content() }
                }
            }
        }
        compose.runOnUiThread { compose.activity.setTvContent({ isKeyboardShown() }, screen) }
        compose.waitForIdle()
    }

    private val server by lazy { HeldServer() }

    /** Every picture is a plain colour of its own, so nothing is fetched and renders still show where pictures go. */
    private fun paintedImages(): ImageLoader =
        ImageLoader
            .Builder(ApplicationProvider.getApplicationContext())
            .components {
                add(
                    object : Interceptor {
                        override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
                            val hue = Math.floorMod(chain.request.data.hashCode(), 360).toFloat()
                            val color = Color.HSVToColor(floatArrayOf(hue, 0.45f, 0.45f))
                            return SuccessResult(ColorImage(color, 1600, 900), chain.request, DataSource.MEMORY)
                        }
                    },
                )
            }.build()

    private var inputModes: InputModeManager? = null

    /** One short press. */
    fun press(
        keyCode: Int,
        times: Int = 1,
    ) = repeat(times) {
        send(keyCode, KeyEvent.ACTION_DOWN)
        send(keyCode, KeyEvent.ACTION_UP)
    }

    /**
     * Holds a key as Android reports it: a press, then repeats until [release].
     * Time passes on Compose's own clock.
     */
    fun hold(
        keyCode: Int,
        repeats: Int = 20,
    ) {
        send(keyCode, KeyEvent.ACTION_DOWN)
        for (count in 1..repeats) {
            compose.mainClock.advanceTimeBy(REPEAT_MS)
            eventMs += REPEAT_MS
            send(keyCode, KeyEvent.ACTION_DOWN, count)
        }
    }

    /** A key that was already down when the screen under test appeared. */
    fun repeat(keyCode: Int) = send(keyCode, KeyEvent.ACTION_DOWN, repeatCount = 5)

    fun release(keyCode: Int) = send(keyCode, KeyEvent.ACTION_UP)

    /** When the next key event happens, for a screen that measures a hold. */
    private var eventMs = 1_000L

    /** Through the window and then the activity, as a real remote's keys arrive, not at a chosen node. */
    private fun send(
        keyCode: Int,
        action: Int,
        repeatCount: Int = 0,
    ) {
        compose.runOnUiThread { inputModes?.takeIf { it.inputMode == InputMode.Touch }?.requestInputMode(InputMode.Keyboard) }
        val event = NativeKeyEvent(eventMs, eventMs, action, keyCode, repeatCount)
        compose.runOnUiThread {
            if (!compose.activity.window.decorView
                    .dispatchKeyEventPreIme(event)
            ) {
                compose.activity.dispatchKeyEvent(event)
            }
        }
        compose.waitForIdle()
    }

    /** The label of the one focused element: its description, or else its text. */
    fun focusedText(): String {
        val (descriptions, texts) = focusedLabels()
        return descriptions.ifEmpty { texts }.joinToString(" ")
    }

    /** Everything the focused element says, for a card whose badges speak too. */
    fun focusedWords(): List<String> = focusedLabels().let { (descriptions, texts) -> descriptions + texts }

    private fun focusedLabels(): Pair<List<String>, List<String>> {
        val node = compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.Focused, true)).fetchSemanticsNode()
        return node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() to
            node.config
                .getOrNull(SemanticsProperties.Text)
                .orEmpty()
                .map { it.text }
    }

    /** Whether the ring's colour is on the focused element or just around it: focus nobody can see is no focus. */
    fun focusIsVisible(): Boolean {
        val node = compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.Focused, true)).fetchSemanticsNode()
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        val area = node.boundsInRoot.inflate(RING_PX)
        val accent = SashimiAccent.toArgb()
        val columns = area.left.toInt().coerceAtLeast(0)..<area.right.toInt().coerceAtMost(image.width)
        val rows = area.top.toInt().coerceAtLeast(0)..<area.bottom.toInt().coerceAtMost(image.height)
        return columns.any { x -> rows.any { y -> image.getPixel(x, y) == accent } }
    }

    fun hasFocus(): Boolean =
        compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Focused, true)).fetchSemanticsNodes().isNotEmpty()

    /** Whether all of the focused element is in view, not scrolled off the page. */
    fun focusIsOnScreen(): Boolean {
        val node = compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.Focused, true)).fetchSemanticsNode()
        // Clipped to what shows; a card grows a little in focus, hence "nearly".
        val seen = node.boundsInRoot
        return seen.width >= node.size.width * 0.98f && seen.height >= node.size.height * 0.98f
    }

    fun text(text: String): SemanticsNodeInteraction = compose.onNodeWithText(text)

    /** Saves the screen as a PNG for CI to upload: the way to check it against its mockup without a TV. Needs NATIVE graphics. */
    fun screenshot(name: String) {
        compose.waitForIdle()
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        val file = File("build/tv-screenshots/$name.png").apply { parentFile?.mkdirs() }
        file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object {
        const val REPEAT_MS = 50L

        /** The ring is 2 dp wide, at 2 px each, around whatever has the focus. */
        const val RING_PX = 4f
    }
}
