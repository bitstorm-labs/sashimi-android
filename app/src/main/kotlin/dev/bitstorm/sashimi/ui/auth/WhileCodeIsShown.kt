package dev.bitstorm.sashimi.ui.auth

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.compose.LifecycleStartEffect

/** Goes beside a Quick Connect [code]: tells [onShown] when it comes on screen and when it leaves it, with the app too. */
@Composable
internal fun WhileCodeIsShown(
    code: String,
    onShown: (isShown: Boolean) -> Unit,
) {
    val report by rememberUpdatedState(onShown)
    LifecycleStartEffect(code) {
        report(true)
        onStopOrDispose { report(false) }
    }
}
