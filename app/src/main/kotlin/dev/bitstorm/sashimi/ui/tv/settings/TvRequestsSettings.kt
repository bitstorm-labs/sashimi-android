package dev.bitstorm.sashimi.ui.tv.settings

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.seerr.SeerrAuthState
import dev.bitstorm.sashimi.core.seerr.SeerrBadge
import dev.bitstorm.sashimi.core.seerr.SeerrSession
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.requests.color
import dev.bitstorm.sashimi.ui.requests.nameWords
import dev.bitstorm.sashimi.ui.requests.words
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.tv.focus.TvButton
import dev.bitstorm.sashimi.ui.tv.focus.TvButtonStyle
import dev.bitstorm.sashimi.ui.tv.focus.TvDialog
import dev.bitstorm.sashimi.ui.tv.focus.TvSidePanel
import dev.bitstorm.sashimi.ui.tv.focus.TvTextField
import dev.bitstorm.sashimi.ui.tv.focus.announced
import dev.bitstorm.sashimi.ui.tv.lists.TvPlexCodePanel
import dev.bitstorm.sashimi.ui.util.asString
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Settings › Requests: which server, and the viewer's own sign-in. As on the
 * phone, except that Plex shows a code: a TV has no browser to sign in with.
 */
@Composable
internal fun requestsRows(
    session: SeerrSession,
    /** Outlives the panels: a sign-in that is done must not be cut short. */
    scope: CoroutineScope = ServiceLocator.appScope,
    plexAccount: String? = rememberSharedPlexAccount(),
): List<TvSettingRow> {
    val state by session.state.collectAsStateWithLifecycle()
    val server by session.serverUrl.collectAsStateWithLifecycle()
    val serverSet by session.serverSetUrl.collectAsStateWithLifecycle()
    val appTitle by session.applicationTitle.collectAsStateWithLifecycle()
    // Its address is shown only in the question before a sign-in goes there.
    val address = if (serverSet != null) TvSettingRow.Info(SERVER_LABEL, "Set by your server") else null
    val account = state.user
    if (account != null) {
        return listOfNotNull(
            TvSettingRow.Info("Signed in as", account.nameWords().asString()),
            address ?: server?.let { TvSettingRow.Info(SERVER_LABEL, it) },
            TvSettingRow.Action("Sign Out", Icons.AutoMirrored.Filled.Logout) { scope.launch { session.signOut() } },
        )
    }
    return listOfNotNull(
        address ?: TvSettingRow.Panel(SERVER_LABEL, server ?: "Not set") { ServerAddress(session, server.orEmpty(), it) },
        // There is no default server: signing in waits for a real address.
        TvSettingRow
            .Panel("Sign in with Plex", subtitle = plexSignInHint(plexAccount.takeUnless { session.needsAnotherPlexAccount })) { done ->
                Agreed(session, done) { PlexSignIn(session, it, scope, done) }
            }.takeIf { server != null },
        TvSettingRow
            .Panel("Sign in with a $appTitle account", subtitle = "With an email or username and a password.") { done ->
                Agreed(session, done) { AccountSignIn(session, it, appTitle, scope, done) }
            }.takeIf { server != null },
    )
}

private const val SERVER_LABEL = "Requests server"

/** The app's Plex account, which signs in without a code; null for nobody. */
@Composable
private fun rememberSharedPlexAccount(): String? {
    if (!ServiceLocator.offersPlex) return null
    val accounts = ServiceLocator.plexAccount
    LaunchedEffect(accounts) { accounts.saved() }
    return accounts.account
        .collectAsStateWithLifecycle()
        .value
        ?.username
}

internal fun plexSignInHint(account: String?): String =
    if (account == null) "With a code, on your phone or computer." else "As $account, whom Sashimi is signed in to Plex as."

/** What there is to know above the rows. */
internal fun requestsIntro(
    state: SeerrAuthState,
    appTitle: String,
    serverSetRefused: Boolean,
): String? =
    when {
        state.user != null -> null
        state == SeerrAuthState.Expired -> "Your $appTitle sign-in has expired. Sign in again."
        serverSetRefused -> "Your server suggested a Requests address that isn't secure (http), so it wasn't used."
        else -> "Request movies and shows from $appTitle. Sign in with your own account, so approvals and limits work as on the website."
    }

/**
 * Asks before a sign-in goes to an address the Jellyfin server chose. [content]
 * gets the address the viewer saw: the sign-in refuses if it has changed since.
 */
@Composable
private fun Agreed(
    session: SeerrSession,
    onDone: () -> Unit,
    content: @Composable (expectedServer: String) -> Unit,
) {
    val asked = remember { session.addressNeedingConfirmation() }
    var agreed by remember { mutableStateOf(session.serverUrl.value.takeIf { asked == null }) }
    val expected = agreed
    when {
        expected != null -> content(expected)
        asked != null ->
            TvDialog(
                "Sign in to this server?",
                "Your Jellyfin server set the Requests server to ${SeerrSession.displayHost(asked) ?: asked}. " +
                    "Your sign-in will be sent there. Only continue if you trust it.",
                dismissLabel = "Cancel",
                onDismiss = onDone,
                confirmLabel = "Continue",
                // False when the server changed the address while the question was open: nothing is sent.
                onConfirm = { if (session.confirmServerSetAddress(asked)) agreed = asked else onDone() },
            )
    }
}

@Composable
private fun PlexSignIn(
    session: SeerrSession,
    expectedServer: String,
    scope: CoroutineScope,
    onDone: () -> Unit,
) {
    val state by session.state.collectAsStateWithLifecycle()
    val error by session.errorMessage.collectAsStateWithLifecycle()
    var attempt by remember { mutableIntStateOf(0) }
    var hasStarted by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    // Stays up while Plex's answer is traded for a sign-in.
    var code by rememberSaveable { mutableStateOf<String?>(null) }
    val waiting = state as? SeerrAuthState.AwaitingPlex
    LaunchedEffect(waiting?.code) { waiting?.let { code = it.code } }
    LaunchedEffect(attempt) {
        // Android can recreate the app behind the panel: the code it showed is still being waited for.
        val isUnderWay = session.state.value is SeerrAuthState.AwaitingPlex || session.state.value == SeerrAuthState.SigningIn
        if (!isUnderWay) {
            session.clearError()
            code = null
            job =
                scope.launch(Dispatchers.Main.immediate) {
                    session.signInWithPlex(strong = false, expectedServer = expectedServer)
                }
        }
        hasStarted = true
    }
    TvPlexCodePanel(
        code,
        // Not one left from before.
        error?.takeIf { hasStarted && waiting == null }?.words()?.asString(),
        onRetry = {
            hasStarted = false
            attempt++
        },
        onCancel = {
            job?.cancel()
            session.cancelPlexSignIn()
            session.clearError()
            onDone()
        },
    )
}

@Composable
private fun AccountSignIn(
    session: SeerrSession,
    expectedServer: String,
    appTitle: String,
    scope: CoroutineScope,
    onDone: () -> Unit,
) {
    val state by session.state.collectAsStateWithLifecycle()
    val error by session.errorMessage.collectAsStateWithLifecycle()
    var email by rememberSaveable { mutableStateOf("") }
    // Never saved.
    var password by remember { mutableStateOf("") }
    var hasTried by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    val passwordField = remember { FocusRequester() }
    val isBusy = state == SeerrAuthState.SigningIn
    val isReady = email.isNotBlank() && password.isNotEmpty() && !isBusy

    fun submit() {
        if (!isReady) return
        hasTried = true
        job =
            scope.launch(Dispatchers.Main.immediate) {
                session.signInLocal(email, password, expectedServer = expectedServer)
                if (session.isActive) password = ""
            }
    }
    FormPanel(
        "Sign in to $appTitle",
        confirmLabel = if (isBusy) "Signing In…" else "Sign In",
        isReady = isReady,
        onConfirm = ::submit,
        onDismiss = {
            job?.cancel()
            session.clearError()
            onDone()
        },
        error = error?.takeIf { hasTried && !isBusy }?.words()?.asString(),
    ) { first ->
        TvTextField(
            label = "Email or username",
            value = email,
            onValueChange = { email = it },
            modifier = Modifier.focusRequester(first),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
            keyboardActions = KeyboardActions(onNext = { passwordField.requestFocus() }),
        )
        TvTextField(
            label = "Password",
            value = password,
            onValueChange = { password = it },
            modifier = Modifier.focusRequester(passwordField),
            isPassword = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { submit() }),
        )
    }
}

@Composable
private fun ServerAddress(
    session: SeerrSession,
    current: String,
    onDone: () -> Unit,
) {
    var address by rememberSaveable { mutableStateOf(current) }
    var error by remember { mutableStateOf<String?>(null) }

    fun save() {
        if (address.isBlank()) return
        if (session.setServerAddress(address)) onDone() else error = "That doesn't look like a server address."
    }
    FormPanel(
        SERVER_LABEL,
        confirmLabel = "Save",
        isReady = address.isNotBlank(),
        onConfirm = ::save,
        onDismiss = onDone,
        error = error,
        // A typed http:// address works, but in the clear.
        note = stringResource(R.string.requests_unencrypted).takeIf { SeerrSession.isUnencrypted(address) },
    ) { first ->
        TvTextField(
            label = "Server address",
            value = address,
            onValueChange = {
                address = it
                error = null
            },
            modifier = Modifier.focusRequester(first),
            placeholder = "https://requests.example.com",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { save() }),
        )
    }
}

/** A few fields and a button to send them. */
@Composable
private fun FormPanel(
    title: String,
    confirmLabel: String,
    isReady: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    error: String?,
    note: String? = null,
    fields: @Composable ColumnScope.(first: FocusRequester) -> Unit,
) = TvSidePanel(onDismiss) {
    val first = remember { FocusRequester() }
    val confirm = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.requestFocus() }
    Text(
        title,
        Modifier.announced().padding(top = 27.dp, bottom = 14.dp),
        fontSize = 19.sp,
        lineHeight = 23.sp,
        fontWeight = FontWeight.Bold,
    )
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { fields(first) }
    note?.let { Message(it, SashimiTextSecondary) }
    error?.let { Message(it, SeerrBadge.DECLINED.color()) }
    // Down from the wide fields above goes to the nearest button otherwise, which is Cancel.
    val buttons = Modifier.focusProperties { onEnter = { confirm.requestFocus() } }.focusGroup()
    Row(buttons.padding(top = 20.dp), Arrangement.spacedBy(14.dp)) {
        TvButton(
            confirmLabel,
            onClick = { if (isReady) onConfirm() },
            Modifier.focusRequester(confirm),
            style = if (isReady) TvButtonStyle.Submit else TvButtonStyle.SubmitOff,
        )
        TvButton("Cancel", onDismiss, style = TvButtonStyle.Submit)
    }
}

@Composable
private fun Message(
    text: String,
    color: Color,
) = Text(text, Modifier.announced().padding(top = 12.dp), color = color, fontSize = 13.5.sp, lineHeight = 18.sp)
