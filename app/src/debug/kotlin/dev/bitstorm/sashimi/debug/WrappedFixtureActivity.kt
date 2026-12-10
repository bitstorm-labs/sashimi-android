package dev.bitstorm.sashimi.debug

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.core.wrapped.Wrapped
import dev.bitstorm.sashimi.core.wrapped.WrappedJson
import dev.bitstorm.sashimi.core.wrapped.rowYears
import dev.bitstorm.sashimi.ui.theme.SashimiBackground
import dev.bitstorm.sashimi.ui.theme.SashimiCard
import dev.bitstorm.sashimi.ui.theme.SashimiTextPrimary
import dev.bitstorm.sashimi.ui.theme.SashimiTheme
import dev.bitstorm.sashimi.ui.wrapped.WrappedHomeRow
import dev.bitstorm.sashimi.ui.wrapped.WrappedStoryScreen
import dev.bitstorm.sashimi.ui.wrapped.isTelevision

/**
 * Debug only. Plays the Wrapped story from `assets/wrapped/<fixture>.json` with no server, so
 * every title is a name tile:
 * `adb shell am start -n dev.bitstorm.sashimi/.debug.WrappedFixtureActivity --es fixture sparse`
 *
 * `--ez homeRow true` instead shows the Home Wrapped row above stand-in Home rows, so the row can
 * be screenshotted without signing in. Add `--es fixture past-years` for a second (2025) card.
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
        if (intent.getBooleanExtra("homeRow", false)) {
            setContent { SashimiTheme { HomeRowPreview(years = wrapped.rowYears) } }
            return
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

    @Composable
    private fun HomeRowPreview(years: List<Int>) {
        Column(
            Modifier
                .fillMaxSize()
                .background(SashimiBackground)
                .safeDrawingPadding()
                .padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text(
                "Sashimi",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = SashimiTextPrimary,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
            WrappedHomeRow(
                years = years,
                onOpen = { year -> Toast.makeText(this@WrappedFixtureActivity, "Open $year", Toast.LENGTH_SHORT).show() },
                onHide = { Toast.makeText(this@WrappedFixtureActivity, "Hidden", Toast.LENGTH_SHORT).show() },
            )
            StandInRow("Continue Watching", width = 260, aspect = 16f / 9f)
            StandInRow("Recently Added Movies", width = 110, aspect = 2f / 3f)
        }
    }

    @Composable
    private fun StandInRow(
        title: String,
        width: Int,
        aspect: Float,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                title,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = SashimiTextPrimary,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(PaddingValues(horizontal = 16.dp)),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                repeat(4) {
                    Box(
                        Modifier
                            .size(width.dp, (width / aspect).dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(SashimiCard),
                    )
                }
            }
        }
    }

    private companion object {
        val FIXTURES = setOf("full", "movies-only", "sparse", "unmatched", "past-years")
    }
}
