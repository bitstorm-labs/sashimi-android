package dev.bitstorm.sashimi.ui.auth

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.server.ServerKind
import dev.bitstorm.sashimi.ui.theme.JellyfinPurple
import dev.bitstorm.sashimi.ui.theme.OnPlexGold
import dev.bitstorm.sashimi.ui.theme.PlexGold
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary

/** Jellyfin or Plex: the first thing of the first run, and of Add Server. */
@Composable
internal fun ConnectChoice(
    onChoose: (ServerKind) -> Unit,
    modifier: Modifier = Modifier,
    /** Null on the first run, where there is nothing behind it. */
    onCancel: (() -> Unit)? = null,
    /** What there is to know before choosing. */
    message: String? = null,
) = Column(
    modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
    verticalArrangement = Arrangement.Center,
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    Image(painterResource(R.drawable.sashimi_logo), contentDescription = null, Modifier.size(96.dp))
    Text(
        "Sashimi",
        Modifier.padding(top = 12.dp).semantics { heading() },
        style = MaterialTheme.typography.headlineLarge,
    )
    Text(
        stringResource(R.string.auth_connect_to_server_intro),
        Modifier.padding(top = 4.dp),
        color = SashimiTextSecondary,
        style = MaterialTheme.typography.bodyLarge,
        textAlign = TextAlign.Center,
    )
    if (message != null) {
        Text(
            message,
            Modifier.padding(top = 12.dp).widthIn(max = 400.dp).semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.error,
            textAlign = TextAlign.Center,
        )
    }
    Spacer(Modifier.height(32.dp))
    KindButton(stringResource(R.string.auth_sign_in_with_jellyfin), JellyfinPurple, Color.White) { onChoose(ServerKind.JELLYFIN) }
    KindButton(stringResource(R.string.auth_sign_in_with_plex), PlexGold, OnPlexGold) { onChoose(ServerKind.PLEX) }
    if (onCancel != null) TextButton(onCancel, Modifier.padding(top = 8.dp)) { Text(stringResource(R.string.common_cancel)) }
}

@Composable
private fun KindButton(
    text: String,
    color: Color,
    onColor: Color,
    onClick: () -> Unit,
) = Button(
    onClick,
    Modifier
        .padding(vertical = 6.dp)
        .widthIn(max = 400.dp)
        .fillMaxWidth()
        .heightIn(min = 52.dp),
    colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = onColor),
) { Text(text, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center) }
