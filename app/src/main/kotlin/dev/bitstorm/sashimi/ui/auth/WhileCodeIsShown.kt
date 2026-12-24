package dev.bitstorm.sashimi.ui.auth

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState

/** Goes beside a Quick Connect [code]: tells [onShown] when its page opens and closes, whatever the app is in front of. */
@Composable
internal fun WhileCodeIsShown(
    code: String,
    onShown: (isShown: Boolean) -> Unit,
) {
    val report by rememberUpdatedState(onShown)
    DisposableEffect(code) {
        report(true)
        onDispose { report(false) }
    }
}
