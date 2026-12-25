package dev.bitstorm.sashimi.ui.tv.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.ui.theme.SashimiBackground
import dev.bitstorm.sashimi.ui.tv.focus.TvButton
import dev.bitstorm.sashimi.ui.tv.focus.TvButtonStyle
import dev.bitstorm.sashimi.ui.tv.focus.TvFirstFocus
import dev.bitstorm.sashimi.ui.tv.focus.announced

/** Instead of a title on a server that is signed out or gone: asking another server would answer about something else. */
@Composable
internal fun TvServerUnavailable(onExit: () -> Unit) =
    Column(
        Modifier.fillMaxSize().background(SashimiBackground),
        Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
        Alignment.CenterHorizontally,
    ) {
        val close = remember { FocusRequester() }
        TvFirstFocus(close)
        Text(
            "The saved session for this title's server is unavailable. Reconnect it in Settings, then try again.",
            Modifier.announced().widthIn(max = 560.dp),
            color = Color.White,
            fontSize = 18.sp,
            lineHeight = 24.sp,
            textAlign = TextAlign.Center,
        )
        TvButton("Close", onExit, Modifier.focusRequester(close), style = TvButtonStyle.Large)
    }
