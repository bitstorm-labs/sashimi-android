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
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.asString
import dev.bitstorm.sashimi.ui.util.uiText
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
    val serverLabel = stringResource(R.string.settings_requests_server)
    val setByServer = stringResource(R.string.settings_set_by_server)
    // Its address is shown only in the question before a sign-in goes there.
    val address = if (serverSet != null) TvSettingRow.Info("requests_server", serverLabel, setByServer) else null
    val account = state.user
    if (account != null) {
        return listOfNotNull(
            TvSettingRow.Info("signed_in_as", stringResource(R.string.settings_signed_in_as), account.nameWords().asString()),
            address ?: server?.let { TvSettingRow.Info("requests_server", serverLabel, it) },
            TvSettingRow.Action(
                "sign_out",
                stringResource(R.string.common_sign_out),
                Icons.AutoMirrored.Filled.Logout,
            ) { scope.launch { session.signOut() } },
        )
    }
    val notSet = stringResource(R.string.settings_not_set)
    val withPlex = stringResource(R.string.auth_sign_in_with_plex)
    val plexHint = plexSignInHint(plexAccount.takeUnless { session.needsAnotherPlexAccount }).asString()
    val withAccount = stringResource(R.string.settings_sign_in_account, appTitle)
    val accountHint = stringResource(R.string.settings_sign_in_account_detail)
    return listOfNotNull(
        address ?: TvSettingRow.Panel("requests_server", serverLabel, server ?: notSet) { ServerAddress(session, server.orEmpty(), it) },
        // There is no default server: signing in waits for a real address.
        TvSettingRow
            .Panel("plex_sign_in", withPlex, subtitle = plexHint) { done ->
                Agreed(session, done) { PlexSignIn(session, it, scope, done) }
            }.takeIf { server != null },
        TvSettingRow
            .Panel("account_sign_in", withAccount, subtitle = accountHint) { done ->
                Agreed(session, done) { AccountSignIn(session, it, appTitle, scope, done) }
            }.takeIf { server != null },
    )
}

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

internal fun plexSignInHint(account: String?): UiText =
    account?.let { uiText(R.string.settings_plex_hint_account, it) } ?: uiText(R.string.settings_plex_hint_code)

/** What there is to know above the rows. */
internal fun requestsIntro(
    state: SeerrAuthState,
    appTitle: String,
    serverSetRefused: Boolean,
): UiText? =
    when {
        state.user != null -> null
        state == SeerrAuthState.Expired -> uiText(R.string.settings_requests_intro_expired, appTitle)
        serverSetRefused -> uiText(R.string.settings_requests_intro_refused)
        else -> uiText(R.string.settings_requests_intro, appTitle)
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
                stringResource(R.string.settings_confirm_server_title),
                stringResource(R.string.settings_confirm_server_text, SeerrSession.displayHost(asked) ?: asked),
                dismissLabel = stringResource(R.string.common_cancel),
                onDismiss = onDone,
                confirmLabel = stringResource(R.string.common_continue),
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
        stringResource(R.string.auth_sign_in_to, appTitle),
        confirmLabel = stringResource(if (isBusy) R.string.settings_signing_in else R.string.common_sign_in),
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
            label = stringResource(R.string.settings_email_or_username),
            value = email,
            onValueChange = { email = it },
            modifier = Modifier.focusRequester(first),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
            keyboardActions = KeyboardActions(onNext = { passwordField.requestFocus() }),
        )
        TvTextField(
            label = stringResource(R.string.auth_password),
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

    val notAnAddress = stringResource(R.string.settings_not_an_address)

    fun save() {
        if (address.isBlank()) return
        if (session.setServerAddress(address)) onDone() else error = notAnAddress
    }
    FormPanel(
        stringResource(R.string.settings_requests_server),
        confirmLabel = stringResource(R.string.common_save),
        isReady = address.isNotBlank(),
        onConfirm = ::save,
        onDismiss = onDone,
        error = error,
        // A typed http:// address works, but in the clear.
        note = stringResource(R.string.requests_unencrypted).takeIf { SeerrSession.isUnencrypted(address) },
    ) { first ->
        TvTextField(
            label = stringResource(R.string.settings_server_address),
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
        TvButton(stringResource(R.string.common_cancel), onDismiss, style = TvButtonStyle.Submit)
    }
}

@Composable
private fun Message(
    text: String,
    color: Color,
) = Text(text, Modifier.announced().padding(top = 12.dp), color = color, fontSize = 13.5.sp, lineHeight = 18.sp)
