package dev.bitstorm.sashimi.ui.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.rememberViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.bitstorm.sashimi.core.session.LogoutReason
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.core.session.SessionManager
import dev.bitstorm.sashimi.ui.auth.AuthUiState
import dev.bitstorm.sashimi.ui.auth.AuthViewModel
import dev.bitstorm.sashimi.ui.auth.AuthViewModelFactory
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiBackground
import dev.bitstorm.sashimi.ui.tv.auth.TvSignInScreen

private const val EXPIRED_MESSAGE = "Your session has expired. Please sign in again."

/** Root of the TV app: the sign-in steps, or [home] once signed in. */
@Composable
fun TvApp(
    session: SessionManager,
    signInFactory: ViewModelProvider.Factory = AuthViewModelFactory(forTelevision = true),
    /** Given signing in again to a saved server, to show over the app, while one is asked for. */
    home: @Composable (signInAgain: (@Composable () -> Unit)?) -> Unit,
) {
    val isAuthenticated by session.isAuthenticated.collectAsStateWithLifecycle()
    val isRestoring by session.isRestoring.collectAsStateWithLifecycle()
    val reauthServer by session.reauthServer.collectAsStateWithLifecycle()
    val logoutReason by session.logoutReason.collectAsStateWithLifecycle()
    val again = reauthServer
    val signInTo: @Composable (ServerConfig) -> Unit = {
        SignInAgain(it, signInFactory, onLeave = session::clearReauthServer, onComplete = session::clearReauthServer)
    }
    Box(Modifier.fillMaxSize().background(SashimiBackground)) {
        when {
            // A signed-in viewer must not see the sign-in screen while the saved session is read from disk.
            isRestoring -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = SashimiAccent)
            // [again]: switched to a saved server whose session had expired. Back returns to the live one.
            isAuthenticated -> home(again?.let { { signInTo(it) } })
            again != null -> signInTo(again)
            logoutReason == LogoutReason.SESSION_EXPIRED ->
                SignInAgain(session.activeServer, signInFactory, onLeave = null, onComplete = session::consumeLogoutReason)
            else -> TvSignInScreen(rememberSignIn(signInFactory))
        }
    }
}

/** An expired session returns to the same [server], with its address and name already filled in. */
@Composable
private fun SignInAgain(
    server: ServerConfig?,
    factory: ViewModelProvider.Factory,
    onLeave: (() -> Unit)?,
    onComplete: () -> Unit,
) {
    val auth = rememberSignIn(factory)
    LaunchedEffect(auth) {
        // Only a form nobody has used yet: a recreated activity finds this one as it was left.
        if (server != null && auth.state.value == AuthUiState()) auth.signInAgain(server.url, server.username)
    }
    TvSignInScreen(auth, message = EXPIRED_MESSAGE, onLeave = onLeave, onComplete = onComplete)
}

/** Lives only while a sign-in screen shows, so the next one never finds this one's password or finished code. */
@Composable
private fun rememberSignIn(factory: ViewModelProvider.Factory): AuthViewModel = viewModel(rememberViewModelStoreOwner(), factory = factory)
