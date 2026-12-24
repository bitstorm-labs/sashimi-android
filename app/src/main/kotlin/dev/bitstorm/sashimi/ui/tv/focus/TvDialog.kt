package dev.bitstorm.sashimi.ui.tv.focus

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary

/**
 * Says something, or asks before doing it. Focus starts on [dismissLabel], the
 * choice that changes nothing. The caller removes it and moves focus back.
 */
@Composable
fun TvDialog(
    title: String,
    text: String,
    dismissLabel: String,
    onDismiss: () -> Unit,
    confirmLabel: String? = null,
    onConfirm: () -> Unit = {},
) {
    BackHandler(onBack = onDismiss)
    val dismiss = remember { FocusRequester() }
    LaunchedEffect(Unit) { dismiss.requestFocus() }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)), Alignment.Center) {
        val shape = RoundedCornerShape(12.dp)
        Column(
            Modifier
                .ignoreHeldOk()
                // The focus starts on a button, which doesn't say what it is for.
                .semantics { paneTitle = "$title. $text" }
                .width(420.dp)
                .background(TvPanelColor, shape)
                .border(0.5.dp, Color.White.copy(alpha = 0.09f), shape)
                .padding(20.dp),
            Arrangement.spacedBy(10.dp),
        ) {
            Text(title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Text(text, color = SashimiTextSecondary, fontSize = 14.sp, lineHeight = 19.sp)
            Row(
                Modifier
                    .focusProperties {
                        onExit = {
                            if (requestedFocusDirection in
                                TvArrows
                            ) {
                                cancelFocusChange()
                            }
                        }
                    }.focusGroup()
                    .padding(top = 8.dp),
                Arrangement.spacedBy(14.dp),
            ) {
                TvButton(dismissLabel, onDismiss, Modifier.focusRequester(dismiss), style = TvButtonStyle.Submit)
                if (confirmLabel != null) TvButton(confirmLabel, onConfirm, style = TvButtonStyle.Submit)
            }
        }
    }
}
