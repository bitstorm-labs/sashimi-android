package dev.bitstorm.sashimi.ui.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.core.quickconnect.QuickConnectSignIn
import dev.bitstorm.sashimi.core.quickconnect.QuickConnectSignInPhase
import dev.bitstorm.sashimi.ui.theme.SashimiCaution
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary

/** The Quick Connect code in place of the password fields (port of the iPhone app's). */
@Composable
internal fun QuickConnectEntry(
    phase: QuickConnectSignInPhase,
    onNewCode: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier,
) = Column(
    modifier.padding(top = 24.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    when (phase) {
        is QuickConnectSignInPhase.Waiting -> {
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
            Progress("Waiting for approval…")
        }
        QuickConnectSignInPhase.Expired -> Ended("Code expired", SashimiCaution, "Get New Code", onNewCode)
        is QuickConnectSignInPhase.Failed -> Ended(phase.message, MaterialTheme.colorScheme.error, "Try Again", onNewCode)
        QuickConnectSignInPhase.SigningIn, QuickConnectSignInPhase.SignedIn -> Progress("Signing in…")
        QuickConnectSignInPhase.Idle, QuickConnectSignInPhase.Requesting -> Progress("Getting a code…")
    }
    TextButton(onClick = onCancel) { Text("Cancel") }
}

@Composable
private fun Progress(text: String) =
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        Text(text, color = SashimiTextSecondary)
    }

@Composable
private fun Ended(
    message: String,
    color: Color,
    action: String,
    onAction: () -> Unit,
) {
    Text(message, color = color, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
    Button(onClick = onAction) { Text(action) }
}
