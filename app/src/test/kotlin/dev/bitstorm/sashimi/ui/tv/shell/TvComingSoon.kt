package dev.bitstorm.sashimi.ui.tv.shell

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.ui.tv.TvMargins
import dev.bitstorm.sashimi.ui.tv.focus.TvButton
import dev.bitstorm.sashimi.ui.tv.focus.TvFirstFocus

/** Holds a section's place until its own PR (#164). The button gives the remote somewhere to be. */
@Composable
internal fun TvComingSoon(title: String) {
    val button = remember { FocusRequester() }
    TvFirstFocus(button)
    Column(Modifier.padding(horizontal = 20.dp, vertical = TvMargins.Vertical), Arrangement.spacedBy(16.dp)) {
        Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        TvButton("$title: coming soon", onClick = {}, Modifier.focusRequester(button))
    }
}
