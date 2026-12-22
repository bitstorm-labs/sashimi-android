package dev.bitstorm.sashimi.ui.tv.auth

import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.rememberViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.bitstorm.sashimi.ui.auth.AuthViewModelFactory

/** Add Server: the sign-in steps over a live session, which stays as it was unless one succeeds. */
@Composable
fun TvAddServer(onDone: () -> Unit) =
    TvSignInScreen(
        viewModel = viewModel(rememberViewModelStoreOwner(), factory = AuthViewModelFactory(forTelevision = true)),
        onLeave = onDone,
        onComplete = onDone,
    )
