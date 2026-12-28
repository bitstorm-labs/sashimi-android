package dev.bitstorm.sashimi.ui.requests

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.seerr.SeerrAuthState
import dev.bitstorm.sashimi.core.seerr.SeerrBadge
import dev.bitstorm.sashimi.core.seerr.SeerrSession
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.components.BackTopBar
import dev.bitstorm.sashimi.ui.plex.USE_ANOTHER_IN_BROWSER
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.theme.SashimiTextTertiary
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.asString
import dev.bitstorm.sashimi.ui.util.uiText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Settings › Requests: the Seerr server and the person's own sign-in (Plex
 * in a Custom Tab, or a Seerr email and password). Each person signs in as
 * themselves; no admin key is ever stored.
 */
@Composable
fun RequestsSettingsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val session = ServiceLocator.seerr
    val state by session.state.collectAsStateWithLifecycle()
    val server by session.serverUrl.collectAsStateWithLifecycle()
    // Set by the Jellyfin server (Sashimi Lists 0.3.0): shown locked, and the address box goes.
    val serverSet by session.serverSetUrl.collectAsStateWithLifecycle()
    val serverSetRefused by session.serverSetRefused.collectAsStateWithLifecycle()
    val appTitle by session.applicationTitle.collectAsStateWithLifecycle()
    val error by session.errorMessage.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // Re-read on open: the admin can change it at any time, no restart.
    LaunchedEffect(Unit) { ServiceLocator.checkRequestsAddress() }

    var address by rememberSaveable(server) { mutableStateOf(server.orEmpty()) }
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var addressError by remember { mutableStateOf<UiText?>(null) }
    // No default server: sign-in stays off until the field holds a real address.
    val addressValid = serverSet != null || SeerrSession.normalizedServerUrl(address) != null

    fun applyAddress(): Boolean {
        if (serverSet != null) return true
        val ok = session.setServerAddress(address)
        addressError = if (ok) null else uiText(R.string.requests_error_address)
        return ok
    }

    // A server-set address gets the viewer's yes before any Plex token or password goes to it.
    // The address is captured when the person taps (or is asked) and handed to the
    // sign-in, which refuses if the address in use has changed since.
    var confirming by remember { mutableStateOf<Pair<String, (String) -> Unit>?>(null) }

    fun signIn(action: (expectedServer: String) -> Unit) {
        if (!applyAddress()) return
        val unconfirmed = session.addressNeedingConfirmation()
        when {
            unconfirmed != null -> confirming = unconfirmed to action
            else -> session.serverUrl.value?.let(action)
        }
    }

    confirming?.let { (url, action) ->
        AlertDialog(
            onDismissRequest = { confirming = null },
            title = { Text(stringResource(R.string.requests_sign_in_question)) },
            text = {
                Text(
                    stringResource(R.string.requests_sign_in_question_text, SeerrSession.displayHost(url) ?: url),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirming = null
                    // False when the server changed the address while the question was open: nothing is sent.
                    if (session.confirmServerSetAddress(url)) action(url)
                }) { Text(stringResource(R.string.common_continue)) }
            },
            dismissButton = { TextButton(onClick = { confirming = null }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }

    Column(modifier.fillMaxSize()) {
        BackTopBar(title = stringResource(R.string.requests_title), onBack = onBack)
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier
                    .fillMaxSize()
                    .widthIn(max = 640.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    stringResource(R.string.requests_intro, appTitle),
                    color = SashimiTextSecondary,
                )
                when (val s = state) {
                    is SeerrAuthState.SignedIn -> {
                        Text(
                            stringResource(R.string.requests_signed_in_as, s.account.nameWords().asString()),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        if (serverSet != null) ServerSetRow() else server?.let { Text(it, color = SashimiTextTertiary) }
                        OutlinedButton(onClick = { scope.launch { session.signOut() } }) { Text(stringResource(R.string.common_sign_out)) }
                    }
                    is SeerrAuthState.AwaitingPlex -> {
                        Text(stringResource(R.string.requests_finish_on_plex), style = MaterialTheme.typography.titleMedium)
                        CircularProgressIndicator(color = SashimiAccent)
                        TextButton(onClick = session::cancelPlexSignIn) { Text(stringResource(R.string.common_cancel)) }
                    }
                    SeerrAuthState.SigningIn -> CircularProgressIndicator(color = SashimiAccent)
                    SeerrAuthState.NotConfigured, SeerrAuthState.Expired -> {
                        if (s == SeerrAuthState.Expired) {
                            Text(stringResource(R.string.requests_expired_sign_in_again, appTitle), color = SeerrBadge.PENDING.color())
                        }
                        if (serverSetRefused) {
                            Text(
                                stringResource(R.string.requests_insecure_suggestion),
                                color = SashimiTextTertiary,
                            )
                        }
                        if (serverSet != null) {
                            ServerSetRow()
                        } else {
                            OutlinedTextField(
                                value = address,
                                onValueChange = {
                                    address = it
                                    addressError = null
                                },
                                label = { Text(stringResource(R.string.requests_server_address)) },
                                placeholder = { Text("https://requests.example.com") },
                                singleLine = true,
                                isError = addressError != null,
                                // Same warning as the Jellyfin sign-in: a typed http:// address works, but in the clear.
                                supportingText =
                                    (addressError ?: uiText(R.string.requests_unencrypted).takeIf { SeerrSession.isUnencrypted(address) })
                                        ?.let { { Text(it.asString()) } },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        PlexSignInButton(
                            isEnabled = addressValid,
                            signsOutFirst = { session.needsAnotherPlexAccount && !canOpenPlexAsAnother(context) },
                            onSignIn = {
                                signIn { expected ->
                                    // App scope: the poll outlives this screen while the Custom Tab covers it.
                                    ServiceLocator.appScope.launch(Dispatchers.Main) {
                                        // Not opened for somebody the app is signed in to Plex as.
                                        var hasOpened = false
                                        val asAnother = session.needsAnotherPlexAccount
                                        session.signInWithPlex(strong = true, expectedServer = expected) { pin ->
                                            hasOpened = true
                                            openPlexSignIn(context, session.plexWebSignInUrl(pin), asAnother)
                                        }
                                        // Plex's page has no way back to the app, so close it from here.
                                        if (hasOpened && session.state.value is SeerrAuthState.SignedIn) returnToApp(context)
                                    }
                                }
                            },
                        )
                        HorizontalDivider(Modifier.padding(vertical = 8.dp))
                        Text(stringResource(R.string.requests_or_account, appTitle), color = SashimiTextTertiary)
                        OutlinedTextField(
                            value = email,
                            onValueChange = { email = it },
                            label = { Text(stringResource(R.string.requests_email_or_username)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text(stringResource(R.string.requests_password)) },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedButton(
                            onClick = {
                                signIn { expected ->
                                    scope.launch {
                                        session.signInLocal(email, password, expectedServer = expected)
                                        if (session.isActive) password = ""
                                    }
                                }
                            },
                            enabled = addressValid && email.isNotBlank() && password.isNotEmpty(),
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(stringResource(R.string.common_sign_in)) }
                    }
                }
                error?.let { Text(it.words().asString(), color = SeerrBadge.DECLINED.color()) }
            }
        }
    }
}

/** [signsOutFirst]: Plex's page would go on as whom the browser knows, whom Requests has refused: they have to sign out there. */
@Composable
internal fun PlexSignInButton(
    isEnabled: Boolean,
    signsOutFirst: () -> Boolean,
    onSignIn: () -> Unit,
) {
    var explains by rememberSaveable { mutableStateOf(false) }
    Button(
        onClick = { if (signsOutFirst()) explains = true else onSignIn() },
        enabled = isEnabled,
        modifier = Modifier.fillMaxWidth(),
    ) { Text(stringResource(R.string.requests_sign_in_with_plex)) }
    if (explains) {
        AlertDialog(
            onDismissRequest = { explains = false },
            title = { Text(stringResource(R.string.requests_use_another_plex)) },
            text = { Text(USE_ANOTHER_IN_BROWSER) },
            confirmButton = {
                TextButton(onClick = {
                    explains = false
                    onSignIn()
                }) { Text(stringResource(R.string.requests_open_plex_page)) }
            },
            dismissButton = { TextButton(onClick = { explains = false }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
}

/**
 * "Requests server · Set by your server", locked. The address itself is shown
 * only in the one-time question before a sign-in is sent to it.
 */
@Composable
private fun ServerSetRow() {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.requests_server), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.requests_set_by_server), color = SashimiTextTertiary)
        }
        Icon(Icons.Filled.Lock, contentDescription = stringResource(R.string.requests_locked), tint = SashimiTextTertiary)
    }
}
