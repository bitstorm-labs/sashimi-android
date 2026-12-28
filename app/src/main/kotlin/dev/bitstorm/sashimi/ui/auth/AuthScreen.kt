package dev.bitstorm.sashimi.ui.auth

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bitstorm.sashimi.core.network.isUnencryptedServerUrl
import dev.bitstorm.sashimi.core.quickconnect.QuickConnectSignInPhase
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.util.asString

/**
 * Two-step connect flow (URL → credentials), the Compose port of MobileAuthView.
 * [onCancel] renders a Cancel button when shown as the Add Server sheet;
 * [onComplete] lets a presenting sheet dismiss after a successful sign-in.
 */
@Composable
fun AuthScreen(
    viewModel: AuthViewModel,
    modifier: Modifier = Modifier,
    onCancel: (() -> Unit)? = null,
    onComplete: () -> Unit = {},
    banner: String? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val localServers by viewModel.localServers.collectAsStateWithLifecycle()
    val savedServers by viewModel.savedServers.collectAsStateWithLifecycle()
    val quickConnect by viewModel.quickConnectPhase.collectAsStateWithLifecycle()
    val showsCode = state.showLogin && quickConnect != QuickConnectSignInPhase.Idle
    LaunchedEffect(quickConnect) { if (quickConnect == QuickConnectSignInPhase.SignedIn) onComplete() }
    // The view model outlives this screen: without this a code would go on being checked
    // behind a closed sheet, and the next sign-in would open on this one's last step.
    DisposableEffect(viewModel) { onDispose { viewModel.cancelQuickConnect() } }

    // One step back, as Cancel does there, rather than out of the sheet or the app.
    BackHandler(enabled = showsCode, onBack = viewModel::cancelQuickConnect)

    Column(
        modifier =
            modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        val fieldModifier = Modifier.widthIn(max = 480.dp).fillMaxWidth()

        if (banner != null) {
            Text(
                text = banner,
                color = SashimiTextSecondary,
                style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                modifier =
                    fieldModifier
                        .padding(bottom = 16.dp)
                        .background(SashimiAccent.copy(alpha = 0.15f), RoundedCornerShape(8.dp))
                        .padding(12.dp),
            )
        }

        Text(
            text =
                when {
                    showsCode -> "Quick Connect"
                    state.showLogin -> "Sign In"
                    else -> "Connect to Server"
                },
            style = androidx.compose.material3.MaterialTheme.typography.headlineMedium,
        )

        if (!state.showLogin) {
            ServerEntry(
                serverUrl = state.serverUrl,
                isConnecting = state.isConnecting,
                onServerUrlChange = viewModel::onServerUrlChange,
                onConnect = viewModel::connect,
                onCancelAttempt = viewModel::cancelAttempt,
                modifier = fieldModifier,
            )
            FindServers(localServers, savedServers, state.serverUrl, viewModel::findServers, viewModel::pickServer, fieldModifier)
        } else if (showsCode) {
            QuickConnectEntry(
                phase = quickConnect,
                serverUrl = state.normalizedUrl.orEmpty(),
                onNewCode = viewModel::startQuickConnect,
                onCodeShown = viewModel::onQuickConnectCodeShown,
                onCancel = viewModel::cancelQuickConnect,
                modifier = fieldModifier,
            )
        } else {
            LoginEntry(
                username = state.username,
                password = state.password,
                serverUrl = state.normalizedUrl.orEmpty(),
                isUnencrypted = isUnencryptedServerUrl(state.normalizedUrl),
                isConnecting = state.isConnecting,
                onUsernameChange = viewModel::onUsernameChange,
                onPasswordChange = viewModel::onPasswordChange,
                onSignIn = { viewModel.signIn(onComplete) },
                onUseQuickConnect = if (state.quickConnectOffered) viewModel::startQuickConnect else null,
                onUseDifferentServer = viewModel::useDifferentServer,
                onCancelAttempt = viewModel::cancelAttempt,
                modifier = fieldModifier,
            )
        }

        // Hidden mid-attempt so there is only ever one Cancel on screen: the
        // attempt's own, which stops the request rather than closing the sheet.
        if (onCancel != null && !state.isConnecting && !showsCode) {
            TextButton(onClick = onCancel, modifier = Modifier.padding(top = 8.dp)) {
                Text("Cancel")
            }
        }
    }

    state.errorMessage?.let { message ->
        AlertDialog(
            onDismissRequest = viewModel::dismissError,
            confirmButton = {
                TextButton(onClick = viewModel::dismissError) { Text("OK") }
            },
            title = { Text("Error") },
            text = { Text(message.asString()) },
        )
    }
}

@Composable
private fun ServerEntry(
    serverUrl: String,
    isConnecting: Boolean,
    onServerUrlChange: (String) -> Unit,
    onConnect: () -> Unit,
    onCancelAttempt: () -> Unit,
    modifier: Modifier,
) {
    Text(
        text = "Enter your Jellyfin server address",
        color = SashimiTextSecondary,
        style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(top = 24.dp, bottom = 8.dp),
    )
    OutlinedTextField(
        value = serverUrl,
        onValueChange = onServerUrlChange,
        label = { Text("Server URL") },
        placeholder = { Text("jellyfin.example.com") },
        singleLine = true,
        keyboardOptions =
            KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
        // The Fire TV keyboard's "Next" fires the IME action, not the button:
        // without this the connect step reads as dead (remote gets stuck).
        keyboardActions = KeyboardActions(onGo = { onConnect() }),
        modifier = modifier,
    )
    Button(
        onClick = onConnect,
        enabled = serverUrl.isNotEmpty() && !isConnecting,
        modifier = modifier.padding(top = 16.dp),
    ) {
        if (isConnecting) {
            CircularProgressIndicator(modifier = Modifier.padding(2.dp))
        } else {
            Text("Connect")
        }
    }
    if (isConnecting) CancelAttemptButton(onCancelAttempt, modifier)
}

@Composable
private fun LoginEntry(
    username: String,
    password: String,
    serverUrl: String,
    isUnencrypted: Boolean,
    isConnecting: Boolean,
    onUsernameChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onSignIn: () -> Unit,
    /** Null when the server has Quick Connect off. */
    onUseQuickConnect: (() -> Unit)?,
    onUseDifferentServer: () -> Unit,
    onCancelAttempt: () -> Unit,
    modifier: Modifier,
) {
    Text(
        text = "Enter your credentials",
        color = SashimiTextSecondary,
        style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(top = 24.dp),
    )
    Text(
        text = serverUrl.substringAfter("://"),
        color = SashimiTextSecondary,
        style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(bottom = 8.dp),
    )
    OutlinedTextField(
        value = username,
        onValueChange = onUsernameChange,
        label = { Text("Username") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        modifier = modifier,
    )
    OutlinedTextField(
        value = password,
        onValueChange = onPasswordChange,
        label = { Text("Password") },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions =
            KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(onGo = { onSignIn() }),
        supportingText =
            if (isUnencrypted) {
                { Text("This server uses http://, so your password is sent unencrypted.") }
            } else {
                null
            },
        modifier = modifier.padding(top = 12.dp),
    )
    Button(
        onClick = onSignIn,
        enabled = username.isNotEmpty() && !isConnecting,
        modifier = modifier.padding(top = 16.dp),
    ) {
        if (isConnecting) {
            CircularProgressIndicator(modifier = Modifier.padding(2.dp))
        } else {
            Text("Sign In")
        }
    }
    if (isConnecting) {
        CancelAttemptButton(onCancelAttempt, modifier)
    } else {
        if (onUseQuickConnect != null) {
            OutlinedButton(onClick = onUseQuickConnect, modifier = modifier.padding(top = 8.dp)) { Text("Use Quick Connect") }
        }
        TextButton(
            onClick = onUseDifferentServer,
            modifier = modifier.padding(top = 4.dp),
        ) {
            Text("Use Different Server")
        }
    }
}

/** Stops the connect or sign-in request in flight (#59), so a slow server never reads as frozen. */
@Composable
private fun CancelAttemptButton(
    onCancelAttempt: () -> Unit,
    modifier: Modifier,
) {
    TextButton(
        onClick = onCancelAttempt,
        modifier = modifier.padding(top = 4.dp),
    ) {
        Text("Cancel")
    }
}
