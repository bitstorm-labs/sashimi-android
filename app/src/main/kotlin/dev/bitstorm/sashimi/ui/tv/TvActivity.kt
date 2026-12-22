package dev.bitstorm.sashimi.ui.tv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.theme.SashimiBackground
import dev.bitstorm.sashimi.ui.tv.focus.TvButton
import dev.bitstorm.sashimi.ui.tv.focus.TvButtonStyle
import dev.bitstorm.sashimi.ui.tv.focus.TvCard
import dev.bitstorm.sashimi.ui.tv.focus.TvRow

/**
 * The Android TV app (#164). Declared in the debug manifest only, so release
 * builds neither start it nor carry its code.
 */
class TvActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { SashimiTvTheme { TvApp(ServiceLocator.session) { TvPlaceholder() } } }
    }
}

private const val PLACEHOLDER_CARDS = 12

/** Stands in for Home: enough to try the focus pieces with a remote. */
@Composable
internal fun TvPlaceholder() {
    val first = remember { FocusRequester() }
    var last by remember { mutableStateOf("Sashimi for Android TV") }
    LaunchedEffect(Unit) { first.requestFocus() }
    Column(
        Modifier.fillMaxSize().background(SashimiBackground).padding(vertical = TvMargins.Vertical),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        Text(last, Modifier.padding(horizontal = TvMargins.Side), fontSize = 20.sp)
        Row(Modifier.padding(horizontal = TvMargins.Side), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            TvButton("Play", onClick = { last = "Play" }, Modifier.focusRequester(first), style = TvButtonStyle.Prominent)
            TvButton("Add to List", onClick = { last = "Add to List" })
        }
        TvRow {
            items(PLACEHOLDER_CARDS, key = { it }) { index ->
                TvCard(
                    onClick = { last = "Card $index" },
                    artSize = DpSize(110.dp, 165.dp),
                    onLongClick = { last = "Held card $index" },
                    art = {},
                    caption = { Text("Card $index", Modifier.padding(top = 6.dp), fontSize = 12.sp) },
                )
            }
        }
    }
}
