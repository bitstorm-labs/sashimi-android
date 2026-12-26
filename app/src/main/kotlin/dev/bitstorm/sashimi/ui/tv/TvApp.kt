package dev.bitstorm.sashimi.ui.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bitstorm.sashimi.core.session.SessionManager
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.auth.AuthViewModelFactory
import dev.bitstorm.sashimi.ui.plex.PlexConnectMaker
import dev.bitstorm.sashimi.ui.remote.rememberServerMoved
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiBackground
import dev.bitstorm.sashimi.ui.tv.auth.TvPlexLeftOut
import dev.bitstorm.sashimi.ui.tv.auth.TvSignInAgain
import dev.bitstorm.sashimi.ui.tv.auth.TvSignedOut
import dev.bitstorm.sashimi.ui.tv.auth.TvUnsharedServer
import dev.bitstorm.sashimi.ui.tv.components.WithServerMessages

/** Root of the TV app: the sign-in steps, or [home] once signed in. */
@Composable
fun TvApp(
    session: SessionManager,
    signInFactory: ViewModelProvider.Factory = AuthViewModelFactory(forTelevision = true),
    offersPlex: Boolean = ServiceLocator.offersPlex,
    plexConnect: PlexConnectMaker = ServiceLocator::plexConnect,
    /** Given what to show over the app, such as signing in again to a saved server, while there is something. */
    home: @Composable (signInAgain: (@Composable () -> Unit)?) -> Unit,
) {
    val isAuthenticated by session.isAuthenticated.collectAsStateWithLifecycle()
    val isRestoring by session.isRestoring.collectAsStateWithLifecycle()
    val reauthServer by session.reauthServer.collectAsStateWithLifecycle()
    val unshared by session.unsharedServer.collectAsStateWithLifecycle()
    val leftOut by session.plexLeftOut.collectAsStateWithLifecycle()
    val gone = unshared
    val again = reauthServer
    // Over whatever shows: a question about a server that is gone, or signing in again to a saved one.
    val question: (@Composable () -> Unit)? =
        when {
            gone != null -> ({ TvUnsharedServer(gone, session::answerUnshared) })
            again != null -> ({ TvSignInAgain(again, signInFactory, plexConnect, session::clearReauthServer) })
            leftOut.isNotEmpty() -> ({ TvPlexLeftOut(leftOut) { session.reportPlexLeftOut(emptyList()) } })
            else -> null
        }
    WithServerMessages(rememberServerMoved(session)) {
        Box(Modifier.fillMaxSize().background(SashimiBackground)) {
            when {
                // A signed-in viewer must not see the sign-in screen while the saved session is read from disk.
                isRestoring -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = SashimiAccent)
                // [again]: switched to a saved server whose session had expired. Back returns to the live one.
                isAuthenticated -> home(question)
                question != null -> question()
                else -> TvSignedOut(session, offersPlex, signInFactory, plexConnect)
            }
        }
    }
}
