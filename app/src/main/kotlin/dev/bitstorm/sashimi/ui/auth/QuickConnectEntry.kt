package dev.bitstorm.sashimi.ui.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.core.network.isUnencryptedServerUrl
import dev.bitstorm.sashimi.core.quickconnect.QuickConnectSignIn
import dev.bitstorm.sashimi.core.quickconnect.QuickConnectSignInPhase
import dev.bitstorm.sashimi.ui.theme.SashimiCaution
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.util.asString
import dev.bitstorm.sashimi.ui.util.words

internal const val UNENCRYPTED_SIGN_IN = "This server uses http://, so your sign-in is sent unencrypted."

internal fun signInTo(serverUrl: String): String = "Sign in to " + serverUrl.substringAfter("://")

/** The Quick Connect code in place of the password fields (port of the iPhone app's). */
@Composable
internal fun QuickConnectEntry(
    phase: QuickConnectSignInPhase,
    serverUrl: String,
    onNewCode: () -> Unit,
    onCodeShown: (Boolean) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier,
) = Column(
    modifier.padding(top = 24.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    // Which server the code is for: approving it signs in there.
    Text(signInTo(serverUrl), color = SashimiTextSecondary, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
    if (phase is QuickConnectSignInPhase.Waiting) {
        WhileCodeIsShown(phase.code, onCodeShown)
        SelectionContainer {
            Text(
                QuickConnectSignIn.spaced(phase.code),
                // Read out digit by digit, not as a number in the hundreds of thousands.
                Modifier.semantics { contentDescription = phase.code.toList().joinToString(" ") },
                fontSize = 44.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 4.sp,
            )
        }
        Text(
            "On a device that's already signed in, open Jellyfin › Profile › Quick Connect " +
                "(in Sashimi: Settings › Sign In a TV) and enter this code.",
            color = SashimiTextSecondary,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
    }
    if (isUnencryptedServerUrl(serverUrl)) {
        Text(
            UNENCRYPTED_SIGN_IN,
            color = SashimiTextSecondary,
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
        )
    }
    Status(phase)
    when (phase) {
        QuickConnectSignInPhase.Expired -> Button(onClick = onNewCode) { Text("Get New Code") }
        is QuickConnectSignInPhase.Failed -> Button(onClick = onNewCode) { Text("Try Again") }
        else -> Unit
    }
    TextButton(onClick = onCancel) { Text("Cancel") }
}

/** One text throughout, so that a screen reader hears each change of it. */
@Composable
private fun Status(phase: QuickConnectSignInPhase) {
    val ended = phase == QuickConnectSignInPhase.Expired || phase is QuickConnectSignInPhase.Failed
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (!ended) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        Text(
            when (phase) {
                is QuickConnectSignInPhase.Waiting -> "Waiting for approval…"
                QuickConnectSignInPhase.Expired -> "Code expired"
                is QuickConnectSignInPhase.Failed -> phase.failure.words.asString()
                QuickConnectSignInPhase.SigningIn, QuickConnectSignInPhase.SignedIn -> "Signing in…"
                QuickConnectSignInPhase.Idle, QuickConnectSignInPhase.Requesting -> "Getting a code…"
            },
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color =
                when (phase) {
                    QuickConnectSignInPhase.Expired -> SashimiCaution
                    is QuickConnectSignInPhase.Failed -> MaterialTheme.colorScheme.error
                    else -> SashimiTextSecondary
                },
            style = if (ended) MaterialTheme.typography.titleMedium else LocalTextStyle.current,
            textAlign = TextAlign.Center,
        )
    }
}
