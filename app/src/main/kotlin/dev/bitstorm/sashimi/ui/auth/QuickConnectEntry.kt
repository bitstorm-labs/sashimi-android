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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.network.isUnencryptedServerUrl
import dev.bitstorm.sashimi.core.quickconnect.QuickConnectSignIn
import dev.bitstorm.sashimi.core.quickconnect.QuickConnectSignInPhase
import dev.bitstorm.sashimi.ui.theme.SashimiCaution
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.util.asString
import dev.bitstorm.sashimi.ui.util.words

@Composable
internal fun signInTo(serverUrl: String): String = stringResource(R.string.auth_sign_in_to, serverUrl.substringAfter("://"))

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
            stringResource(R.string.auth_quick_connect_help),
            color = SashimiTextSecondary,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
    }
    if (isUnencryptedServerUrl(serverUrl)) {
        Text(
            stringResource(R.string.auth_sign_in_unencrypted),
            color = SashimiTextSecondary,
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
        )
    }
    Status(phase)
    when (phase) {
        QuickConnectSignInPhase.Expired -> Button(onClick = onNewCode) { Text(stringResource(R.string.auth_get_new_code)) }
        is QuickConnectSignInPhase.Failed -> Button(onClick = onNewCode) { Text(stringResource(R.string.common_try_again)) }
        else -> Unit
    }
    TextButton(onClick = onCancel) { Text(stringResource(R.string.common_cancel)) }
}

/** One text throughout, so that a screen reader hears each change of it. */
@Composable
private fun Status(phase: QuickConnectSignInPhase) {
    val ended = phase == QuickConnectSignInPhase.Expired || phase is QuickConnectSignInPhase.Failed
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (!ended) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        Text(
            when (phase) {
                is QuickConnectSignInPhase.Waiting -> stringResource(R.string.auth_waiting_for_approval)
                QuickConnectSignInPhase.Expired -> stringResource(R.string.auth_quick_connect_code_expired)
                is QuickConnectSignInPhase.Failed -> phase.failure.words.asString()
                QuickConnectSignInPhase.SigningIn, QuickConnectSignInPhase.SignedIn -> stringResource(R.string.auth_signing_in)
                QuickConnectSignInPhase.Idle, QuickConnectSignInPhase.Requesting -> stringResource(R.string.auth_getting_code)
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
