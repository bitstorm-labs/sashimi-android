package dev.bitstorm.sashimi.ui.tv.auth

import android.content.res.Resources
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bitstorm.sashimi.core.network.isUnencryptedServerUrl
import dev.bitstorm.sashimi.core.quickconnect.QuickConnectSignIn
import dev.bitstorm.sashimi.core.quickconnect.QuickConnectSignInPhase
import dev.bitstorm.sashimi.core.server.FoundServer
import dev.bitstorm.sashimi.core.server.LocalServerSearch
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.ui.auth.AuthUiState
import dev.bitstorm.sashimi.ui.auth.AuthViewModel
import dev.bitstorm.sashimi.ui.auth.UNENCRYPTED_SIGN_IN
import dev.bitstorm.sashimi.ui.auth.WhileCodeIsShown
import dev.bitstorm.sashimi.ui.auth.signInTo
import dev.bitstorm.sashimi.ui.theme.SashimiBackground
import dev.bitstorm.sashimi.ui.theme.SashimiCaution
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.theme.accentShade
import dev.bitstorm.sashimi.ui.tv.TvMargins
import dev.bitstorm.sashimi.ui.tv.focus.TvButton
import dev.bitstorm.sashimi.ui.tv.focus.TvButtonStyle
import dev.bitstorm.sashimi.ui.tv.focus.TvTextField
import dev.bitstorm.sashimi.ui.tv.focus.TvTextFieldState
import dev.bitstorm.sashimi.ui.tv.focus.announced
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.asString
import dev.bitstorm.sashimi.ui.util.words

private val FormWidth = 410.dp

/** What the sign-in screen can do, so it can be tested without a server. */
class TvSignInActions(
    val onServerUrlChange: (String) -> Unit = {},
    val onUsernameChange: (String) -> Unit = {},
    val onPasswordChange: (String) -> Unit = {},
    val onConnect: () -> Unit = {},
    val onCancelAttempt: () -> Unit = {},
    val onSignIn: () -> Unit = {},
    val onStartQuickConnect: () -> Unit = {},
    val onCodeShown: (Boolean) -> Unit = {},
    val onCancelQuickConnect: () -> Unit = {},
    val onUseDifferentServer: () -> Unit = {},
    val onBackToAddress: () -> Unit = {},
    val onFindServers: () -> Unit = {},
    val onPickServer: (FoundServer) -> Unit = {},
)

/**
 * Signing in with a remote, a step at a time: the server's address, then a Quick
 * Connect code when the server allows it, then a username and password. Back
 * undoes one step; [onLeave] is Back on the first one (null leaves it to the system).
 */
@Composable
fun TvSignInScreen(
    viewModel: AuthViewModel,
    message: String? = null,
    onLeave: (() -> Unit)? = null,
    onComplete: () -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val localServers by viewModel.localServers.collectAsStateWithLifecycle()
    val savedServers by viewModel.savedServers.collectAsStateWithLifecycle()
    val phase by viewModel.quickConnectPhase.collectAsStateWithLifecycle()
    LaunchedEffect(phase) { if (phase == QuickConnectSignInPhase.SignedIn) onComplete() }
    val actions =
        remember(viewModel, onComplete) {
            TvSignInActions(
                onServerUrlChange = viewModel::onServerUrlChange,
                onUsernameChange = viewModel::onUsernameChange,
                onPasswordChange = viewModel::onPasswordChange,
                onConnect = viewModel::connect,
                onCancelAttempt = viewModel::cancelAttempt,
                onSignIn = { viewModel.signIn(onComplete) },
                onStartQuickConnect = viewModel::startQuickConnect,
                onCodeShown = viewModel::onQuickConnectCodeShown,
                onCancelQuickConnect = viewModel::cancelQuickConnect,
                onUseDifferentServer = viewModel::useDifferentServer,
                onBackToAddress = viewModel::backToAddress,
                onFindServers = viewModel::findServers,
                onPickServer = viewModel::pickServer,
            )
        }
    TvSignIn(state, phase, actions, message, onLeave, localServers, savedServers)
}

@Composable
internal fun TvSignIn(
    state: AuthUiState,
    phase: QuickConnectSignInPhase,
    actions: TvSignInActions,
    message: String? = null,
    onLeave: (() -> Unit)? = null,
    localServers: LocalServerSearch = LocalServerSearch(),
    savedServers: List<ServerConfig> = emptyList(),
) {
    val showsCode = state.showLogin && phase != QuickConnectSignInPhase.Idle
    BackHandler(enabled = onLeave != null || state.showLogin || state.isConnecting) {
        when {
            state.isConnecting -> actions.onCancelAttempt()
            showsCode || (state.showLogin && !state.quickConnectOffered) -> actions.onBackToAddress()
            state.showLogin -> actions.onStartQuickConnect()
            else -> onLeave?.invoke()
        }
    }
    when {
        !state.showLogin -> ServerStep(state, actions, message, localServers, savedServers)
        showsCode -> QuickConnectStep(state, phase, actions, message)
        else -> PasswordStep(state, actions, message)
    }
}

@Composable
private fun SignInPage(
    subtitle: String,
    topPadding: Dp,
    message: String?,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) = Column(
    Modifier
        .fillMaxSize()
        .background(SashimiBackground)
        .then(modifier)
        .padding(top = topPadding),
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    Text("Sashimi", fontSize = 38.sp, lineHeight = 42.sp, fontWeight = FontWeight.Bold)
    Text(
        subtitle,
        Modifier.announced(subtitle, message).padding(top = 6.dp),
        color = SubtitleColor,
        fontSize = 17.sp,
    )
    if (message != null) Text(message, Modifier.padding(top = 8.dp), color = SashimiCaution, fontSize = 14.sp)
    content()
}

@Composable
private fun ServerStep(
    state: AuthUiState,
    actions: TvSignInActions,
    message: String?,
    localServers: LocalServerSearch,
    savedServers: List<ServerConfig>,
) = SignInPage("Enter your Jellyfin server address", topPadding = 60.dp, message, Modifier.verticalScroll(rememberScrollState())) {
    val address = remember { FocusRequester() }
    LaunchedEffect(Unit) { address.requestFocus() }
    val connect = remember { FocusRequester() }
    Column(Modifier.padding(top = 28.dp).width(FormWidth)) {
        TvTextField(
            label = "Server URL",
            value = state.serverUrl,
            onValueChange = actions.onServerUrlChange,
            modifier = Modifier.focusRequester(address),
            placeholder = "jellyfin.example.com",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { actions.onConnect() }),
        )
        Spacer(Modifier.height(20.dp))
        SubmitButton(
            "Connect",
            "Connecting…",
            ready = state.serverUrl.isNotBlank(),
            state,
            actions.onConnect,
            Modifier.focusRequester(connect),
        )
    }
    ErrorLine(state.errorMessage)
    TvFindServers(
        localServers,
        savedServers,
        onFind = actions.onFindServers,
        onPick = {
            actions.onPickServer(it)
            // Connects with one more press. The page winds back with it, to where the whole address is seen.
            connect.requestFocus()
        },
        Modifier.padding(top = 14.dp, bottom = TvMargins.Vertical).width(FormWidth),
    )
}

@Composable
private fun PasswordStep(
    state: AuthUiState,
    actions: TvSignInActions,
    message: String?,
) = SignInPage(signInTo(state), topPadding = 55.dp, message) {
    val username = remember { FocusRequester() }
    val password = remember { TvTextFieldState() }
    // A known name (signing in again) leaves only the password to type.
    LaunchedEffect(Unit) { (if (state.username.isEmpty()) username else password.focusRequester).requestFocus() }
    Column(Modifier.padding(top = 24.dp).width(FormWidth)) {
        TvTextField(
            label = "Username",
            value = state.username,
            onValueChange = actions.onUsernameChange,
            modifier = Modifier.focusRequester(username),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            keyboardActions =
                KeyboardActions(onNext = { password.edit() }),
        )
        Spacer(Modifier.height(15.dp))
        TvTextField(
            label = "Password",
            value = state.password,
            onValueChange = actions.onPasswordChange,
            state = password,
            isPassword = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { actions.onSignIn() }),
        )
        if (isUnencryptedServerUrl(state.normalizedUrl)) {
            Text(
                "This server uses http://, so your password is sent unencrypted.",
                Modifier.padding(top = 6.dp),
                color = SashimiTextSecondary,
                fontSize = 12.sp,
            )
        }
        Spacer(Modifier.height(22.dp))
        SubmitButton("Sign In", "Signing in…", ready = state.username.isNotEmpty(), state, actions.onSignIn)
    }
    ErrorLine(state.errorMessage)
    Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        if (state.quickConnectOffered) {
            TvButton("Use Quick Connect", onClick = actions.onStartQuickConnect, style = TvButtonStyle.Large)
        }
        TvButton("Use Different Server", onClick = actions.onUseDifferentServer, style = TvButtonStyle.Large)
    }
}

@Composable
private fun QuickConnectStep(
    state: AuthUiState,
    phase: QuickConnectSignInPhase,
    actions: TvSignInActions,
    message: String?,
) = SignInPage(signInTo(state), topPadding = 60.dp, message) {
    Text("Quick Connect", Modifier.padding(top = 28.dp), fontSize = 22.sp, fontWeight = FontWeight.Bold)
    val retry =
        when (phase) {
            QuickConnectSignInPhase.Expired -> "Get New Code"
            is QuickConnectSignInPhase.Failed -> "Try Again"
            else -> null
        }
    // A fixed height, so the buttons stay put while the words above them change.
    Column(
        Modifier.height(190.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        when (phase) {
            is QuickConnectSignInPhase.Waiting -> {
                WhileCodeIsShown(phase.code, actions.onCodeShown)
                WaitingForApproval(phase.code)
            }
            QuickConnectSignInPhase.Expired -> Ended("Code expired", SashimiCaution)
            is QuickConnectSignInPhase.Failed -> Ended(phase.failure.words.asString(), MaterialTheme.colorScheme.error)
            QuickConnectSignInPhase.SigningIn, QuickConnectSignInPhase.SignedIn -> Progress("Signing in…")
            QuickConnectSignInPhase.Idle, QuickConnectSignInPhase.Requesting -> Progress("Getting a code…")
        }
    }
    val unencrypted = UNENCRYPTED_SIGN_IN.takeIf { isUnencryptedServerUrl(state.normalizedUrl) }
    if (unencrypted != null) Text(unencrypted, color = SashimiTextSecondary, fontSize = 12.sp)
    val resources = LocalContext.current.resources
    val first = remember { FocusRequester() }
    // The retry button comes and goes: take focus with it, so there is always one to press.
    LaunchedEffect(retry != null) { first.requestFocus() }
    // TalkBack drops anything else announced as the focus moves to the button.
    val focused =
        Modifier.focusRequester(first).semantics {
            stateDescription =
                listOfNotNull(spokenStatus(phase, resources), unencrypted).joinToString(" ")
        }
    Row(Modifier.padding(top = 28.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        if (retry != null) {
            TvButton(retry, actions.onStartQuickConnect, focused, style = TvButtonStyle.Large)
        }
        TvButton(
            "Use Username and Password",
            onClick = actions.onCancelQuickConnect,
            modifier = if (retry == null) focused else Modifier,
            style = TvButtonStyle.Large,
        )
        TvButton("Use Different Server", onClick = actions.onUseDifferentServer, style = TvButtonStyle.Large)
    }
}

/** All that the step shows, for TalkBack. The code digit by digit, not as a number in the hundreds of thousands. */
private fun spokenStatus(
    phase: QuickConnectSignInPhase,
    resources: Resources,
): String =
    when (phase) {
        is QuickConnectSignInPhase.Waiting -> "Your code is ${phase.code.toList().joinToString(" ")}. $CODE_HELP"
        QuickConnectSignInPhase.Expired -> "Code expired"
        is QuickConnectSignInPhase.Failed -> phase.failure.words.resolve(resources)
        QuickConnectSignInPhase.SigningIn, QuickConnectSignInPhase.SignedIn -> "Signing in…"
        QuickConnectSignInPhase.Idle, QuickConnectSignInPhase.Requesting -> "Getting a code…"
    }

private const val CODE_HELP =
    "On your phone or computer, open Jellyfin › Profile › Quick Connect and enter this code.\n" +
        "In the Sashimi phone app: Settings › Sign In a TV."

@Composable
private fun WaitingForApproval(code: String) {
    Text(
        QuickConnectSignIn.spaced(code),
        Modifier.semantics { contentDescription = code.toList().joinToString(" ") },
        fontSize = 75.sp,
        lineHeight = 85.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 7.sp,
    )
    Text(
        CODE_HELP,
        Modifier.padding(top = 11.dp, bottom = 18.dp),
        color = SashimiTextSecondary,
        fontSize = 16.sp,
        lineHeight = 23.sp,
        textAlign = TextAlign.Center,
    )
    Progress("Waiting for approval…")
}

@Composable
private fun Progress(text: String) =
    Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(20.dp), color = ProgressColor, strokeWidth = 2.5.dp)
        Text(text, color = SashimiTextSecondary, fontSize = 15.sp)
    }

@Composable
private fun Ended(
    text: String,
    color: Color,
) = Text(text, Modifier.width(FormWidth * 1.5f), color = color, fontSize = 20.sp, textAlign = TextAlign.Center)

@Composable
private fun ErrorLine(text: UiText?) {
    if (text != null) {
        Text(
            text.asString(),
            Modifier.announced().padding(top = 12.dp).width(FormWidth),
            color = MaterialTheme.colorScheme.error,
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
        )
    }
}

/** Keeps focus while it can't be pressed: a disabled control would drop it and leave the remote with nothing. */
@Composable
private fun SubmitButton(
    text: String,
    busyText: String,
    ready: Boolean,
    state: AuthUiState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) = TvButton(
    text = if (state.isConnecting) busyText else text,
    onClick = { if (ready && !state.isConnecting) onClick() },
    modifier = modifier.width(FormWidth),
    style = if (ready && !state.isConnecting) TvButtonStyle.Submit else TvButtonStyle.SubmitOff,
)

private fun signInTo(state: AuthUiState): String = signInTo(state.normalizedUrl.orEmpty())

private val SubtitleColor = Color(0xFFB4B4BA)
private val ProgressColor get() = accentShade(Color(0xFFB28EDE))
