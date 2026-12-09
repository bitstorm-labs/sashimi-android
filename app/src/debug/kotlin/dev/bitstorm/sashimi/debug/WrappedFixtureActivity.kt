package dev.bitstorm.sashimi.debug

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dev.bitstorm.sashimi.core.wrapped.Wrapped
import dev.bitstorm.sashimi.core.wrapped.WrappedJson
import dev.bitstorm.sashimi.ui.theme.SashimiTheme
import dev.bitstorm.sashimi.ui.wrapped.WrappedStoryScreen
import dev.bitstorm.sashimi.ui.wrapped.isTelevision

/**
 * Debug only. Plays the Wrapped story from `assets/wrapped/<fixture>.json` with no server, so
 * every title is a name tile:
 * `adb shell am start -n dev.bitstorm.sashimi/.debug.WrappedFixtureActivity --es fixture sparse`
 */
class WrappedFixtureActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val name = intent.getStringExtra("fixture")?.takeIf { it in FIXTURES } ?: "full"
        val wrapped =
            assets.open("wrapped/$name.json").bufferedReader().use {
                WrappedJson.decodeFromString<Wrapped>(it.readText())
            }
        val showShare = !isTelevision(this)
        setContent {
            SashimiTheme {
                WrappedStoryScreen(
                    wrapped = wrapped,
                    posterUrl = { _, _ -> null },
                    showShare = showShare,
                    onClose = ::finish,
                    onShare = { },
                )
            }
        }
    }

    private companion object {
        val FIXTURES = setOf("full", "movies-only", "sparse", "unmatched")
    }
}
